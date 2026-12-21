package dev.nottambok.gtnhaibot.client;

import java.util.ArrayDeque;
import java.util.Deque;

import net.minecraftforge.client.event.ClientChatReceivedEvent;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/** Recent chat lines, so a server command's reply can be reported back to the companion. */
public final class ChatLog {

    private static final int CAPACITY = 32;

    private final Deque<String> lines = new ArrayDeque<String>();
    private long received;

    @SubscribeEvent
    public synchronized void onChat(ClientChatReceivedEvent event) {
        if (event.message == null) return;
        if (lines.size() == CAPACITY) lines.removeFirst();
        lines.addLast(event.message.getUnformattedText());
        received++;
    }

    /** A position to pass to {@link #since(long)} later. */
    public synchronized long mark() {
        return received;
    }

    /** The lines received after the mark, oldest first, joined with " | ". */
    public synchronized String since(long mark) {
        int count = (int) Math.min(lines.size(), received - mark);
        StringBuilder out = new StringBuilder();
        int skip = lines.size() - count;
        for (String line : lines) {
            if (skip-- > 0) continue;
            if (out.length() > 0) out.append(" | ");
            out.append(line);
        }
        return out.toString();
    }
}
