package dev.nottambok.gtnhaibot.client.crafting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What a GregTech recipe asks of the machine that runs it. */
public final class MachineRecipe {

    /** No programmed circuit is required. */
    public static final int NO_CIRCUIT = -1;

    /** A fluid a recipe drains or makes, and how many millibuckets of it one craft moves. */
    public static final class Fluid {

        private final String name;
        private final int amount;

        public Fluid(String name, int amount) {
            if (name == null || amount < 1) throw new IllegalArgumentException("fluid amounts must be positive");
            this.name = name;
            this.amount = amount;
        }

        /** The fluid's registry name. */
        public String getName() {
            return name;
        }

        public int getAmount() {
            return amount;
        }
    }

    private final String recipeMap;
    private final int euPerTick;
    private final int durationTicks;
    private final int circuit;
    private final List<Fluid> fluidInputs;
    private final List<Fluid> fluidOutputs;
    private final int heat;
    private final boolean cleanroom;
    private final Map<StackKey, Integer> itemOutputs;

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
            fluidInput == null ? Collections.<Fluid>emptyList()
                : Collections.singletonList(new Fluid(fluidInput, fluidAmount)),
            fluidOutput == null ? Collections.<Fluid>emptyList()
                : Collections.singletonList(new Fluid(fluidOutput, fluidOutputAmount)),
            0,
            false);
    }

    /**
     * @param heat      the coil heat in kelvin the machine must reach, as the blast furnace asks; 0 for none
     * @param cleanroom whether the machine must stand inside a running cleanroom
     */
    public MachineRecipe(String recipeMap, int euPerTick, int durationTicks, int circuit, List<Fluid> fluidInputs,
        List<Fluid> fluidOutputs, int heat, boolean cleanroom) {
        this(
            recipeMap,
            euPerTick,
            durationTicks,
            circuit,
            fluidInputs,
            fluidOutputs,
            heat,
            cleanroom,
            Collections.<StackKey, Integer>emptyMap());
    }

    /** @param itemOutputs every item one craft can make, with the most of each it makes */
    public MachineRecipe(String recipeMap, int euPerTick, int durationTicks, int circuit, List<Fluid> fluidInputs,
        List<Fluid> fluidOutputs, int heat, boolean cleanroom, Map<StackKey, Integer> itemOutputs) {
        if (recipeMap == null || recipeMap.length() == 0) throw new IllegalArgumentException("recipe map required");
        this.recipeMap = recipeMap;
        this.euPerTick = euPerTick;
        this.durationTicks = durationTicks;
        this.circuit = circuit;
        this.fluidInputs = Collections.unmodifiableList(new ArrayList<Fluid>(fluidInputs));
        this.fluidOutputs = Collections.unmodifiableList(new ArrayList<Fluid>(fluidOutputs));
        this.heat = Math.max(0, heat);
        this.cleanroom = cleanroom;
        this.itemOutputs = Collections.unmodifiableMap(new LinkedHashMap<StackKey, Integer>(itemOutputs));
    }

    /**
     * Every item one craft can make, chanced ones included, with the most of each one craft makes; empty when not
     * known. The machine's output slots hold these and nothing else of the craft's.
     */
    public Map<StackKey, Integer> getItemOutputs() {
        return itemOutputs;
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

    /** Every fluid one craft drains, in the recipe's order. */
    public List<Fluid> getFluidInputs() {
        return fluidInputs;
    }

    /** Every fluid one craft makes, in the recipe's order. */
    public List<Fluid> getFluidOutputs() {
        return fluidOutputs;
    }

    /** The coil heat in kelvin the machine must reach, or 0 when the recipe needs none. */
    public int getHeat() {
        return heat;
    }

    /**
     * Whether a single-block basic machine can run it: one input and one output tank at most, and no heat. Anything
     * more needs a multiblock's hatches and coils.
     */
    public boolean fitsBasicMachine() {
        return fluidInputs.size() <= 1 && fluidOutputs.size() <= 1 && heat == 0;
    }

    /** The registry name of the first fluid one craft drains, or null; a basic machine's only one. */
    public String getFluidInput() {
        return fluidInputs.isEmpty() ? null
            : fluidInputs.get(0)
                .getName();
    }

    /** Millibuckets of {@link #getFluidInput()} one craft drains. */
    public int getFluidAmount() {
        return fluidInputs.isEmpty() ? 0
            : fluidInputs.get(0)
                .getAmount();
    }

    /** The first fluid one craft makes, or null; a basic machine's only one. */
    public String getFluidOutput() {
        return fluidOutputs.isEmpty() ? null
            : fluidOutputs.get(0)
                .getName();
    }

    public int getFluidOutputAmount() {
        return fluidOutputs.isEmpty() ? 0
            : fluidOutputs.get(0)
                .getAmount();
    }

    /**
     * Whether only a basic machine inside a running cleanroom starts the recipe. A cleanroom that is not yet fully
     * clean voids some outputs.
     */
    public boolean needsCleanroom() {
        return cleanroom;
    }
}
