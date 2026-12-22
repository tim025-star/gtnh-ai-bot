package dev.nottambok.gtnhaibot.client.line;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.nottambok.gtnhaibot.client.crafting.Fluids;
import dev.nottambok.gtnhaibot.client.crafting.IngredientRequirement;
import dev.nottambok.gtnhaibot.client.crafting.MachineRecipe;
import dev.nottambok.gtnhaibot.client.crafting.RecipeCatalog;
import dev.nottambok.gtnhaibot.client.crafting.RecipeDefinition;
import dev.nottambok.gtnhaibot.client.crafting.RecipeStation;
import dev.nottambok.gtnhaibot.client.crafting.ResourceLedger;
import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.power.PowerPlanner;

class LinePlannerTest {

    private static final int LV = 1, MV = 2, HV = 3, EV = 4;
    private static final String BENDER = "gt.recipe.metalbender";
    private static final String BLAST = "gt.recipe.blastfurnace";
    private static final String MACERATOR = "gt.recipe.macerator";
    private static final StackKey PLATE = key("test:plate");
    private static final StackKey INGOT = key("test:ingot");
    private static final StackKey DUST = key("test:dust");
    private static final StackKey ORE = key("test:ore");
    private static final StackKey STONE = key("test:stone_dust");
    private static final StackKey OXYGEN = Fluids.bulk("oxygen");

    private static final MachineKind LV_BENDER = basic("Basic Bender", BENDER, LV);
    private static final MachineKind MV_BENDER = basic("Advanced Bender", BENDER, MV);
    private static final MachineKind HV_BENDER = basic("Bender HV", BENDER, HV);
    private static final MachineKind LV_MACERATOR = basic("Basic Macerator", MACERATOR, LV);
    /** As MachineCatalog lists a multiblock without a tier of its own: at LV with one amp, whatever its hatches. */
    private static final MachineKind BLAST_FURNACE = new MachineKind(
        "Electric Blast Furnace",
        key("test:ebf"),
        BLAST,
        LV,
        32L,
        1,
        true,
        0,
        0,
        0,
        0,
        Overclock.Rules.BLAST_FURNACE);
    private static final List<MachineKind> KINDS = Arrays.asList(LV_BENDER, MV_BENDER, LV_MACERATOR, BLAST_FURNACE);

    /** 3 ingots bend into 2 plates; an ingot is blasted from a dust and 500 L of oxygen; and the dust recipes. */
    private static RecipeCatalog steel(RecipeDefinition... dust) {
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(machine("bend", gt(BENDER, 16, 200, 0, PLATE, 2), PLATE, 2, ingredient(INGOT, 3)));
        catalog.add(
            machine(
                "blast",
                new MachineRecipe(
                    BLAST,
                    120,
                    600,
                    MachineRecipe.NO_CIRCUIT,
                    Collections.singletonList(new MachineRecipe.Fluid("oxygen", 500)),
                    Collections.<MachineRecipe.Fluid>emptyList(),
                    1000,
                    false,
                    outputs(INGOT, 1)),
                INGOT,
                1,
                ingredient(DUST, 1)));
        for (RecipeDefinition recipe : dust) catalog.add(recipe);
        return catalog;
    }

    private static List<PowerPlanner.Supply> oxygenPump() {
        return Arrays.asList(new PowerPlanner.Supply("oxygen", true, -1L, 0, "pump"));
    }

    @Test
    void scalesRatesThroughTheChainAndStopsAtStockAndContinuousSources() {
        LinePlanner.Machine idleBender = new LinePlanner.Machine(
            "Basic Bender",
            Arrays.asList(BENDER),
            LV,
            32L,
            -1,
            false,
            true,
            "1,2,3");
        RecipeDefinition crush = machine("crush", gt(MACERATOR, 2, 400, 0, DUST, 2), DUST, 2, ingredient(ORE, 1));
        LineDesign design = planner(steel(crush), stock(DUST, 100000), oxygenPump(), Arrays.asList(idleBender))
            .design(PLATE, 20, MV);

        assertNull(design.failure);
        assertEquals(2, design.steps.size());
        LineDesign.Step plate = design.steps.get(0);
        LineDesign.Step ingot = design.steps.get(1);
        assertEquals(PLATE, plate.key);
        assertEquals(10.0D, plate.craftsPerMinute, 1e-9);
        assertEquals(30.0D, plate.inputs.get(0).perMinute, 1e-9);
        assertEquals(2, plate.inputs.get(0).fromStep);
        assertEquals(INGOT, ingot.key);
        assertEquals(30.0D, ingot.craftsPerMinute, 1e-9);
        // The base's idle bender takes what one machine can do; new LV benders do the rest.
        Overclock.Run bend = Overclock.basicMachine(16, 200, 32L, 1);
        assertEquals(2, plate.groups.size());
        assertEquals("1,2,3", plate.groups.get(0).where);
        LineDesign.Group newBenders = plate.groups.get(1);
        assertEquals(LV_BENDER, newBenders.kind);
        assertEquals(LinePlanner.count(10.0D - 1200.0D / bend.durationTicks, bend), newBenders.count);
        assertEquals(
            newBenders.count,
            design.machines.get(0)
                .toMake());
        // The blast furnace is built on two LV hatches, the lowest that carry 120 EU/t.
        LineDesign.Group furnaces = ingot.groups.get(0);
        assertEquals(BLAST_FURNACE, furnaces.kind);
        assertEquals(LV, furnaces.tier);
        assertEquals(2, furnaces.hatches);
        assertTrue(
            ingot.flags.get(0)
                .startsWith("heat of at least 1000 K"),
            ingot.flags.toString());
        // The dust in stock is not expanded into its macerator step; oxygen comes from the pump.
        assertEquals(2, design.raws.size());
        assertEquals(LineDesign.Source.STOCK, raw(design, DUST).source);
        assertEquals(30.0D, raw(design, DUST).perMinute, 1e-9);
        assertEquals(LineDesign.Source.CONTINUOUS, raw(design, OXYGEN).source);
        assertEquals(15000.0D, raw(design, OXYGEN).perMinute, 1e-9);
        long peak = (1L + newBenders.count) * bend.euPerTick + (long) furnaces.count * furnaces.run.euPerTick;
        assertEquals(peak, design.peak());
    }

    @Test
    void makesAnInputWhoseStockRunsOutAndCollectsItsByproducts() {
        // One craft makes two dust, and stone dust half the time.
        Map<StackKey, Integer> made = outputs(DUST, 2);
        made.put(STONE, 1);
        MachineRecipe crush = new MachineRecipe(
            MACERATOR,
            2,
            400,
            MachineRecipe.NO_CIRCUIT,
            Collections.<MachineRecipe.Fluid>emptyList(),
            Collections.<MachineRecipe.Fluid>emptyList(),
            0,
            false,
            made);
        RecipeCatalog catalog = steel(
            machine("crush:0", crush, DUST, 2, ingredient(ORE, 1)),
            machine("crush:1", crush, STONE, 1, 5000, ingredient(ORE, 1)));
        Map<StackKey, Integer> stock = stock(DUST, 10);
        stock.put(ORE, 1000000);

        LineDesign design = planner(catalog, stock, oxygenPump(), Collections.<LinePlanner.Machine>emptyList())
            .design(PLATE, 10, MV);

        // Ten dust last minutes, not hours, so the dust is crushed from the stocked ore.
        assertEquals(3, design.steps.size());
        LineDesign.Step dust = design.steps.get(2);
        assertEquals(DUST, dust.key);
        assertEquals(7.5D, dust.craftsPerMinute, 1e-9);
        assertEquals(3.75D, dust.byproducts.get(STONE), 1e-9);
        assertEquals(3.75D, design.byproducts.get(STONE), 1e-9);
        assertEquals(LineDesign.Source.STOCK, raw(design, ORE).source);
    }

    @Test
    void choosesTheEnergyHatchesOfAMultiblockAndOffersFewerAtAHigherTier() {
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(machine("blast", gt(BLAST, 120, 600, 1000, INGOT, 1), INGOT, 1, ingredient(DUST, 1)));

        LineDesign design = planner(
            catalog,
            stock(DUST, 1000000),
            Collections.<PowerPlanner.Supply>emptyList(),
            Collections.<LinePlanner.Machine>emptyList()).design(INGOT, 10, EV);

        LineDesign.Step step = design.steps.get(0);
        LineDesign.Group lowest = step.groups.get(0);
        assertEquals(LV, lowest.tier);
        assertEquals(2, lowest.hatches);
        assertEquals(120L, lowest.run.euPerTick);
        // One EV hatch overclocks it twice, so two furnaces keep up instead of five.
        assertEquals(EV, step.fewer.tier);
        assertEquals(1, step.fewer.hatches);
        assertEquals(150, step.fewer.run.durationTicks);
        assertEquals(2, step.fewer.count);
        assertEquals(LV, design.dominantTier());
    }

    @Test
    void choosesRecipesByWhetherTheStockLasts() {
        // An ore-dictionary ingredient takes the variant with the most stock.
        StackKey oak = key("test:oak");
        StackKey spruce = key("test:spruce");
        RecipeCatalog planks = new RecipeCatalog();
        planks.add(
            machine(
                "plate",
                gt(BENDER, 16, 100, 0, PLATE, 1),
                PLATE,
                1,
                new IngredientRequirement(Arrays.asList(oak, spruce), 1, true)));
        Map<StackKey, Integer> wood = stock(oak, 5);
        wood.put(spruce, 100000);
        LineDesign fromSpruce = planner(
            planks,
            wood,
            Collections.<PowerPlanner.Supply>emptyList(),
            Collections.<LinePlanner.Machine>emptyList()).design(PLATE, 10, MV);
        assertEquals(spruce, fromSpruce.steps.get(0).inputs.get(0).key);

        // One ingot in stock and no way to make more loses to dust made from plenty of ore.
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(machine("r1", gt(BENDER, 16, 100, 0, PLATE, 1), PLATE, 1, ingredient(INGOT, 1)));
        catalog.add(machine("r2", gt(BENDER, 16, 100, 0, PLATE, 1), PLATE, 1, ingredient(DUST, 1)));
        catalog.add(machine("d", gt(BENDER, 16, 100, 0, DUST, 1), DUST, 1, ingredient(ORE, 1)));
        Map<StackKey, Integer> stock = stock(INGOT, 1);
        stock.put(ORE, 1000000);
        LineDesign fromOre = planner(
            catalog,
            stock,
            Collections.<PowerPlanner.Supply>emptyList(),
            Collections.<LinePlanner.Machine>emptyList()).design(PLATE, 10, MV);
        assertEquals(2, fromOre.steps.size());
        assertEquals(DUST, fromOre.steps.get(0).inputs.get(0).key);
        assertEquals(LineDesign.Source.STOCK, raw(fromOre, ORE).source);
    }

    @Test
    void remembersNoChoiceMadeWhileACallerWasStillBeingChosen() {
        // T = t1(A + B) or by hand from X. A = a1(B) or a2(C, stocked). B = b1(A) only. B, first reached through A's
        // a1, loops back to A there; reached from T it is made from A, so T is made in machines.
        StackKey t = key("test:t");
        StackKey a = key("test:a");
        StackKey b = key("test:b");
        StackKey c = key("test:c");
        StackKey x = key("test:x");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(machine("t1", gt(BENDER, 16, 100, 0, t, 1), t, 1, ingredient(a, 1), ingredient(b, 1)));
        catalog.add(
            new RecipeDefinition(
                "t2",
                "test",
                RecipeStation.CRAFTING_TABLE,
                "crafting",
                t,
                1,
                Arrays.asList(ingredient(x, 1)),
                1,
                1,
                false,
                true));
        catalog.add(machine("a1", gt(BENDER, 16, 50, 0, a, 1), a, 1, ingredient(b, 1)));
        catalog.add(machine("a2", gt(BENDER, 16, 100, 0, a, 1), a, 1, ingredient(c, 1)));
        catalog.add(machine("b1", gt(BENDER, 16, 100, 0, b, 1), b, 1, ingredient(a, 1)));
        Map<StackKey, Integer> stock = stock(c, 1000000);
        stock.put(x, 1000000);

        LineDesign design = planner(
            catalog,
            stock,
            Collections.<PowerPlanner.Supply>emptyList(),
            Collections.<LinePlanner.Machine>emptyList()).design(t, 10, MV);

        assertEquals(3, design.steps.size());
        assertEquals(BENDER, design.steps.get(0).station);
        assertEquals(1, design.raws.size());
        assertEquals(c, design.raws.get(0).key);
        assertEquals(20.0D, design.raws.get(0).perMinute, 1e-9);
    }

    @Test
    void sizesARecipeThatFeedsOnItsOwnOutputByWhatIsLeft() {
        StackKey a = key("test:a");
        StackKey e = key("test:e");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(machine("self", gt(BENDER, 16, 100, 0, a, 3), a, 3, ingredient(a, 2), ingredient(e, 1)));

        LineDesign design = planner(
            catalog,
            stock(e, 1000000),
            Collections.<PowerPlanner.Supply>emptyList(),
            Collections.<LinePlanner.Machine>emptyList()).design(a, 10, MV);

        LineDesign.Step step = design.steps.get(0);
        assertEquals(10.0D, step.craftsPerMinute, 1e-9);
        assertEquals(1, step.inputs.size());
        assertEquals(10.0D, step.inputs.get(0).perMinute, 1e-9);
        assertTrue(
            step.flags.contains("feeds back 2 of its own output per craft; start it with that"),
            step.flags.toString());
    }

    @Test
    void findsAFluidMadeInAmountsNoContainerHolds() {
        String extractor = "gt.recipe.fluidextractor";
        StackKey molten = Fluids.bulk("molten.tin");
        MachineRecipe melt = new MachineRecipe(
            extractor,
            30,
            80,
            MachineRecipe.NO_CIRCUIT,
            Collections.<MachineRecipe.Fluid>emptyList(),
            Collections.singletonList(new MachineRecipe.Fluid("molten.tin", 144)),
            0,
            false,
            new LinkedHashMap<StackKey, Integer>());
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.addFluidMaker(machine("melt", melt, molten, 144, ingredient(INGOT, 1)));

        LineDesign design = new LinePlanner(
            catalog,
            Arrays.asList(basic("Basic Fluid Extractor", extractor, LV)),
            new LinePlanner.Base(
                new ResourceLedger(new HashMap<StackKey, Integer>(), stock(INGOT, 100000)),
                Collections.<PowerPlanner.Supply>emptyList(),
                Collections.<LinePlanner.Machine>emptyList())).design(molten, 288, LV);

        assertNull(design.failure);
        assertEquals(2.0D, design.steps.get(0).craftsPerMinute, 1e-9);
        assertEquals(LineDesign.Source.STOCK, raw(design, INGOT).source);
    }

    @Test
    void runsAHigherTierIdleMachineAtItsOwnTier() {
        RecipeCatalog catalog = steel();
        LinePlanner.Machine idle = new LinePlanner.Machine(
            "Bender HV",
            Arrays.asList(BENDER),
            HV,
            512L,
            -1,
            false,
            true,
            "1,2,3");

        LineDesign design = new LinePlanner(
            catalog,
            Arrays.asList(LV_BENDER, HV_BENDER),
            new LinePlanner.Base(
                new ResourceLedger(new HashMap<StackKey, Integer>(), stock(INGOT, 100000)),
                Collections.<PowerPlanner.Supply>emptyList(),
                Arrays.asList(idle))).design(PLATE, 10, HV);

        // GT overclocks the 16 EU/t recipe twice in an HV machine, and that power is drawn at HV.
        LineDesign.Group group = design.steps.get(0).groups.get(0);
        assertEquals(1, design.steps.get(0).groups.size());
        assertEquals(HV, group.tier);
        assertEquals(256L, group.run.euPerTick);
        assertEquals(
            1,
            design.power()
                .size());
        assertEquals(HV, design.dominantTier());
        assertTrue(design.machines.isEmpty());
    }

    @Test
    void marksAnInputMissingAndNamesTheTierItNeeds() {
        StackKey rod = key("test:rod");
        StackKey alloy = key("test:alloy");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(machine("rod", gt(BENDER, 16, 100, 0, rod, 1), rod, 1, ingredient(INGOT, 1), ingredient(alloy, 1)));
        // Only an HV bender draws 500 EU/t.
        catalog.add(machine("ingot", gt(BENDER, 500, 100, 0, INGOT, 1), INGOT, 1, ingredient(DUST, 1)));
        List<MachineKind> kinds = Arrays.asList(LV_BENDER, MV_BENDER, HV_BENDER);

        LineDesign design = new LinePlanner(
            catalog,
            kinds,
            new LinePlanner.Base(
                new ResourceLedger(stock(DUST, 1000), new HashMap<StackKey, Integer>()),
                Collections.<PowerPlanner.Supply>emptyList(),
                Collections.<LinePlanner.Machine>emptyList())).design(rod, 1, MV);

        assertEquals(1, design.steps.size());
        assertEquals(LineDesign.Source.MISSING, raw(design, alloy).source);
        assertEquals("no recipe makes it", raw(design, alloy).note);
        assertEquals(LineDesign.Source.MISSING, raw(design, INGOT).source);
        assertTrue(raw(design, INGOT).note.startsWith("needs HV"), raw(design, INGOT).note);
    }

    @Test
    void avoidsRecipeLoops() {
        StackKey a = key("test:a");
        StackKey b = key("test:b");
        StackKey seed = key("test:seed");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(machine("a-from-b", gt(BENDER, 8, 20, 0, a, 1), a, 1, ingredient(b, 1)));
        catalog.add(machine("b-from-a", gt(BENDER, 8, 20, 0, b, 1), b, 1, ingredient(a, 1)));
        catalog.add(machine("b-from-seed", gt(BENDER, 8, 40, 0, b, 1), b, 1, ingredient(seed, 1)));

        LineDesign design = planner(
            catalog,
            stock(seed, 100000),
            Collections.<PowerPlanner.Supply>emptyList(),
            Collections.<LinePlanner.Machine>emptyList()).design(a, 10, LV);

        assertEquals(2, design.steps.size());
        assertEquals(seed, design.steps.get(1).inputs.get(0).key);

        // Without the seed, the line still enters the loop from it, and names the seed missing.
        LineDesign stuck = planner(
            catalog,
            new HashMap<StackKey, Integer>(),
            Collections.<PowerPlanner.Supply>emptyList(),
            Collections.<LinePlanner.Machine>emptyList()).design(a, 10, LV);
        assertEquals(2, stuck.steps.size());
        assertEquals(LineDesign.Source.MISSING, raw(stuck, seed).source);
    }

    @Test
    void capsTheDescription() {
        LineDesign design = planner(
            steel(),
            stock(DUST, 100000),
            oxygenPump(),
            Collections.<LinePlanner.Machine>emptyList()).design(PLATE, 10, MV);

        String full = design.describe(3800, null);
        assertTrue(full.contains("#2 test:ingot@0 15/min"), full);
        String capped = design.describe(200, null);
        assertTrue(capped.length() <= 200, capped);
        assertTrue(capped.endsWith("truncated"), capped);
    }

    @Test
    void countsMachinesByTheirParallelRunsAndNotForFloatingPointNoise() {
        assertEquals(1, LinePlanner.count(6.0D, new Overclock.Run(16L, 200, 0)));
        assertEquals(2, LinePlanner.count(6.01D, new Overclock.Run(16L, 200, 0)));
        assertEquals(1, LinePlanner.count(1200.0D / 7.0D, new Overclock.Run(16L, 7, 0)));
        // A multiblock doing 8 crafts per one-tick run keeps up with 9600 a minute.
        assertEquals(1, LinePlanner.count(9600.0D, new Overclock.Run(1920L, 1, 3, 8)));
    }

    private static LineDesign.Raw raw(LineDesign design, StackKey key) {
        for (LineDesign.Raw raw : design.raws) if (raw.key.equals(key)) return raw;
        return fail("no raw input " + key);
    }

    private static LinePlanner planner(RecipeCatalog catalog, Map<StackKey, Integer> chests,
        List<PowerPlanner.Supply> fluids, List<LinePlanner.Machine> machines) {
        return new LinePlanner(
            catalog,
            KINDS,
            new LinePlanner.Base(new ResourceLedger(new HashMap<StackKey, Integer>(), chests), fluids, machines));
    }

    private static MachineKind basic(String name, String map, int tier) {
        return new MachineKind(name, key("test:" + name), map, tier, 8L << (2 * tier), 1, false, 2, 2, 1, 1);
    }

    private static MachineRecipe gt(String map, int eu, int ticks, int heat, StackKey output, int count) {
        return new MachineRecipe(
            map,
            eu,
            ticks,
            MachineRecipe.NO_CIRCUIT,
            Collections.<MachineRecipe.Fluid>emptyList(),
            Collections.<MachineRecipe.Fluid>emptyList(),
            heat,
            false,
            outputs(output, count));
    }

    private static Map<StackKey, Integer> outputs(StackKey output, int count) {
        Map<StackKey, Integer> outputs = new LinkedHashMap<StackKey, Integer>();
        outputs.put(output, count);
        return outputs;
    }

    private static RecipeDefinition machine(String id, MachineRecipe machine, StackKey output, int count,
        IngredientRequirement... inputs) {
        return machine(id, machine, output, count, RecipeDefinition.CERTAIN, inputs);
    }

    private static RecipeDefinition machine(String id, MachineRecipe machine, StackKey output, int count, int chance,
        IngredientRequirement... inputs) {
        return new RecipeDefinition(
            id,
            "test",
            RecipeStation.GREGTECH,
            machine.getRecipeMap(),
            output,
            count,
            Arrays.asList(inputs),
            inputs.length,
            1,
            false,
            true,
            machine,
            null,
            false,
            chance);
    }

    private static IngredientRequirement ingredient(StackKey key, int count) {
        return new IngredientRequirement(Collections.singletonList(key), count, true);
    }

    private static StackKey key(String itemId) {
        return new StackKey(itemId, 0, "");
    }

    private static Map<StackKey, Integer> stock(StackKey key, int count) {
        Map<StackKey, Integer> stock = new HashMap<StackKey, Integer>();
        stock.put(key, count);
        return stock;
    }
}
