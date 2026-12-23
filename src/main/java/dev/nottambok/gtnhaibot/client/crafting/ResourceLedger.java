package dev.nottambok.gtnhaibot.client.crafting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The stock a plan draws from. A scanned base holds thousands of item kinds and the planner copies the ledger for every
 * branch it tries, so stock is indexed by item id and each copy records only the items its branch changed, on top of a
 * starting stock that copies share.
 */
public final class ResourceLedger {

    public enum Source {
        INVENTORY,
        CHEST
    }

    public static final class Withdrawal {

        private final Source source;
        private final StackKey key;
        private final int count;

        Withdrawal(Source source, StackKey key, int count) {
            this.source = source;
            this.key = key;
            this.count = count;
        }

        public Source getSource() {
            return source;
        }

        public StackKey getKey() {
            return key;
        }

        public int getCount() {
            return count;
        }
    }

    /** One source's stock: a shared, never-modified base and this ledger's own copies of the items it changed. */
    private static final class Stock {

        private final Map<String, Map<StackKey, Integer>> base;
        private final Map<String, Map<StackKey, Integer>> changed;

        private Stock(Map<StackKey, Integer> counts) {
            base = new HashMap<String, Map<StackKey, Integer>>();
            for (Map.Entry<StackKey, Integer> entry : counts.entrySet()) {
                if (entry.getValue()
                    .intValue() <= 0) continue;
                Map<StackKey, Integer> item = base.get(
                    entry.getKey()
                        .getItemId());
                if (item == null) {
                    item = new LinkedHashMap<StackKey, Integer>();
                    base.put(
                        entry.getKey()
                            .getItemId(),
                        item);
                }
                item.put(entry.getKey(), entry.getValue());
            }
            changed = new HashMap<String, Map<StackKey, Integer>>();
        }

        private Stock(Stock other) {
            base = other.base;
            changed = new HashMap<String, Map<StackKey, Integer>>();
            for (Map.Entry<String, Map<StackKey, Integer>> entry : other.changed.entrySet())
                changed.put(entry.getKey(), new LinkedHashMap<StackKey, Integer>(entry.getValue()));
        }

        private Map<StackKey, Integer> read(String itemId) {
            Map<StackKey, Integer> item = changed.get(itemId);
            if (item == null) item = base.get(itemId);
            return item == null ? Collections.<StackKey, Integer>emptyMap() : item;
        }

        private Map<StackKey, Integer> write(String itemId) {
            Map<StackKey, Integer> item = changed.get(itemId);
            if (item == null) {
                Map<StackKey, Integer> shared = base.get(itemId);
                item = shared == null ? new LinkedHashMap<StackKey, Integer>()
                    : new LinkedHashMap<StackKey, Integer>(shared);
                changed.put(itemId, item);
            }
            return item;
        }

        /** The stocked keys matching any alternative, each once, in the order of the alternatives. */
        private List<StackKey> matching(List<StackKey> alternatives) {
            List<StackKey> keys = new ArrayList<StackKey>();
            // Ore-dictionary ingredients list a hundred or more variants, mostly of different items.
            Set<String> seen = alternatives.size() > 1 ? new HashSet<String>() : null;
            for (int i = 0; i < alternatives.size(); i++) {
                String itemId = alternatives.get(i)
                    .getItemId();
                if (seen != null && !seen.add(itemId)) continue;
                Map<StackKey, Integer> item = read(itemId);
                if (item.isEmpty()) continue;
                for (StackKey key : item.keySet()) if (matchesAny(alternatives, key)) keys.add(key);
            }
            return keys;
        }

        /**
         * The stocked keys matching any alternative, most plentiful first and then by name, so which variant a plan
         * takes does not depend on map order and a small stack is not drained while a large one is at hand.
         */
        private List<StackKey> plentifulFirst(List<StackKey> alternatives) {
            List<StackKey> keys = matching(alternatives);
            if (keys.size() > 1) Collections.sort(keys, new Comparator<StackKey>() {

                @Override
                public int compare(StackKey left, StackKey right) {
                    int byCount = Integer.compare(countOf(right), countOf(left));
                    return byCount != 0 ? byCount
                        : left.canonical()
                            .compareTo(right.canonical());
                }
            });
            return keys;
        }

        private int countOf(StackKey key) {
            return read(key.getItemId()).get(key)
                .intValue();
        }

        private int count(List<StackKey> alternatives) {
            int count = 0;
            for (StackKey key : matching(alternatives)) count += countOf(key);
            return count;
        }

        private void add(StackKey key, int count) {
            Map<StackKey, Integer> item = write(key.getItemId());
            Integer current = item.get(key);
            item.put(key, Integer.valueOf((current == null ? 0 : current.intValue()) + count));
        }

        /** Takes up to the requested count of one key; returns how many it took. */
        private int take(StackKey key, int requested) {
            Map<StackKey, Integer> item = write(key.getItemId());
            Integer current = item.get(key);
            int available = current == null ? 0 : current.intValue();
            int taken = Math.min(available, requested);
            if (taken == available) item.remove(key);
            else item.put(key, Integer.valueOf(available - taken));
            return taken;
        }
    }

    private final Stock inventory;
    private final Stock chests;
    private final List<Withdrawal> withdrawals;

    public ResourceLedger(Map<StackKey, Integer> inventory, Map<StackKey, Integer> chests) {
        this(new Stock(inventory), new Stock(chests), new ArrayList<Withdrawal>());
    }

    private ResourceLedger(Stock inventory, Stock chests, List<Withdrawal> withdrawals) {
        this.inventory = inventory;
        this.chests = chests;
        this.withdrawals = withdrawals;
    }

    public ResourceLedger copy() {
        return new ResourceLedger(new Stock(inventory), new Stock(chests), new ArrayList<Withdrawal>(withdrawals));
    }

    public int count(List<StackKey> alternatives) {
        return inventory.count(alternatives) + chests.count(alternatives);
    }

    public int count(StackKey key) {
        return count(Collections.singletonList(key));
    }

    public int countInventory(StackKey key) {
        return inventory.count(Collections.singletonList(key));
    }

    public int moveFromChestToInventory(StackKey key, int requested) {
        int moved = 0;
        for (StackKey stocked : chests.plentifulFirst(Collections.singletonList(key))) {
            if (moved >= requested) break;
            int taken = chests.take(stocked, requested - moved);
            withdrawals.add(new Withdrawal(Source.CHEST, stocked, taken));
            inventory.add(stocked, taken);
            moved += taken;
        }
        return moved;
    }

    public int retainInInventory(List<StackKey> alternatives, int requested) {
        int remaining = requested - inventory.count(alternatives);
        if (remaining <= 0) return requested;
        for (StackKey stocked : chests.plentifulFirst(alternatives)) {
            if (remaining <= 0) break;
            remaining -= moveFromChestToInventory(stocked, remaining);
        }
        return requested - Math.max(0, remaining);
    }

    public int consume(List<StackKey> alternatives, int requested) {
        int remaining = consumeFrom(inventory, alternatives, requested, Source.INVENTORY);
        remaining = consumeFrom(chests, alternatives, remaining, Source.CHEST);
        return requested - remaining;
    }

    public void addInventory(StackKey key, int count) {
        inventory.add(key, count);
    }

    public List<Withdrawal> getWithdrawals() {
        return new ArrayList<Withdrawal>(withdrawals);
    }

    private int consumeFrom(Stock source, List<StackKey> alternatives, int requested, Source sourceKind) {
        int remaining = requested;
        for (StackKey key : source.plentifulFirst(alternatives)) {
            if (remaining <= 0) break;
            int taken = source.take(key, remaining);
            withdrawals.add(new Withdrawal(sourceKind, key, taken));
            remaining -= taken;
        }
        return remaining;
    }

    private static boolean matchesAny(List<StackKey> alternatives, StackKey actual) {
        for (int i = 0; i < alternatives.size(); i++) {
            if (alternatives.get(i)
                .matches(actual)) return true;
        }
        return false;
    }
}
