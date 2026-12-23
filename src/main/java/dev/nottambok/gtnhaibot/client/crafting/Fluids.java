package dev.nottambok.gtnhaibot.client.crafting;

/**
 * Fluids are planned like items counted in millibuckets, under keys that no item uses. Fluid poured from cells and
 * buckets is "bulk" fluid; fluid already in a machine's tank cannot leave that machine, so it only counts for
 * recipes of that machine's recipe map.
 */
public final class Fluids {

    private static final String BULK = "fluid:";
    private static final String TANK = "tank:";
    /** Millibuckets weighed like one item when the planner compares costs: a molten ingot's worth. */
    static final double MILLIBUCKETS_PER_ITEM = 144.0D;

    private Fluids() {}

    /** Fluid in cells or buckets, poured into whichever machine needs it. */
    public static StackKey bulk(String fluid) {
        return new StackKey(BULK + fluid, 0, "");
    }

    /** Fluid already in the input tank of a machine that runs the recipe map. */
    public static StackKey inTank(String recipeMap, String fluid) {
        return new StackKey(TANK + recipeMap + "/" + fluid, 0, "");
    }

    /** The fluid's registry name, or null when the key is an item. */
    public static String fluidOf(StackKey key) {
        String id = key.getItemId();
        if (id.startsWith(BULK)) return id.substring(BULK.length());
        if (id.startsWith(TANK)) return id.substring(id.lastIndexOf('/') + 1);
        return null;
    }

    public static boolean isFluid(StackKey key) {
        return fluidOf(key) != null;
    }

    /** "144 mB of molten.solderingalloy" for a fluid, "3 x id@damage" for an item. */
    public static String describe(StackKey key, int amount) {
        String fluid = fluidOf(key);
        return fluid == null ? amount + " x " + key.canonical() : amount + " mB of " + fluid;
    }
}
