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
 * Finds how a fuel can be made from a fluid the base has, through the loaded fluid recipes: the main line from a
 * supplied fluid to the fuel, what each step drains besides it, and which machines the base lacks for it. A step's
 * other fluids count as covered when the base has them or makes them in one step on machines it has; anything else is
 * reported as needed rather than assumed, and what the search limit left unchecked is reported as such.
 */
final class FuelChains {

    /** A way to the fuel from one supplied fluid. */
    static final class Chain {

        final PowerPlanner.Supply root;
        /** Root first. */
        final List<PowerCatalog.FluidRecipe> steps;
        /** The fluids of the main line: the root's, then the one each step makes. */
        final List<String> line;
        /** Millibuckets of the end fluid per millibucket of the root fluid. */
        final double yield;
        /** Recipe maps (with the EU/t asked) no machine of the base runs. */
        final List<String> missing;
        /** Fluids a step also drains that the base neither has nor makes. */
        final List<String> needs;
        /** Fluids a step also drains that the base has or makes, and items steps consume (not checked). */
        final List<String> uses;
        /** Fluids a step also drains that the search limit kept from being checked. */
        final List<String> unchecked;

        private Chain(PowerPlanner.Supply root, List<PowerCatalog.FluidRecipe> steps, List<String> line, double yield,
            List<String> missing, List<String> needs, List<String> uses, List<String> unchecked) {
            this.root = root;
            this.steps = steps;
            this.line = line;
            this.yield = yield;
            this.missing = missing;
            this.needs = needs;
            this.uses = uses;
            this.unchecked = unchecked;
        }

        static Chain direct(PowerPlanner.Supply supply) {
            List<String> none = Collections.emptyList();
            return new Chain(
                supply,
                Collections.<PowerCatalog.FluidRecipe>emptyList(),
                Collections.singletonList(supply.fluid),
                1.0D,
                none,
                none,
                none,
                none);
        }

        /** What the base lacks for this chain: machines and fluids. */
        int gaps() {
            return missing.size() + needs.size();
        }

        /**
         * 0 for a continuous source the base can use now, 1 for such a stock, 2 for a continuous source that needs
         * machines or fluids, 3 for such a stock.
         */
        int readiness() {
            return (gaps() == 0 ? 0 : 2) + (root.continuous ? 0 : 1);
        }
    }

    /** Recipe options one fuel's search may look at; GTNH has tens of thousands of fluid recipes. */
    private static final int BUDGET = 2000;
    /** What {@link #coveredBy} answers when the budget ran out first; no fluid is named so. */
    private static final String UNCHECKED = "";

    private final PowerCatalog catalog;
    private final Map<String, PowerPlanner.Supply> supplies;
    /** Recipe map to the most EU/t one of the base's machines for it accepts; 0 when unknown. */
    private final Map<String, Long> machines;
    /**
     * The best way to make a fluid in at most so many steps, by "fluid@steps", null when there is none; only complete
     * searches are kept. The fluids on the line that led there are left out of a search, so a kept answer may miss a
     * route through a fluid another line excludes; such routes run in a circle and rarely win.
     */
    private final Map<String, Chain> made = new HashMap<String, Chain>();
    /** How the base covers a fluid a step also drains, or null when it does not; only complete checks are kept. */
    private final Map<String, String> covered = new HashMap<String, String>();
    /** Fuels whose search the budget stopped. */
    private final Set<String> cut = new HashSet<String>();
    private int budget;

    FuelChains(PowerCatalog catalog, Map<String, PowerPlanner.Supply> supplies, Map<String, Long> machines) {
        this.catalog = catalog;
        this.supplies = supplies;
        this.machines = machines;
    }

    /**
     * The best way to make the fluid from another supplied fluid in at most the steps, or null. Shorter routes are
     * searched in full before longer ones, so a fluid with hundreds of makers cannot spend the budget before a
     * one-step route is seen.
     */
    Chain best(String fluid, int maxSteps) {
        budget = BUDGET;
        Set<String> path = new HashSet<String>();
        path.add(fluid);
        Chain best = null;
        for (int steps = 1; steps <= maxSteps && budget >= 0; steps++) {
            Chain found = viaMakers(fluid, steps, path);
            if (found != null && (best == null || compare(found, best) < 0)) best = found;
        }
        if (budget < 0) cut.add(fluid);
        return best;
    }

    /** Whether the budget stopped the search for the fuel, so a better route may exist. */
    boolean wasCut(String fluid) {
        return cut.contains(fluid);
    }

    private Chain search(String fluid, int stepsLeft, Set<String> path) {
        PowerPlanner.Supply supply = supplies.get(fluid);
        Chain direct = supply == null ? null : Chain.direct(supply);
        // A stock runs out, so a fluid in a tank is still traced back to a continuous source.
        if (direct != null && supply.continuous || stepsLeft <= 0) return direct;
        path.add(fluid);
        try {
            Chain made = viaMakers(fluid, stepsLeft, path);
            return made == null || direct != null && compare(direct, made) <= 0 ? direct : made;
        } finally {
            path.remove(fluid);
        }
    }

    private Chain viaMakers(String fluid, int stepsLeft, Set<String> path) {
        String key = fluid + "@" + stepsLeft;
        if (made.containsKey(key)) {
            Chain known = made.get(key);
            return known == null || Collections.disjoint(known.line, path) ? known : null;
        }
        Chain best = null;
        for (PowerCatalog.FluidRecipe recipe : catalog.makers(fluid)) {
            if (--budget < 0) return best;
            int amount = recipe.makes(fluid);
            for (MachineRecipe.Fluid input : recipe.getMachine()
                .getFluidInputs()) {
                if (path.contains(input.getName())) continue;
                Chain from = search(input.getName(), stepsLeft - 1, path);
                if (from == null) continue;
                Chain candidate = extend(from, recipe, input, fluid, amount);
                if (best == null || compare(candidate, best) < 0) best = candidate;
            }
        }
        if (budget >= 0) made.put(key, best);
        return best;
    }

    private Chain extend(Chain from, PowerCatalog.FluidRecipe recipe, MachineRecipe.Fluid mainInput, String fluid,
        int amount) {
        List<PowerCatalog.FluidRecipe> steps = new ArrayList<PowerCatalog.FluidRecipe>(from.steps);
        steps.add(recipe);
        List<String> line = new ArrayList<String>(from.line);
        line.add(fluid);
        List<String> missing = new ArrayList<String>(from.missing);
        List<String> needs = new ArrayList<String>(from.needs);
        List<String> uses = new ArrayList<String>(from.uses);
        List<String> unchecked = new ArrayList<String>(from.unchecked);
        MachineRecipe machine = recipe.getMachine();
        if (!hasMachine(machine)) missing.add(machine.getRecipeMap() + " (" + machine.getEuPerTick() + " EU/t)");
        for (MachineRecipe.Fluid other : machine.getFluidInputs()) {
            if (other == mainInput) continue;
            String how = coveredBy(other.getName());
            if (how == null) needs.add(other.getName());
            else if (UNCHECKED.equals(how)) unchecked.add(other.getName());
            else if (!uses.contains(how)) uses.add(how);
        }
        if (!recipe.getItems()
            .isEmpty()) uses.add("items " + recipe.getItems());
        double yield = from.yield * amount / mainInput.getAmount();
        return new Chain(from.root, steps, line, yield, missing, needs, uses, unchecked);
    }

    /**
     * How the base gets a fluid a step also drains ("hydrogen" or "hydrogen via gt.recipe.electrolyzer"), null when
     * it does not, or {@link #UNCHECKED} when the budget ran out first.
     */
    private String coveredBy(String fluid) {
        if (supplies.containsKey(fluid)) return fluid;
        if (covered.containsKey(fluid)) return covered.get(fluid);
        String how = null;
        for (PowerCatalog.FluidRecipe maker : catalog.makers(fluid)) {
            if (--budget < 0) return UNCHECKED;
            if (!hasMachine(maker.getMachine())) continue;
            boolean supplied = true;
            for (MachineRecipe.Fluid input : maker.getMachine()
                .getFluidInputs()) supplied &= supplies.containsKey(input.getName());
            if (supplied) {
                how = fluid + " via "
                    + maker.getMachine()
                        .getRecipeMap();
                break;
            }
        }
        covered.put(fluid, how);
        return how;
    }

    private boolean hasMachine(MachineRecipe recipe) {
        Long voltage = machines.get(recipe.getRecipeMap());
        return voltage != null && (voltage.longValue() <= 0L || voltage.longValue() >= recipe.getEuPerTick());
    }

    /**
     * By {@link Chain#readiness()}; then chains whose other fluids the base covers, since a fluid it lacks stops the
     * chain however good its yield; then by yield within a factor of two, then fewer gaps, then fewer steps: losing
     * half the fuel matters more than one machine to build.
     */
    static int compare(Chain a, Chain b) {
        if (a.readiness() != b.readiness()) return Integer.compare(a.readiness(), b.readiness());
        if (a.needs.isEmpty() != b.needs.isEmpty()) return a.needs.isEmpty() ? -1 : 1;
        int byYield = Integer.compare(bucket(b.yield), bucket(a.yield));
        if (byYield != 0) return byYield;
        if (a.gaps() != b.gaps()) return Integer.compare(a.gaps(), b.gaps());
        if (a.steps.size() != b.steps.size()) return Integer.compare(a.steps.size(), b.steps.size());
        return Double.compare(b.yield, a.yield);
    }

    /** floor(log2(value)), so values within a factor of two of each other mostly compare equal. */
    static int bucket(double value) {
        return value <= 0.0D ? Integer.MIN_VALUE : (int) Math.floor(Math.log(value) / Math.log(2.0D));
    }
}
