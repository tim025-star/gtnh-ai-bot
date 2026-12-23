package dev.nottambok.gtnhaibot.client.crafting;

/** A registered fluid container: the empty item, the item it becomes when filled with the fluid, and how much fits. */
public final class FluidContainer {

    private final StackKey empty;
    private final StackKey filled;
    private final String fluid;
    private final int capacity;
    private final boolean hazardous;

    public FluidContainer(StackKey empty, StackKey filled, String fluid, int capacity) {
        this(empty, filled, fluid, capacity, false);
    }

    /** @param hazardous whether the filled container burns or irradiates whoever carries it */
    public FluidContainer(StackKey empty, StackKey filled, String fluid, int capacity, boolean hazardous) {
        if (empty == null || filled == null || fluid == null || capacity < 1)
            throw new IllegalArgumentException("container needs an empty and filled item, a fluid, and a capacity");
        this.empty = empty;
        this.filled = filled;
        this.fluid = fluid;
        this.capacity = capacity;
        this.hazardous = hazardous;
    }

    public boolean isHazardous() {
        return hazardous;
    }

    public StackKey getEmpty() {
        return empty;
    }

    public StackKey getFilled() {
        return filled;
    }

    public String getFluid() {
        return fluid;
    }

    /** Millibuckets the container holds; filling and emptying always move exactly this much. */
    public int getCapacity() {
        return capacity;
    }
}
