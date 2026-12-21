package dev.nottambok.gtnhaibot.client.crafting;

/**
 * A GregTech multiblock the bot may load, as the client sees it: the recipe map it runs and what its energy hatches,
 * coils, buses and hatches allow. One with a problem, such as needing maintenance, runs nothing until a player fixes
 * it, but still says why.
 */
public final class MultiblockCapability {

    private final String name;
    private final String recipeMap;
    private final long euPerTick;
    private final int inputSlots;
    private final int fluidInputs;
    private final int fluidOutputs;
    private final boolean outputBus;
    private final int heat;
    private final String problem;

    /**
     * @param name         how to name the machine to the player, such as "Electric Blast Furnace at 1,64,-3"
     * @param euPerTick    the most EU/t its energy hatches let a recipe draw
     * @param inputSlots   item slots of its largest input bus, 0 without one
     * @param fluidInputs  its input hatches, each of which takes one fluid
     * @param fluidOutputs how many different fluids its output hatches can hold
     * @param heat         its coil heat in kelvin, or -1 when it has no coils
     * @param problem      why it can run nothing now, such as "needs maintenance", or null
     */
    public MultiblockCapability(String name, String recipeMap, long euPerTick, int inputSlots, int fluidInputs,
        int fluidOutputs, boolean outputBus, int heat, String problem) {
        if (recipeMap == null) throw new IllegalArgumentException("recipe map required");
        this.name = name;
        this.recipeMap = recipeMap;
        this.euPerTick = euPerTick;
        this.inputSlots = inputSlots;
        this.fluidInputs = fluidInputs;
        this.fluidOutputs = fluidOutputs;
        this.outputBus = outputBus;
        this.heat = heat;
        this.problem = problem;
    }

    public String getName() {
        return name;
    }

    public String getRecipeMap() {
        return recipeMap;
    }

    /** Why it cannot run the recipe, worded to follow its name, or null when it can. */
    public String refusal(RecipeDefinition recipe) {
        if (problem != null) return problem;
        // A multiblock round counts as done only when it made the whole output, which a chanced output may not.
        if (recipe.isYieldUncertain()) return "is not used for outputs made only by chance";
        MachineRecipe machine = recipe.getMachine();
        if (machine.getEuPerTick() > euPerTick)
            return "takes at most " + euPerTick + " EU/t; the recipe needs " + machine.getEuPerTick();
        if (machine.getHeat() > 0 && machine.getHeat() > heat) return heat < 0 ? "has no heating coils"
            : "has coils reaching " + heat + " K; the recipe needs " + machine.getHeat() + " K";
        int items = recipe.getCombinedIngredients()
            .size();
        // The programmed circuit is set in the input bus.
        if ((items > 0 || machine.getCircuit() != MachineRecipe.NO_CIRCUIT) && inputSlots == 0)
            return "has no input bus";
        if (items > inputSlots)
            return "has an input bus of " + inputSlots + " slots; the recipe needs " + items + " different items";
        int fluidsIn = machine.getFluidInputs()
            .size();
        if (fluidsIn > fluidInputs) return "has " + fluidInputs + " input hatches; the recipe needs " + fluidsIn;
        int fluidsOut = machine.getFluidOutputs()
            .size();
        if (fluidsOut > fluidOutputs)
            return "has room for " + fluidOutputs + " output fluids; the recipe makes " + fluidsOut;
        if (recipe.getOutputContainer() == null && !outputBus) return "has no output bus";
        return null;
    }
}
