import { spawn } from "node:child_process";
import { randomUUID } from "node:crypto";
import { env } from "@companion/env/server";
import {
	type AgentDecision,
	agentDecisionJsonSchema,
	parseAgentDecision,
} from "../contracts";
import { BOT_INSTRUCTIONS } from "./codex";
import { redactSecrets } from "./redact";

const DEFAULT_MODEL = "sonnet";
const TURN_TIMEOUT_MS = 120_000;
const CLAUDE_MODEL = /^(claude-[\w.-]+|sonnet|opus|haiku|fable)$/;
// The CLI's validator does not resolve the 2020-12 meta-schema URI that Zod emits.
const { $schema: _metaSchema, ...decisionSchema } = agentDecisionJsonSchema;
const DECISION_SCHEMA = JSON.stringify(decisionSchema);

/**
 * Plans with the Claude Code CLI in print mode, signed in with the user's Claude plan. Every call runs with no tools,
 * no MCP servers, and no user or project settings, so the model can only return a structured decision. Each goal run
 * is one Claude session, so the model keeps the history of its earlier decisions like a Codex thread does.
 */
export class ClaudeCliPlanner {
	private readonly startedSessions = new Set<string>();

	async startThread(_model: string | null, _cwd: string) {
		return randomUUID();
	}

	async ensureThread(_threadId: string, _model: string | null, _cwd: string) {}

	async runDecision(
		threadId: string,
		prompt: string,
		effort: string,
		signal?: AbortSignal,
		model?: string | null,
		cwd?: string,
	): Promise<AgentDecision> {
		signal?.throwIfAborted();
		const resume = this.startedSessions.has(threadId);
		let output: string;
		try {
			output = await this.run(
				threadId,
				resume,
				prompt,
				effort,
				model,
				cwd,
				signal,
			);
		} catch (error) {
			// After a companion restart the session exists on disk but not in memory.
			if (resume || !/already in use/i.test(String(error))) throw error;
			output = await this.run(
				threadId,
				true,
				prompt,
				effort,
				model,
				cwd,
				signal,
			);
		}
		this.startedSessions.add(threadId);
		const result = JSON.parse(output) as {
			is_error?: boolean;
			result?: string;
			structured_output?: unknown;
		};
		if (result.is_error || result.structured_output === undefined)
			throw new Error(
				`Claude did not return a decision: ${redactSecrets(String(result.result ?? "")).slice(0, 500)}`,
			);
		return parseAgentDecision(result.structured_output);
	}

	private run(
		sessionId: string,
		resume: boolean,
		prompt: string,
		effort: string,
		model: string | null | undefined,
		cwd: string | undefined,
		signal?: AbortSignal,
	) {
		const args = [
			"-p",
			"--output-format",
			"json",
			"--model",
			model && CLAUDE_MODEL.test(model) ? model : DEFAULT_MODEL,
			"--effort",
			effort,
			"--tools",
			"",
			"--strict-mcp-config",
			"--setting-sources",
			"",
			"--system-prompt",
			BOT_INSTRUCTIONS,
			"--json-schema",
			DECISION_SCHEMA,
			resume ? "--resume" : "--session-id",
			sessionId,
		];
		return new Promise<string>((resolve, reject) => {
			const child = spawn(env.CLAUDE_PATH ?? "claude", args, {
				cwd,
				stdio: ["pipe", "pipe", "pipe"],
				windowsHide: true,
			});
			let stdout = "";
			let stderr = "";
			const finish = (error: Error | null) => {
				clearTimeout(timer);
				signal?.removeEventListener("abort", abort);
				if (error) reject(error);
				else resolve(stdout);
			};
			const abort = () => {
				child.kill();
				finish(signal?.reason ?? new Error("Claude turn interrupted"));
			};
			const timer = setTimeout(() => {
				child.kill();
				finish(new Error("Claude turn timed out"));
			}, TURN_TIMEOUT_MS);
			signal?.addEventListener("abort", abort, { once: true });
			child.stdout.on("data", (chunk) => {
				stdout += chunk;
			});
			child.stderr.on("data", (chunk) => {
				stderr += chunk;
			});
			child.on("error", (error) => finish(error));
			child.on("close", (code) => {
				if (code === 0) finish(null);
				else
					finish(
						new Error(
							`Claude CLI exited with ${code}: ${redactSecrets(stderr || stdout).slice(0, 500)}`,
						),
					);
			});
			child.stdin.end(prompt);
		});
	}
}
