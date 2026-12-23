package dev.nottambok.gtnhaibot.client.crafting;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class RecipeDefinition {

    /** GregTech counts output chances in hundredths of a percent; this is a certain output. */
    public static final int CERTAIN = 10000;

    private final String id;
    private final String provider;
    private final RecipeStation station;
    private final String stationId;
    private final StackKey output;
    private final int outputCount;
    private final List<IngredientRequirement> slots;
    private final int width;
    private final int height;
    private final boolean shaped;
    private final boolean executable;
    private final MachineRecipe machine;
    private final FluidContainer outputContainer;
    private final boolean hazardous;
    private final int outputChance;

    public RecipeDefinition(String id, String provider, RecipeStation station, String stationId, StackKey output,
        int outputCount, List<IngredientRequirement> slots, int width, int height, boolean shaped, boolean executable) {
        this(id, provider, station, stationId, output, outputCount, slots, width, height, shaped, executable, null);
    }

    public RecipeDefinition(String id, String provider, RecipeStation station, String stationId, StackKey output,
        int outputCount, List<IngredientRequirement> slots, int width, int height, boolean shaped, boolean executable,
        MachineRecipe machine) {
        this(
            id,
            provider,
            station,
            stationId,
            output,
            outputCount,
            slots,
            width,
            height,
            shaped,
            executable,
            machine,
            null);
    }

    /**
     * @param outputContainer for a machine recipe whose output is its fluid: the container the fluid is drawn into from
     *                        the output tank; the output is that container filled
     */
    public RecipeDefinition(String id, String provider, RecipeStation station, String stationId, StackKey output,
        int outputCount, List<IngredientRequirement> slots, int width, int height, boolean shaped, boolean executable,
        MachineRecipe machine, FluidContainer outputContainer) {
        this(
            id,
            provider,
            station,
            stationId,
            output,
            outputCount,
            slots,
            width,
            height,
            shaped,
            executable,
            machine,
            outputContainer,
            outputContainer != null && outputContainer.isHazardous());
    }

    /** @param hazardous whether running it means carrying an item that burns or irradiates its carrier */
    public RecipeDefinition(String id, String provider, RecipeStation station, String stationId, StackKey output,
        int outputCount, List<IngredientRequirement> slots, int width, int height, boolean shaped, boolean executable,
        MachineRecipe machine, FluidContainer outputContainer, boolean hazardous) {
        this(
            id,
            provider,
            station,
            stationId,
            output,
            outputCount,
            slots,
            width,
            height,
            shaped,
            executable,
            machine,
            outputContainer,
            hazardous,
            CERTAIN);
    }

    /** @param outputChance how likely one run makes the output, out of {@link #CERTAIN} */
    public RecipeDefinition(String id, String provider, RecipeStation station, String stationId, StackKey output,
        int outputCount, List<IngredientRequirement> slots, int width, int height, boolean shaped, boolean executable,
        MachineRecipe machine, FluidContainer outputContainer, boolean hazardous, int outputChance) {
        if (id == null || id.length() == 0) throw new IllegalArgumentException("recipe id required");
        if (output == null || outputCount < 1) throw new IllegalArgumentException("recipe output required");
        if (outputChance < 1 || outputChance > CERTAIN)
            throw new IllegalArgumentException("output chance out of range");
        this.id = id;
        this.provider = provider;
        this.station = station;
        this.stationId = stationId == null ? "" : stationId;
        this.output = output;
        this.outputCount = outputCount;
        this.slots = Collections.unmodifiableList(new ArrayList<IngredientRequirement>(slots));
        this.width = width;
        this.height = height;
        this.shaped = shaped;
        this.executable = executable;
        this.machine = machine;
        this.outputContainer = outputContainer;
        this.hazardous = hazardous;
        this.outputChance = outputChance;
    }

    /** Whether running it means carrying an item that burns or irradiates its carrier, such as a molten cell. */
    public boolean isHazardous() {
        return hazardous;
    }

    public String getId() {
        return id;
    }

    public String getProvider() {
        return provider;
    }

    public RecipeStation getStation() {
        return station;
    }

    public String getStationId() {
        return stationId;
    }

    public StackKey getOutput() {
        return output;
    }

    public int getOutputCount() {
        return outputCount;
    }

    /** How likely one run makes the output, out of {@link #CERTAIN}. A GregTech machine rolls each output alone. */
    public int getOutputChance() {
        return outputChance;
    }

    /**
     * Whether a run may make less than the recipe lists: a chanced output, or a cleanroom that is not yet fully clean
     * and voids some.
     */
    public boolean isYieldUncertain() {
        return outputChance < CERTAIN || machine != null && machine.needsCleanroom();
    }

    /** The runs that make the amount on average; a chanced output needs more runs than its count alone says. */
    public int craftsFor(int amount) {
        long perRun = (long) outputCount * outputChance;
        return (int) ((amount * (long) CERTAIN + perRun - 1) / perRun);
    }

    /** What the runs make on average, rounded down; the whole count for a certain output. */
    public int expectedOutput(int crafts) {
        return (int) ((long) crafts * outputCount * outputChance / CERTAIN);
    }

    public List<IngredientRequirement> getSlots() {
        return slots;
    }

    /**
     * The slots merged by ingredient, so eight brick slots are produced as one smelt of eight rather than eight
     * separate steps that each round their fuel up.
     */
    public List<IngredientRequirement> getCombinedIngredients() {
        Map<String, IngredientRequirement> combined = new LinkedHashMap<String, IngredientRequirement>();
        for (IngredientRequirement slot : slots) {
            if (slot == null) continue;
            String key = slot.isConsumed() + ":" + slot.getAlternatives();
            IngredientRequirement seen = combined.get(key);
            combined.put(
                key,
                seen == null ? slot
                    : new IngredientRequirement(
                        slot.getAlternatives(),
                        seen.getCount() + slot.getCount(),
                        slot.isConsumed()));
        }
        return new ArrayList<IngredientRequirement>(combined.values());
    }

    /**
     * What the planner must supply for one craft: the combined ingredients and, for a machine recipe, each fluid
     * input poured from cells or, for a basic machine, already in that machine's own tank. Fluid in a basic
     * machine's tank cannot reach the hatches a recipe that needs a multiblock is poured into.
     */
    public List<IngredientRequirement> getRequirements() {
        List<IngredientRequirement> requirements = getCombinedIngredients();
        if (machine != null) for (MachineRecipe.Fluid fluid : machine.getFluidInputs()) requirements.add(
            new IngredientRequirement(
                machine.fitsBasicMachine()
                    ? Arrays
                        .asList(Fluids.inTank(machine.getRecipeMap(), fluid.getName()), Fluids.bulk(fluid.getName()))
                    : Arrays.asList(Fluids.bulk(fluid.getName())),
                fluid.getAmount(),
                true));
        // The fluid output is drawn into empty containers, which become the filled output.
        if (outputContainer != null)
            requirements.add(new IngredientRequirement(Arrays.asList(outputContainer.getEmpty()), outputCount, true));
        return requirements;
    }

    /** The container a fluid output is drawn into, or null when the output is an item. */
    public FluidContainer getOutputContainer() {
        return outputContainer;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public boolean isShaped() {
        return shaped;
    }

    /** Whether some executor can run the recipe at all; a machine recipe also needs a machine that can run it. */
    public boolean isExecutable() {
        return executable;
    }

    /** The machine a GregTech recipe needs, or null for crafting and furnace recipes. */
    public MachineRecipe getMachine() {
        return machine;
    }
}
