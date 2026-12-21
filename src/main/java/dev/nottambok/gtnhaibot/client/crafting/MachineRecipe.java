package dev.nottambok.gtnhaibot.client.crafting;

/** What a GregTech recipe asks of the machine that runs it. */
public final class MachineRecipe {

    /** No programmed circuit is required. */
    public static final int NO_CIRCUIT = -1;

    private final String recipeMap;
    private final int euPerTick;
    private final int durationTicks;
    private final int circuit;
    private final String fluidInput;
    private final int fluidAmount;
    private final String fluidOutput;
    private final int fluidOutputAmount;
    private final boolean cleanroom;

    public MachineRecipe(String recipeMap, int euPerTick, int durationTicks, int circuit) {
        this(recipeMap, euPerTick, durationTicks, circuit, null, 0);
    }

    public MachineRecipe(String recipeMap, int euPerTick, int durationTicks, int circuit, String fluidInput,
        int fluidAmount) {
        this(recipeMap, euPerTick, durationTicks, circuit, fluidInput, fluidAmount, null, 0);
    }

    public MachineRecipe(String recipeMap, int euPerTick, int durationTicks, int circuit, String fluidInput,
        int fluidAmount, String fluidOutput, int fluidOutputAmount) {
        this(
            recipeMap,
            euPerTick,
            durationTicks,
            circuit,
            fluidInput,
            fluidAmount,
            fluidOutput,
            fluidOutputAmount,
            false);
    }

    /** @param cleanroom whether the machine must stand inside a running cleanroom */
    public MachineRecipe(String recipeMap, int euPerTick, int durationTicks, int circuit, String fluidInput,
        int fluidAmount, String fluidOutput, int fluidOutputAmount, boolean cleanroom) {
        if (recipeMap == null || recipeMap.length() == 0) throw new IllegalArgumentException("recipe map required");
        if (fluidInput != null && fluidAmount < 1 || fluidOutput != null && fluidOutputAmount < 1)
            throw new IllegalArgumentException("fluid amounts must be positive");
        this.recipeMap = recipeMap;
        this.euPerTick = euPerTick;
        this.durationTicks = durationTicks;
        this.circuit = circuit;
        this.fluidInput = fluidInput;
        this.fluidAmount = fluidInput == null ? 0 : fluidAmount;
        this.fluidOutput = fluidOutput;
        this.fluidOutputAmount = fluidOutput == null ? 0 : fluidOutputAmount;
        this.cleanroom = cleanroom;
    }

    /** The recipe map's unlocalized name, such as gt.recipe.assembler. */
    public String getRecipeMap() {
        return recipeMap;
    }

    public int getEuPerTick() {
        return euPerTick;
    }

    public int getDurationTicks() {
        return durationTicks;
    }

    /** The programmed circuit configuration the machine must be set to, or {@link #NO_CIRCUIT}. */
    public int getCircuit() {
        return circuit;
    }

    /** The registry name of the fluid one craft drains from the machine's input tank, or null. */
    public String getFluidInput() {
        return fluidInput;
    }

    /** Millibuckets of {@link #getFluidInput()} one craft drains. */
    public int getFluidAmount() {
        return fluidAmount;
    }

    /** The fluid one craft puts in the machine's output tank, or null. */
    public String getFluidOutput() {
        return fluidOutput;
    }

    public int getFluidOutputAmount() {
        return fluidOutputAmount;
    }

    /**
     * Whether only a basic machine inside a running cleanroom starts the recipe. A cleanroom that is not yet fully
     * clean voids some outputs.
     */
    public boolean needsCleanroom() {
        return cleanroom;
    }
}
