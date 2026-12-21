package dev.nottambok.gtnhaibot.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/**
 * Finds items by display name, so a request like "LV pump" can be turned into the exact id@damage the crafting planner
 * needs. GregTech parts share a few item ids and differ only by damage, so names are the only way to tell them apart.
 */
final class ItemSearch {

    private static final int MAX_RESULTS = 15;

    private List<String[]> index;

    /** Returns up to 15 "id@damage = Name" lines whose name contains every word of the query, best matches first. */
    String find(String query) {
        String[] words = query.trim()
            .toLowerCase(Locale.ROOT)
            .split("\\s+");
        if (words.length == 0 || words[0].length() == 0) return "ITEM query required";
        List<String[]> exact = new ArrayList<String[]>();
        List<String[]> partial = new ArrayList<String[]>();
        String phrase = query.trim()
            .toLowerCase(Locale.ROOT);
        for (String[] entry : index()) {
            String name = entry[1].toLowerCase(Locale.ROOT);
            boolean all = true;
            for (String word : words) {
                if (!name.contains(word)) {
                    all = false;
                    break;
                }
            }
            if (!all) continue;
            (name.equals(phrase) ? exact : partial).add(entry);
        }
        // Shorter names are closer to the query: "Electric Pump (LV)" before "Electric Pump (LV) Cover".
        Collections.sort(partial, new Comparator<String[]>() {

            @Override
            public int compare(String[] left, String[] right) {
                return Integer.compare(left[1].length(), right[1].length());
            }
        });
        exact.addAll(partial);
        StringBuilder out = new StringBuilder("ITEM \"").append(query.trim())
            .append("\" matches=")
            .append(exact.size());
        for (int i = 0; i < exact.size() && i < MAX_RESULTS; i++) {
            out.append(" | ")
                .append(exact.get(i)[0])
                .append(" = ")
                .append(exact.get(i)[1]);
        }
        return out.toString();
    }

    /** Built once: listing every variant of every item takes about a second. */
    private List<String[]> index() {
        if (index != null) return index;
        List<String[]> entries = new ArrayList<String[]>();
        List<ItemStack> variants = new ArrayList<ItemStack>();
        for (Object object : Item.itemRegistry) {
            if (!(object instanceof Item)) continue;
            Item item = (Item) object;
            Object id = Item.itemRegistry.getNameForObject(item);
            if (id == null) continue;
            variants.clear();
            try {
                item.getSubItems(item, item.getCreativeTab(), variants);
            } catch (RuntimeException ignored) {
                continue;
            }
            for (ItemStack stack : variants) {
                if (stack == null) continue;
                try {
                    entries.add(new String[] { id + "@" + stack.getItemDamage(), stack.getDisplayName() });
                } catch (RuntimeException ignored) {}
            }
        }
        index = entries;
        return index;
    }
}
