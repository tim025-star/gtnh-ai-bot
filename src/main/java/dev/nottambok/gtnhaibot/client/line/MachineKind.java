package dev.nottambok.gtnhaibot.client.line;

import dev.nottambok.gtnhaibot.client.crafting.StackKey;

/**
 * One kind of GregTech processing machine a line can be built from, as the loaded pack defines it: the machine block
 * item, the recipe map it runs, and the power it takes.
 */
public final class MachineKind {

    /** The machine's display name, such as "Basic Macerator". */
    public final String name;
    /** The machine's block item, which crafting or a chest provides to place it. */
    public final StackKey item;
    /** The recipe map it runs, such as gt.recipe.macerator. */
    public final String recipeMap;
    /**
     * Voltage tier: 0 ULV, 1 LV, 2 MV, and so on. For a multiblock, the lowest tier its energy hatches may be: the
     * planner chooses the hatches' tier and count from there.
     */
    public final int tier;
    /** The most EU/t one amp at its input voltage carries; for a multiblock, that of hatches of its tier. */
    public final long voltage;
    /**
     * The amps it may draw. For a single block, the recipe map's amperage: GT accepts a recipe of up to voltage times
     * this (the arc furnace's map is 3 A, the thermal centrifuge's 2 A). For a multiblock, 1, which the planner does
     * not use: the amps come from the hatches it chooses.
     */
    public final int amps;
    /** Whether it is a multiblock controller, whose buses and hatches decide its slots and tanks. */
    public final boolean multiblock;
    /** Item input slots, item output slots, input tanks and output tanks; 0 for a multiblock. */
    public final int itemInputs, itemOutputs, fluidInputs, fluidOutputs;
    /**
     * How it overclocks: {@link Overclock.Rules#STANDARD} for single blocks, and for a multiblock what its own
     * processing logic sets, such as the large chemical reactor's perfect overclocks or the blast furnace's heat bonus.
     */
    public final Overclock.Rules overclock;

    public MachineKind(String name, StackKey item, String recipeMap, int tier, long voltage, int amps,
        boolean multiblock, int itemInputs, int itemOutputs, int fluidInputs, int fluidOutputs) {
        this(
            name,
            item,
            recipeMap,
            tier,
            voltage,
            amps,
            multiblock,
            itemInputs,
            itemOutputs,
            fluidInputs,
            fluidOutputs,
            Overclock.Rules.STANDARD);
    }

    public MachineKind(String name, StackKey item, String recipeMap, int tier, long voltage, int amps,
        boolean multiblock, int itemInputs, int itemOutputs, int fluidInputs, int fluidOutputs,
        Overclock.Rules overclock) {
        this.name = name;
        this.item = item;
        this.recipeMap = recipeMap;
        this.tier = tier;
        this.voltage = voltage;
        this.amps = amps;
        this.multiblock = multiblock;
        this.itemInputs = itemInputs;
        this.itemOutputs = itemOutputs;
        this.fluidInputs = fluidInputs;
        this.fluidOutputs = fluidOutputs;
        this.overclock = overclock == null ? Overclock.Rules.STANDARD : overclock;
    }
}
