package dev.nottambok.gtnhaibot.client.power;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.nottambok.gtnhaibot.client.crafting.MachineRecipe;

class PowerPlannerTest {

    private static final String OIL = "oil";
    private static final String SULFURIC = "liquid_sufluriclight_fuel";
    private static final String LIGHT_FUEL = "liquid_light_fuel";
    private static final String HYDROGEN = "hydrogen";
    private static final String WATER = "water";
    private static final int LV = 1;

    @Test
    void sizesBasicGeneratorsByTierOutputAndBurnsFuelAtTheirEfficiency() {
        PowerCatalog catalog = refinery();
        List<PowerPlanner.Option> options = PowerPlanner.plan(
            120L,
            LV,
            Arrays.asList(new PowerPlanner.Supply(LIGHT_FUEL, true, 91389L, 0, "tank")),
            machines(),
            Arrays.asList(
                new PowerPlanner.Generator(GeneratorType.COMBUSTION, LV),
                new PowerPlanner.Generator(GeneratorType.COMBUSTION, 2)),
            catalog);

        // Diesel is worth more per litre of light fuel, but its other ingredient, heavy fuel, is nowhere to be had.
        PowerPlanner.Option best = options.get(0);
        assertEquals(GeneratorType.COMBUSTION, best.type);
        assertEquals(LIGHT_FUEL, best.fuel);
        assertEquals(4, best.count);
        assertEquals(1, best.present);
        // 305 EU/L at 95 %, rounded down as GregTech does.
        assertEquals(289.0D, best.euPerLitre, 1e-9);
        assertEquals(120.0D / 289.0D, best.litresPerTick, 1e-9);
        assertEquals(0, best.processingSteps());
    }

    @Test
    void ranksAContinuousSourceProcessedIntoFuelAboveStockAndAboveBurningItRaw() {
        List<PowerPlanner.Option> options = PowerPlanner.plan(
            120L,
            LV,
            Arrays.asList(
                new PowerPlanner.Supply(OIL, true, -1L, 0, "pump"),
                new PowerPlanner.Supply(LIGHT_FUEL, false, 4000L, 0, "tank"),
                new PowerPlanner.Supply(WATER, false, 16000L, 0, "tank")),
            machines(),
            Collections.<PowerPlanner.Generator>emptyList(),
            refinery());

        PowerPlanner.Option best = options.get(0);
        assertEquals(GeneratorType.COMBUSTION, best.type);
        assertEquals(LIGHT_FUEL, best.fuel);
        assertTrue(best.continuous());
        assertEquals(OIL, best.rootFluid());
        assertEquals(2, best.processingSteps());
        assertTrue(
            best.missingMachines()
                .isEmpty());
        String text = PowerPlanner.describe(best);
        assertTrue(text.contains("hydrogen via gt.recipe.electrolyzer"), text);
        assertTrue(text.contains("oil -> gt.recipe.distillery -> " + SULFURIC), text);
        // Burning the oil itself yields a fifteenth of the EU per litre of oil.
        PowerPlanner.Option raw = find(options, GeneratorType.SEMIFLUID, OIL);
        assertTrue(options.indexOf(raw) > 0);
        assertEquals(0, raw.processingSteps());
    }

    @Test
    void ranksWhatTheBaseCanBurnNowAboveAContinuousChainThatLacksMachines() {
        Map<String, Long> machines = machines();
        machines.remove("gt.recipe.chemicalreactor");

        List<PowerPlanner.Option> options = PowerPlanner.plan(
            120L,
            LV,
            Arrays.asList(
                new PowerPlanner.Supply(OIL, true, -1L, 0, "pump"),
                new PowerPlanner.Supply(WATER, false, 16000L, 0, "tank"),
                new PowerPlanner.Supply("fuel", false, 64000L, 0, "tank")),
            machines,
            Collections.<PowerPlanner.Generator>emptyList(),
            refinery());

        // Oil burnt raw needs nothing, so it comes first; the stock comes before the chain that lacks a reactor.
        assertEquals(
            OIL,
            options.get(0)
                .rootFluid());
        PowerPlanner.Option stock = find(options, GeneratorType.COMBUSTION, "fuel");
        assertFalse(stock.continuous());
        // 64000 L at 120 EU/t / 456 EU/L lasts 243200 ticks.
        assertTrue(
            PowerPlanner.describe(stock)
                .contains("lasts ~3.38 h at this draw"));
        PowerPlanner.Option chained = find(options, GeneratorType.COMBUSTION, LIGHT_FUEL);
        assertTrue(chained.continuous());
        assertEquals(Arrays.asList("gt.recipe.chemicalreactor (30 EU/t)"), chained.missingMachines());
        assertTrue(options.indexOf(stock) < options.indexOf(chained));
    }

    @Test
    void findsAOneStepChainBeforeADeepSubtreeSpendsTheSearchLimit() {
        PowerCatalog catalog = new PowerCatalog();
        catalog.addFuel("gt.recipe.dieselgeneratorfuel", LIGHT_FUEL, 305);
        // Listed first: a maker whose input has more makers than the search may look at.
        catalog.addFluidRecipe(recipe("gt.recipe.mixer", 16, fluids("decoy", 1000), fluids(LIGHT_FUEL, 1000)));
        for (int i = 0; i < 3000; i++)
            catalog.addFluidRecipe(recipe("gt.recipe.mixer", 16, fluids("decoy" + i, 1000), fluids("decoy", 1000)));
        catalog.addFluidRecipe(recipe("gt.recipe.distillery", 24, fluids(SULFURIC, 1000), fluids(LIGHT_FUEL, 500)));

        List<PowerPlanner.Option> options = PowerPlanner.plan(
            120L,
            LV,
            Arrays.asList(new PowerPlanner.Supply(SULFURIC, true, -1L, 0, "pump")),
            machines(),
            Collections.<PowerPlanner.Generator>emptyList(),
            catalog);

        PowerPlanner.Option best = options.get(0);
        assertEquals(SULFURIC, best.rootFluid());
        assertEquals(1, best.processingSteps());
        assertTrue(
            PowerPlanner.describe(best)
                .contains("search stopped at its limit"));
    }

    @Test
    void listsUnsourcedFuelsAndRefusesTiersWithoutGenerators() {
        List<PowerPlanner.Option> unsourced = PowerPlanner.plan(
            120L,
            LV,
            Collections.<PowerPlanner.Supply>emptyList(),
            machines(),
            Collections.<PowerPlanner.Generator>emptyList(),
            refinery());
        assertFalse(unsourced.isEmpty());
        assertFalse(
            unsourced.get(0)
                .hasSource());

        assertTrue(
            PowerPlanner
                .plan(
                    120L,
                    PowerTiers.parse("LuV"),
                    Collections.<PowerPlanner.Supply>emptyList(),
                    machines(),
                    Collections.<PowerPlanner.Generator>emptyList(),
                    refinery())
                .isEmpty());
        assertEquals(LV, PowerTiers.parse("32"));
        assertEquals(128L, PowerTiers.voltage(PowerTiers.parse("mv")));
    }

    private static PowerPlanner.Option find(List<PowerPlanner.Option> options, GeneratorType type, String fuel) {
        for (PowerPlanner.Option option : options) if (option.type == type && option.fuel.equals(fuel)) return option;
        throw new AssertionError("no option for " + type + " burning " + fuel + " in " + options.size());
    }

    /**
     * GTNH's oil route: distil oil, desulfurize with hydrogen from electrolysed water, burn light fuel, or mix it with
     * heavy fuel into diesel.
     */
    private static PowerCatalog refinery() {
        PowerCatalog catalog = new PowerCatalog();
        catalog.addFuel("gt.recipe.dieselgeneratorfuel", LIGHT_FUEL, 305);
        catalog.addFuel("gt.recipe.dieselgeneratorfuel", "fuel", 480);
        catalog.addFuel("gtpp.recipe.semifluidgeneratorfuels", OIL, 20);
        catalog.addFluidRecipe(recipe("gt.recipe.distillery", 24, fluids(OIL, 50), fluids(SULFURIC, 50)));
        catalog.addFluidRecipe(
            recipe(
                "gt.recipe.chemicalreactor",
                30,
                fluids(SULFURIC, 12000, HYDROGEN, 2000),
                fluids(LIGHT_FUEL, 12000, "liquid_hydricsulfur", 1000)));
        catalog.addFluidRecipe(
            recipe("gt.recipe.mixer", 16, fluids(LIGHT_FUEL, 5000, "liquid_heavy_fuel", 1000), fluids("fuel", 6000)));
        catalog.addFluidRecipe(recipe("gt.recipe.electrolyzer", 30, fluids(WATER, 3000), fluids(HYDROGEN, 2000)));
        return catalog;
    }

    private static Map<String, Long> machines() {
        Map<String, Long> machines = new HashMap<String, Long>();
        machines.put("gt.recipe.distillery", 32L);
        machines.put("gt.recipe.chemicalreactor", 32L);
        machines.put("gt.recipe.electrolyzer", 32L);
        return machines;
    }

    private static PowerCatalog.FluidRecipe recipe(String map, int euPerTick, List<MachineRecipe.Fluid> inputs,
        List<MachineRecipe.Fluid> outputs) {
        return new PowerCatalog.FluidRecipe(
            new MachineRecipe(map, euPerTick, 100, MachineRecipe.NO_CIRCUIT, inputs, outputs, 0, false),
            Collections.<String>emptyList());
    }

    private static List<MachineRecipe.Fluid> fluids(Object... namesAndAmounts) {
        MachineRecipe.Fluid[] fluids = new MachineRecipe.Fluid[namesAndAmounts.length / 2];
        for (int i = 0; i < fluids.length; i++) fluids[i] = new MachineRecipe.Fluid(
            (String) namesAndAmounts[2 * i],
            ((Integer) namesAndAmounts[2 * i + 1]).intValue());
        return Arrays.asList(fluids);
    }
}
