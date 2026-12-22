package dev.nottambok.gtnhaibot.client.build;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import dev.nottambok.gtnhaibot.client.crafting.StackKey;

/** How much a line is given and what of the bot's inventory goes back to storage, apart from the world. */
final class TendRules {

    /** How long a restocked line runs, which is also the longest time between two passes. */
    static final int STOCK_MINUTES = 60;
    /** Less than this left is reported as low. */
    static final int LOW_MINUTES = 10;
    /** What a Chest Buffer's GUI shows of it (MTEBuffer.addInventorySlots). */
    static final int BUFFER_SLOTS = 27;

    private TendRules() {}

    /**
     * How many of an item its buffer should hold. Kinds sharing a buffer get equal shares of its slots, since one that
     * filled them all would leave no room for the others and stop the line.
     */
    static int wanted(double perMinute, int kinds, int maxStack) {
        int share = Math.max(1, BUFFER_SLOTS / Math.max(1, kinds)) * maxStack;
        return (int) Math.max(1.0D, Math.min(share, Math.ceil(perMinute * STOCK_MINUTES)));
    }

    static int wantedLitres(double perMinute) {
        return (int) Math.min(Integer.MAX_VALUE, Math.ceil(perMinute * STOCK_MINUTES));
    }

    static boolean isLow(double amount, double perMinute) {
        return amount < perMinute * LOW_MINUTES;
    }

    /**
     * What to take out of storage in one trip: as much of what is missing as there is and as surely fits. Storage gives
     * whole stacks, so each kind may bring up to a stack more than asked.
     */
    static Map<StackKey, Integer> trip(Map<StackKey, Integer> missing, ToIntFunction<StackKey> stored,
        ToIntFunction<StackKey> maxStack, int freeSlots) {
        Map<StackKey, Integer> trip = new LinkedHashMap<StackKey, Integer>();
        int free = freeSlots;
        for (Map.Entry<StackKey, Integer> item : missing.entrySet()) {
            int stack = maxStack.applyAsInt(item.getKey());
            int count = Math
                .min(Math.min(item.getValue(), stored.applyAsInt(item.getKey())), Math.max(0, free - 1) * stack);
            if (count <= 0) continue;
            trip.put(item.getKey(), count);
            free -= (count + stack - 1) / stack + 1;
        }
        return trip;
    }

    /**
     * What the bot has taken after a move of its own: what it had taken, changed as the inventory changed for the kinds
     * it moved. Whatever else came into the inventory meanwhile is not the bot's to store.
     */
    static Map<StackKey, Integer> account(Map<StackKey, Integer> taken, Map<StackKey, Integer> before,
        Map<StackKey, Integer> now, Predicate<StackKey> moved) {
        Map<StackKey, Integer> after = new LinkedHashMap<StackKey, Integer>(taken);
        Set<StackKey> kinds = new LinkedHashSet<StackKey>(before.keySet());
        kinds.addAll(now.keySet());
        for (StackKey kind : kinds) {
            if (!moved.test(kind)) continue;
            int count = after.getOrDefault(kind, 0) + now.getOrDefault(kind, 0) - before.getOrDefault(kind, 0);
            if (count > 0) after.put(kind, count);
            else after.remove(kind);
        }
        return after;
    }

    /** What of the taken items the inventory still holds. */
    static Map<StackKey, Integer> held(Map<StackKey, Integer> taken, Map<StackKey, Integer> inventory) {
        Map<StackKey, Integer> held = new LinkedHashMap<StackKey, Integer>();
        for (Map.Entry<StackKey, Integer> item : taken.entrySet()) {
            int count = Math.min(item.getValue(), inventory.getOrDefault(item.getKey(), 0));
            if (count > 0) held.put(item.getKey(), count);
        }
        return held;
    }

    /** What an output chest holds, by what the bot may do with it. */
    static final class Output {

        /** The first slot with something to take, or -1. */
        int next = -1;
        /** Items to take, and items that would burn or irradiate the bot, which it leaves. */
        int takable, harmful;
        private int empty;

        /** Whether what stays in the chest stops the line, rather than only taking up room. */
        boolean isFull() {
            return empty == 0;
        }
    }

    /** Sorts an output chest's slots, null for an empty one; what the line does not make counts for nothing. */
    static Output output(List<StackKey> slots, List<Integer> counts, Predicate<StackKey> made,
        Predicate<StackKey> harms) {
        Output output = new Output();
        for (int i = 0; i < slots.size(); i++) {
            StackKey item = slots.get(i);
            if (item == null) output.empty++;
            else if (!made.test(item)) continue;
            else if (harms.test(item)) output.harmful += counts.get(i);
            else {
                output.takable += counts.get(i);
                if (output.next < 0) output.next = i;
            }
        }
        return output;
    }
}
