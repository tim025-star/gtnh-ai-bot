package dev.nottambok.gtnhaibot.client.power;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.nottambok.gtnhaibot.client.crafting.MachineRecipe;

/**
 * What the loaded recipes say about power: the fuels each generator's fuel map lists with their value, and the machine
 * recipes that turn fluids into other fluids, through which a fuel may be made from what the base has. Filled while
 * the recipe index walks the GregTech recipe maps.
 */
public final class PowerCatalog {

    /** A machine recipe that drains fluids and makes fluids, with the items it also consumes. */
    public static final class FluidRecipe {

        private final MachineRecipe machine;
        private final List<String> items;

        public FluidRecipe(MachineRecipe machine, List<String> items) {
            if (machine.getFluidInputs()
                .isEmpty()
                || machine.getFluidOutputs()
                    .isEmpty())
                throw new IllegalArgumentException("a fluid recipe drains and makes fluids");
            this.machine = machine;
            this.items = Collections.unmodifiableList(new ArrayList<String>(items));
        }

        public MachineRecipe getMachine() {
            return machine;
        }

        /** Consumed item inputs, such as "2 x gregtech:gt.metaitem.01@2017". */
        public List<String> getItems() {
            return items;
        }

        /** Millibuckets of the fluid one craft makes, or 0. */
        int makes(String fluid) {
            for (MachineRecipe.Fluid output : machine.getFluidOutputs()) if (output.getName()
                .equals(fluid)) return output.getAmount();
            return 0;
        }
    }

    private static final Set<String> FUEL_MAPS = new HashSet<String>();

    static {
        for (GeneratorType type : GeneratorType.values()) if (type.fuelMap() != null) FUEL_MAPS.add(type.fuelMap());
    }

    private final Map<String, Map<String, Integer>> fuels = new HashMap<String, Map<String, Integer>>();
    private final Map<String, List<FluidRecipe>> byOutput = new HashMap<String, List<FluidRecipe>>();

    /** Whether the recipe map lists fuels of a generator the planner knows. */
    public static boolean isFuelMap(String recipeMap) {
        return FUEL_MAPS.contains(recipeMap);
    }

    /** Records a fuel's value in a fuel map; a fuel listed twice keeps its best value. */
    public void addFuel(String fuelMap, String fluid, int value) {
        if (fluid == null || value <= 0) return;
        Map<String, Integer> map = fuels.get(fuelMap);
        if (map == null) fuels.put(fuelMap, map = new HashMap<String, Integer>());
        Integer known = map.get(fluid);
        if (known == null || known.intValue() < value) map.put(fluid, Integer.valueOf(value));
    }

    public void addFluidRecipe(FluidRecipe recipe) {
        for (MachineRecipe.Fluid output : recipe.getMachine()
            .getFluidOutputs()) {
            List<FluidRecipe> makers = byOutput.get(output.getName());
            if (makers == null) byOutput.put(output.getName(), makers = new ArrayList<FluidRecipe>());
            makers.add(recipe);
        }
    }

    /** Fuel to its value in the fuel map. */
    public Map<String, Integer> fuels(String fuelMap) {
        Map<String, Integer> map = fuelMap == null ? null : fuels.get(fuelMap);
        return map == null ? Collections.<String, Integer>emptyMap() : Collections.unmodifiableMap(map);
    }

    /** The fluid recipes that make the fluid. */
    public List<FluidRecipe> makers(String fluid) {
        List<FluidRecipe> makers = byOutput.get(fluid);
        return makers == null ? Collections.<FluidRecipe>emptyList() : makers;
    }
}
