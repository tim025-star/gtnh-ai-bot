package dev.nottambok.gtnhaibot.client;

import java.util.ArrayDeque;
import java.util.Deque;

import net.minecraft.util.ChatComponentTranslation;
import net.minecraftforge.client.event.ClientChatReceivedEvent;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/**
 * Recent chat lines, so a server command's reply can be reported back to the companion, and the last death message, so
 * the bot can report what killed it.
 */
public final class ChatLog {

    private static final int CAPACITY = 32;

    private final Deque<String> lines = new ArrayDeque<String>();
    private long received;
    private String lastDeath;

    @SubscribeEvent
    public synchronized void onChat(ClientChatReceivedEvent event) {
        if (event.message == null) return;
        if (lines.size() == CAPACITY) lines.removeFirst();
        String text = event.message.getUnformattedText();
        lines.addLast(text);
        received++;
        // Vanilla and modded damage sources all word deaths through "death." translations.
        if (event.message instanceof ChatComponentTranslation && ((ChatComponentTranslation) event.message).getKey()
            .startsWith("death.")) lastDeath = text;
    }

    /**
     * The last death message if it names the player, or null. It is forgotten once read, so a later death without a
     * message never reports an old cause.
     */
    public synchronized String takeDeathOf(String player) {
        String death = lastDeath;
        lastDeath = null;
        return death != null && death.contains(player) ? death : null;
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
