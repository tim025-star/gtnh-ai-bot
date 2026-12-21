package dev.nottambok.gtnhaibot.client.crafting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class CraftPlannerTest {

    private static final StackKey LOG = key("minecraft:log");
    private static final StackKey PLANK = key("minecraft:planks");
    private static final StackKey STICK = key("minecraft:stick");

    @Test
    void resolvesInventoryThenChestThenRecursiveRecipes() {
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(recipe("planks", PLANK, 4, ingredient(LOG, 1)));
        catalog.add(recipe("sticks", STICK, 4, ingredient(PLANK, 2)));
        Map<StackKey, Integer> inventory = stock(PLANK, 1);
        Map<StackKey, Integer> chests = stock(LOG, 1);

        CraftPlan plan = planner(catalog).plan(STICK, 4, new ResourceLedger(inventory, chests));

        assertTrue(plan.isFeasible());
        assertEquals(
            2,
            plan.getSteps()
                .size());
        assertEquals(
            "planks",
            plan.getSteps()
                .get(0)
                .getRecipe()
                .getId());
        assertEquals(
            "sticks",
            plan.getSteps()
                .get(1)
                .getRecipe()
                .getId());
        assertTrue(hasChestWithdrawal(plan, LOG, 1));
    }

    @Test
    void usesRecipeOutputCountsForMultipleCrafts() {
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(recipe("sticks", STICK, 4, ingredient(PLANK, 2)));

        CraftPlan plan = planner(catalog).plan(STICK, 8, new ResourceLedger(stock(PLANK, 4), emptyStock()));

        assertTrue(plan.isFeasible());
        assertEquals(
            2,
            plan.getSteps()
                .get(0)
                .getCrafts());
    }

    @Test
    void failedCandidateDoesNotConsumeResourcesUsedByNextCandidate() {
        StackKey missing = key("test:missing");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(recipe("bad", STICK, 1, ingredient(PLANK, 1), ingredient(missing, 1)));
        catalog.add(recipe("good", STICK, 1, ingredient(PLANK, 1)));

        CraftPlan plan = planner(catalog).plan(STICK, 1, new ResourceLedger(stock(PLANK, 1), emptyStock()));

        assertTrue(plan.isFeasible());
        assertEquals(
            "good",
            plan.getSteps()
                .get(0)
                .getRecipe()
                .getId());
    }

    @Test
    void disabledServerRejectedRecipeIsSkippedOnReplan() {
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(recipe("rejected", STICK, 1, ingredient(PLANK, 1)));
        catalog.add(recipe("accepted", STICK, 1, ingredient(PLANK, 1)));
        catalog.disable("rejected");

        CraftPlan plan = planner(catalog).plan(STICK, 1, new ResourceLedger(stock(PLANK, 1), emptyStock()));

        assertTrue(plan.isFeasible());
        assertEquals(
            "accepted",
            plan.getSteps()
                .get(0)
                .getRecipe()
                .getId());
    }

    @Test
    void detectsRecipeCyclesWithoutMutatingAnything() {
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(recipe("plank-from-stick", PLANK, 1, ingredient(STICK, 1)));
        catalog.add(recipe("stick-from-plank", STICK, 1, ingredient(PLANK, 1)));

        CraftPlan plan = planner(catalog).plan(STICK, 1, new ResourceLedger(emptyStock(), emptyStock()));

        assertFalse(plan.isFeasible());
        assertTrue(
            plan.getFailure()
                .contains("cycle"));
        assertTrue(
            plan.getSteps()
                .isEmpty());
    }

    @Test
    void retrievesFinishedTargetFromChestInsteadOfCraftingAnother() {
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(recipe("sticks", STICK, 4, ingredient(PLANK, 2)));

        CraftPlan plan = planner(catalog).plan(STICK, 1, new ResourceLedger(emptyStock(), stock(STICK, 1)));

        assertTrue(plan.isFeasible());
        assertTrue(
            plan.getSteps()
                .isEmpty());
        assertTrue(hasChestWithdrawal(plan, STICK, 1));
    }

    @Test
    void reportsMissingIngredientInsteadOfLaterUnsupportedAlternative() {
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(recipe("manual", STICK, 1, ingredient(PLANK, 1)));
        catalog.add(
            new RecipeDefinition(
                "machine",
                "test",
                RecipeStation.GREGTECH,
                "gt.recipe.assembler",
                STICK,
                1,
                Arrays.asList(ingredient(LOG, 1)),
                1,
                1,
                false,
                false));

        CraftPlan plan = planner(catalog).plan(STICK, 1, new ResourceLedger(emptyStock(), emptyStock()));

        assertFalse(plan.isFeasible());
        assertEquals(PLANK, plan.getMissing());
        assertFalse(
            plan.getFailure()
                .contains("unsupported executor"));
    }

    @Test
    void retrievesOneReusableToolForMultipleCrafts() {
        StackKey tool = key("test:tool");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(
            recipe("sticks", STICK, 1, ingredient(PLANK, 1), new IngredientRequirement(Arrays.asList(tool), 1, false)));

        CraftPlan plan = planner(catalog).plan(STICK, 3, new ResourceLedger(stock(PLANK, 3), stock(tool, 1)));

        assertTrue(plan.isFeasible());
        assertTrue(hasChestWithdrawal(plan, tool, 1));
        assertEquals(
            3,
            plan.getSteps()
                .get(0)
                .getCrafts());
    }

    @Test
    void countsSearchBudgetAcrossRejectedBranches() {
        StackKey a = key("test:a");
        StackKey b = key("test:b");
        RecipeCatalog catalog = new RecipeCatalog();
        // Each bad recipe needs two parts made from the one plank; the estimate cannot see they compete for it.
        catalog.add(recipe("a", a, 1, ingredient(PLANK, 1)));
        catalog.add(recipe("b", b, 1, ingredient(PLANK, 1)));
        catalog.add(recipe("bad-one", STICK, 1, ingredient(a, 1), ingredient(b, 1)));
        catalog.add(recipe("bad-two", STICK, 1, ingredient(b, 1), ingredient(a, 1)));
        catalog.add(recipe("good", STICK, 1, ingredient(key("test:c"), 1)));
        catalog.add(recipe("c", key("test:c"), 1, ingredient(key("test:d"), 1)));
        catalog.add(recipe("d", key("test:d"), 1, ingredient(key("test:e"), 1)));
        catalog.add(recipe("e", key("test:e"), 1, ingredient(PLANK, 1)));

        CraftPlan plan = new CraftPlanner(catalog, 12, 10, TimeUnit.SECONDS.toNanos(1))
            .plan(STICK, 1, new ResourceLedger(stock(PLANK, 1), emptyStock()));

        assertFalse(plan.isFeasible());
        assertTrue(
            plan.getFailure()
                .contains("budget"));
    }

    @Test
    void findsTheRecipeStockAlreadySatisfiesBeforeSearchingDeepTrees() {
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(recipe("deep", STICK, 1, ingredient(key("test:a"), 1)));
        catalog.add(recipe("a", key("test:a"), 1, ingredient(key("test:b"), 1)));
        catalog.add(recipe("b", key("test:b"), 1, ingredient(key("test:c"), 1)));
        catalog.add(recipe("c", key("test:c"), 1, ingredient(key("test:d"), 1)));
        catalog.add(recipe("direct", STICK, 1, ingredient(PLANK, 1)));

        CraftPlan plan = new CraftPlanner(catalog, 6, 10, TimeUnit.SECONDS.toNanos(1))
            .plan(STICK, 1, new ResourceLedger(stock(PLANK, 1), emptyStock()));

        assertTrue(plan.isFeasible());
        assertEquals(
            "direct",
            plan.getSteps()
                .get(0)
                .getRecipe()
                .getId());
    }

    @Test
    void topsUpTheIngredientVariantAlreadyInStock() {
        StackKey birch = key("test:birch_planks");
        RecipeCatalog catalog = new RecipeCatalog();
        for (int i = 0; i < 20; i++) {
            StackKey variant = key("test:planks_" + i);
            catalog.add(recipe("planks-" + i, variant, 1, ingredient(key("test:log_" + i), 1)));
        }
        catalog.add(recipe("birch", birch, 2, ingredient(LOG, 1)));
        List<StackKey> anyPlank = new ArrayList<StackKey>();
        for (int i = 0; i < 20; i++) anyPlank.add(key("test:planks_" + i));
        anyPlank.add(birch);
        catalog.add(recipe("sticks", STICK, 4, new IngredientRequirement(anyPlank, 2, true)));
        Map<StackKey, Integer> inventory = stock(birch, 1);
        inventory.put(LOG, Integer.valueOf(1));

        CraftPlan plan = new CraftPlanner(catalog, 12, 10, TimeUnit.SECONDS.toNanos(1))
            .plan(STICK, 4, new ResourceLedger(inventory, emptyStock()));

        assertTrue(plan.isFeasible());
        assertEquals(
            "birch",
            plan.getSteps()
                .get(0)
                .getRecipe()
                .getId());
    }

    @Test
    void doesNotUseAnOutputWithTheWrongNbt() {
        StackKey taggedStick = new StackKey("minecraft:stick", 0, "{variant:1}");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(recipe("plain", STICK, 1, ingredient(PLANK, 1)));

        CraftPlan plan = planner(catalog).plan(taggedStick, 1, new ResourceLedger(stock(PLANK, 1), emptyStock()));

        assertFalse(plan.isFeasible());
    }

    @Test
    void reservesFurnaceFuelInPreferenceOrder() {
        StackKey coal = key("minecraft:coal");
        StackKey charcoal = new StackKey("minecraft:coal", 1, "");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(
            new RecipeDefinition(
                "charcoal",
                "test",
                RecipeStation.FURNACE,
                "minecraft:furnace",
                charcoal,
                1,
                Arrays.asList(ingredient(LOG, 1)),
                1,
                1,
                false,
                true));
        Map<StackKey, Integer> inventory = stock(LOG, 10);
        inventory.put(coal, Integer.valueOf(1));
        inventory.put(PLANK, Integer.valueOf(10));
        List<CraftPlanner.Fuel> fuels = Arrays
            .asList(new CraftPlanner.Fuel(coal, 1600), new CraftPlanner.Fuel(PLANK, 300));

        CraftPlan plan = planner(catalog).plan(charcoal, 10, new ResourceLedger(inventory, emptyStock()), fuels);
        CraftPlan unfueled = planner(catalog).plan(charcoal, 10, new ResourceLedger(inventory, emptyStock()));

        assertTrue(plan.isFeasible());
        Map<StackKey, Integer> expected = new LinkedHashMap<StackKey, Integer>();
        expected.put(coal, Integer.valueOf(1));
        // The coal covers 8 of the 10 smelts; two planks cover the rest.
        expected.put(PLANK, Integer.valueOf(2));
        assertEquals(
            new ArrayList<Map.Entry<StackKey, Integer>>(expected.entrySet()),
            new ArrayList<Map.Entry<StackKey, Integer>>(
                plan.getSteps()
                    .get(0)
                    .getFuel()
                    .entrySet()));
        assertFalse(unfueled.isFeasible());
    }

    @Test
    void smeltsAnIngredientRepeatedAcrossSlotsInOneFuelledStep() {
        StackKey clay = key("minecraft:clay_ball");
        StackKey brick = key("minecraft:brick");
        StackKey coal = key("minecraft:coal");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(
            new RecipeDefinition(
                "brick",
                "test",
                RecipeStation.FURNACE,
                "minecraft:furnace",
                brick,
                1,
                Arrays.asList(ingredient(clay, 1)),
                1,
                1,
                false,
                true));
        catalog.add(
            recipe(
                "bricks",
                key("minecraft:brick_block"),
                1,
                ingredient(brick, 1),
                ingredient(brick, 1),
                ingredient(brick, 1),
                ingredient(brick, 1)));
        Map<StackKey, Integer> inventory = stock(clay, 4);
        inventory.put(coal, Integer.valueOf(1));

        CraftPlan plan = planner(catalog).plan(
            key("minecraft:brick_block"),
            1,
            new ResourceLedger(inventory, emptyStock()),
            Arrays.asList(new CraftPlanner.Fuel(coal, 1600)));

        // Four one-brick smelts would each need their own coal; one smelt of four needs one.
        assertTrue(plan.isFeasible());
        assertEquals(
            4,
            plan.getSteps()
                .get(0)
                .getCrafts());
    }

    @Test
    void machineRecipesNeedAReachableMachineOfTheirMapAndVoltageAndKeepMolds() {
        StackKey ingot = key("gregtech:gt.metaitem.01");
        StackKey mold = new StackKey("gregtech:gt.metaitem.01", 32301, "");
        StackKey plate = key("gregtech:gt.metaitem.02");
        List<IngredientRequirement> slots = Arrays
            .asList(ingredient(ingot, 1), new IngredientRequirement(Arrays.asList(mold), 1, false));
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(
            new RecipeDefinition(
                "plate",
                "test",
                RecipeStation.GREGTECH,
                "gt.recipe.extruder",
                plate,
                1,
                slots,
                2,
                1,
                false,
                true,
                new MachineRecipe("gt.recipe.extruder", 24, 100, MachineRecipe.NO_CIRCUIT)));
        Map<StackKey, Integer> inventory = stock(ingot, 3);
        inventory.put(mold, Integer.valueOf(1));
        ResourceLedger resources = new ResourceLedger(inventory, emptyStock());
        List<CraftPlanner.Fuel> noFuel = new ArrayList<CraftPlanner.Fuel>();

        CraftPlan noMachine = planner(catalog).plan(plate, 3, resources, noFuel);
        Map<String, Long> ulv = new HashMap<String, Long>();
        ulv.put("gt.recipe.extruder", Long.valueOf(8L));
        CraftPlan tooWeak = planner(catalog).plan(plate, 3, resources, new CraftPlanner.Context(noFuel, ulv));
        Map<String, Long> lv = new HashMap<String, Long>();
        lv.put("gt.recipe.extruder", Long.valueOf(32L));
        CraftPlan plan = planner(catalog).plan(plate, 3, resources, new CraftPlanner.Context(noFuel, lv));

        assertFalse(noMachine.isFeasible());
        assertFalse(tooWeak.isFeasible());
        assertTrue(
            tooWeak.getFailure()
                .contains("no reachable gt.recipe.extruder machine accepting 24 EU/t"));
        assertTrue(plan.isFeasible());
        assertEquals(
            3,
            plan.getSteps()
                .get(0)
                .getCrafts());
    }

    @Test
    void plansAChancedOutputByItsAverageYieldButPrefersASureRecipe() {
        StackKey dust = key("test:dust");
        StackKey nugget = key("test:nugget");
        StackKey tiny = key("test:tiny_dust");
        RecipeDefinition centrifuge = new RecipeDefinition(
            "centrifuge",
            "test",
            RecipeStation.GREGTECH,
            "gt.recipe.centrifuge",
            tiny,
            1,
            Arrays.asList(ingredient(dust, 1)),
            1,
            1,
            false,
            true,
            new MachineRecipe("gt.recipe.centrifuge", 5, 100, MachineRecipe.NO_CIRCUIT),
            null,
            false,
            2500);
        RecipeCatalog chancedOnly = new RecipeCatalog();
        chancedOnly.add(centrifuge);
        RecipeCatalog both = new RecipeCatalog();
        both.add(centrifuge);
        // Draining the whole nugget stock costs more than eight runs of plentiful dust, yet the sure recipe wins.
        both.add(recipe("sure", tiny, 1, ingredient(nugget, 32)));
        Map<StackKey, Integer> chests = stock(dust, 64);
        chests.put(nugget, Integer.valueOf(64));
        Map<String, Long> lv = new HashMap<String, Long>();
        lv.put("gt.recipe.centrifuge", Long.valueOf(32L));
        CraftPlanner.Context context = new CraftPlanner.Context(new ArrayList<CraftPlanner.Fuel>(), lv);

        CraftPlan chanced = planner(chancedOnly).plan(tiny, 2, new ResourceLedger(emptyStock(), chests), context);
        CraftPlan sure = planner(both).plan(tiny, 2, new ResourceLedger(emptyStock(), chests), context);

        // A quarter chance makes two on average in eight runs.
        assertTrue(chanced.isFeasible());
        assertEquals(
            8,
            chanced.getSteps()
                .get(0)
                .getCrafts());
        assertTrue(sure.isFeasible());
        assertEquals(
            "sure",
            sure.getSteps()
                .get(0)
                .getRecipe()
                .getId());
    }

    @Test
    void cleanroomRecipesNeedAMachineInsideARunningCleanroom() {
        StackKey wafer = key("test:wafer");
        StackKey chip = key("test:chip");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(
            new RecipeDefinition(
                "chip",
                "test",
                RecipeStation.GREGTECH,
                "gt.recipe.laserengraver",
                chip,
                1,
                Arrays.asList(ingredient(wafer, 1)),
                1,
                1,
                false,
                true,
                new MachineRecipe(
                    "gt.recipe.laserengraver",
                    120,
                    100,
                    MachineRecipe.NO_CIRCUIT,
                    Collections.<MachineRecipe.Fluid>emptyList(),
                    Collections.<MachineRecipe.Fluid>emptyList(),
                    0,
                    true)));
        ResourceLedger resources = new ResourceLedger(stock(wafer, 1), emptyStock());
        Map<String, Long> mv = new HashMap<String, Long>();
        mv.put("gt.recipe.laserengraver", Long.valueOf(128L));
        List<CraftPlanner.Fuel> noFuel = new ArrayList<CraftPlanner.Fuel>();
        java.util.Set<String> noSources = Collections.<String>emptySet();
        Map<String, Long> noCleanroom = new HashMap<String, Long>();
        List<MultiblockCapability> noMultiblocks = Collections.emptyList();

        CraftPlan outside = planner(catalog).plan(
            chip,
            1,
            resources,
            new CraftPlanner.Context(noFuel, mv, noSources, false, noCleanroom, noMultiblocks));
        CraftPlan inside = planner(catalog).plan(
            chip,
            1,
            resources,
            new CraftPlanner.Context(noFuel, noCleanroom, noSources, false, mv, noMultiblocks));

        assertFalse(outside.isFeasible());
        assertTrue(
            outside.getFailure()
                .contains("inside a running cleanroom"));
        assertTrue(inside.isFeasible());
    }

    @Test
    void choosesTheRecipeWhoseIngredientIsStockedInQuantity() {
        StackKey scarce = key("test:scarce");
        StackKey plentiful = key("test:plentiful");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(recipe("scarce", STICK, 1, ingredient(scarce, 4)));
        catalog.add(recipe("plentiful", STICK, 1, ingredient(plentiful, 4)));
        Map<StackKey, Integer> chests = stock(scarce, 1);
        chests.put(plentiful, Integer.valueOf(64));

        CraftPlan plan = new CraftPlanner(catalog, 2, 10, TimeUnit.SECONDS.toNanos(1))
            .plan(STICK, 1, new ResourceLedger(emptyStock(), chests));

        assertTrue(plan.isFeasible());
        assertEquals(
            "plentiful",
            plan.getSteps()
                .get(0)
                .getRecipe()
                .getId());
        assertFalse(hasWithdrawal(plan, scarce));
    }

    @Test
    void consumesThePlentifulOreDictVariant() {
        StackKey rare = key("test:rare_planks");
        StackKey common = key("test:common_planks");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(recipe("sticks", STICK, 4, new IngredientRequirement(Arrays.asList(rare, common), 2, true)));
        Map<StackKey, Integer> chests = stock(rare, 2);
        chests.put(common, Integer.valueOf(500));

        CraftPlan plan = planner(catalog).plan(STICK, 4, new ResourceLedger(emptyStock(), chests));

        assertTrue(plan.isFeasible());
        assertTrue(hasChestWithdrawal(plan, common, 2));
        assertFalse(hasWithdrawal(plan, rare));
    }

    @Test
    void namesTheRawShortfallWithAmountsUnderASmallBudget() {
        StackKey leaf = key("test:leaf");
        StackKey shared = key("test:shared");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(recipe("shared", shared, 1, ingredient(leaf, 1)));
        for (int i = 0; i < 10; i++) {
            StackKey parent = key("test:parent_" + i);
            catalog.add(recipe("parent-" + i, parent, 1, ingredient(shared, 1)));
            catalog.add(recipe("stick-" + i, STICK, 1, ingredient(parent, 8)));
        }

        CraftPlan plan = new CraftPlanner(catalog, 20, 10, TimeUnit.SECONDS.toNanos(1))
            .plan(STICK, 1, new ResourceLedger(stock(leaf, 3), emptyStock()));

        assertFalse(plan.isFeasible());
        assertEquals(leaf, plan.getMissing());
        assertTrue(
            plan.getFailure()
                .contains("missing 5 x " + leaf.canonical() + " (have 3)"));
    }

    @Test
    void takesAMachineRecipesFluidFromThatMachinesTank() {
        StackKey circuit = key("test:circuit");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(solderedRecipe(circuit));
        Map<StackKey, Integer> inventory = stock(PLANK, 2);
        inventory.put(Fluids.inTank(ASSEMBLER, SOLDER), Integer.valueOf(3312));

        CraftPlan plan = planner(catalog)
            .plan(circuit, 2, new ResourceLedger(inventory, emptyStock()), assemblerContext());

        assertTrue(plan.isFeasible());
        assertEquals(
            1,
            plan.getSteps()
                .size());
    }

    @Test
    void poursCellsFromStorageWhenNoTankHoldsTheFluid() {
        StackKey circuit = key("test:circuit");
        StackKey cell = key("test:solder_cell");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(solderedRecipe(circuit));
        catalog.add(
            new RecipeDefinition(
                "pour",
                "test",
                RecipeStation.FLUID_CONTAINER,
                "fluid container",
                Fluids.bulk(SOLDER),
                144,
                Arrays.asList(ingredient(cell, 1)),
                1,
                1,
                false,
                true));

        CraftPlan plan = planner(catalog)
            .plan(circuit, 2, new ResourceLedger(stock(PLANK, 2), stock(cell, 5)), assemblerContext());

        assertTrue(plan.isFeasible());
        assertTrue(hasChestWithdrawal(plan, cell, 2));
        assertEquals(
            RecipeStation.FLUID_CONTAINER,
            plan.getSteps()
                .get(0)
                .getRecipe()
                .getStation());
    }

    @Test
    void runsARecipeOfSeveralFluidsOnlyInAMultiblockWithAHatchForEach() {
        String reactor = "gt.recipe.largechemicalreactor";
        StackKey product = key("test:product");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(
            new RecipeDefinition(
                "react",
                "test",
                RecipeStation.GREGTECH,
                reactor,
                product,
                1,
                Arrays.asList(ingredient(PLANK, 1)),
                1,
                1,
                false,
                true,
                new MachineRecipe(
                    reactor,
                    30,
                    100,
                    MachineRecipe.NO_CIRCUIT,
                    Arrays.asList(new MachineRecipe.Fluid("hydrogen", 1000), new MachineRecipe.Fluid("oxygen", 1000)),
                    Collections.<MachineRecipe.Fluid>emptyList(),
                    0,
                    false)));
        Map<StackKey, Integer> chests = new HashMap<StackKey, Integer>();
        for (String fluid : Arrays.asList("hydrogen", "oxygen")) {
            StackKey cell = key("test:" + fluid + "_cell");
            chests.put(cell, Integer.valueOf(2));
            catalog.add(
                new RecipeDefinition(
                    "pour-" + fluid,
                    "test",
                    RecipeStation.FLUID_CONTAINER,
                    "fluid container",
                    Fluids.bulk(fluid),
                    1000,
                    Arrays.asList(ingredient(cell, 1)),
                    1,
                    1,
                    false,
                    true));
        }
        ResourceLedger resources = new ResourceLedger(stock(PLANK, 2), chests);
        List<CraftPlanner.Fuel> noFuel = new ArrayList<CraftPlanner.Fuel>();
        Map<String, Long> basicReactor = new HashMap<String, Long>();
        basicReactor.put(reactor, Long.valueOf(32L));
        MultiblockCapability oneHatch = new MultiblockCapability(
            "Large Chemical Reactor at 1,2,3",
            reactor,
            128L,
            4,
            1,
            1,
            true,
            -1,
            null);
        MultiblockCapability twoHatches = new MultiblockCapability(
            "Large Chemical Reactor at 4,5,6",
            reactor,
            128L,
            4,
            2,
            1,
            true,
            -1,
            null);

        CraftPlan basicOnly = planner(catalog)
            .plan(product, 2, resources, new CraftPlanner.Context(noFuel, basicReactor));
        CraftPlan tooFewHatches = planner(catalog).plan(
            product,
            2,
            resources,
            new CraftPlanner.Context(
                noFuel,
                basicReactor,
                Collections.<String>emptySet(),
                false,
                Collections.<String, Long>emptyMap(),
                Arrays.asList(oneHatch)));
        CraftPlan plan = planner(catalog).plan(
            product,
            2,
            resources,
            new CraftPlanner.Context(
                noFuel,
                basicReactor,
                Collections.<String>emptySet(),
                false,
                Collections.<String, Long>emptyMap(),
                Arrays.asList(twoHatches)));

        assertFalse(basicOnly.isFeasible());
        assertTrue(
            tooFewHatches.getFailure()
                .contains("the Large Chemical Reactor at 1,2,3 has 1 input hatches; the recipe needs 2"));
        assertTrue(plan.isFeasible());
        assertTrue(hasChestWithdrawal(plan, key("test:hydrogen_cell"), 2));
        assertTrue(hasChestWithdrawal(plan, key("test:oxygen_cell"), 2));
    }

    @Test
    void namesCoilsTooColdForABlastFurnaceRecipe() {
        String blast = "gt.recipe.blastfurnace";
        StackKey ingot = key("test:steel_ingot");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(
            new RecipeDefinition(
                "steel",
                "test",
                RecipeStation.GREGTECH,
                blast,
                ingot,
                1,
                Arrays.asList(ingredient(PLANK, 1)),
                1,
                1,
                false,
                true,
                new MachineRecipe(
                    blast,
                    120,
                    500,
                    MachineRecipe.NO_CIRCUIT,
                    Collections.<MachineRecipe.Fluid>emptyList(),
                    Collections.<MachineRecipe.Fluid>emptyList(),
                    1000,
                    false)));
        ResourceLedger resources = new ResourceLedger(stock(PLANK, 1), emptyStock());
        List<CraftPlanner.Fuel> noFuel = new ArrayList<CraftPlanner.Fuel>();
        Map<String, Long> noMachines = new HashMap<String, Long>();

        CraftPlan cold = planner(catalog).plan(
            ingot,
            1,
            resources,
            new CraftPlanner.Context(
                noFuel,
                noMachines,
                Collections.<String>emptySet(),
                false,
                Collections.<String, Long>emptyMap(),
                Arrays.asList(new MultiblockCapability("EBF at 0,0,0", blast, 512L, 4, 0, 0, true, 901, null))));
        CraftPlan hot = planner(catalog).plan(
            ingot,
            1,
            resources,
            new CraftPlanner.Context(
                noFuel,
                noMachines,
                Collections.<String>emptySet(),
                false,
                Collections.<String, Long>emptyMap(),
                Arrays.asList(new MultiblockCapability("EBF at 0,0,0", blast, 512L, 4, 0, 0, true, 1801, null))));

        assertTrue(
            cold.getFailure()
                .contains("the EBF at 0,0,0 has coils reaching 901 K; the recipe needs 1000 K"));
        assertTrue(hot.isFeasible());
    }

    @Test
    void extractsMissingFluidIntoEmptyCellsAndPoursThem() {
        StackKey circuit = key("test:circuit");
        StackKey ingot = key("test:solder_ingot");
        StackKey empty = key("test:empty_cell");
        StackKey cell = key("test:solder_cell");
        String extractor = "gt.recipe.fluidextractor";
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(solderedRecipe(circuit));
        catalog.add(
            new RecipeDefinition(
                "pour",
                "test",
                RecipeStation.FLUID_CONTAINER,
                "fluid container",
                Fluids.bulk(SOLDER),
                144,
                Arrays.asList(ingredient(cell, 1)),
                1,
                1,
                false,
                true));
        catalog.add(
            new RecipeDefinition(
                "extract",
                "test",
                RecipeStation.GREGTECH,
                extractor,
                cell,
                1,
                Arrays.asList(ingredient(ingot, 1)),
                1,
                1,
                false,
                true,
                new MachineRecipe(extractor, 30, 40, MachineRecipe.NO_CIRCUIT, null, 0, SOLDER, 144),
                new FluidContainer(empty, cell, SOLDER, 144)));
        Map<StackKey, Integer> chests = stock(ingot, 4);
        chests.put(empty, Integer.valueOf(10));
        Map<String, Long> voltage = new HashMap<String, Long>();
        voltage.put(ASSEMBLER, Long.valueOf(32L));
        voltage.put(extractor, Long.valueOf(32L));

        CraftPlan plan = planner(catalog).plan(
            circuit,
            2,
            new ResourceLedger(stock(PLANK, 2), chests),
            new CraftPlanner.Context(new ArrayList<CraftPlanner.Fuel>(), voltage));

        assertTrue(plan.isFeasible());
        assertTrue(hasChestWithdrawal(plan, ingot, 2));
        assertTrue(hasChestWithdrawal(plan, empty, 2));
        assertEquals(
            3,
            plan.getSteps()
                .size());
    }

    @Test
    void fillsEmptyContainersOnlyFromAReachableSourceOfTheFluid() {
        StackKey empty = key("test:empty_cell");
        StackKey water = key("test:water_cell");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(
            new RecipeDefinition(
                "fill",
                "test",
                RecipeStation.FLUID_SOURCE,
                "water",
                water,
                1,
                Arrays.asList(ingredient(empty, 1)),
                1,
                1,
                false,
                true));
        Map<String, Long> noMachines = new HashMap<String, Long>();
        List<CraftPlanner.Fuel> noFuel = new ArrayList<CraftPlanner.Fuel>();

        CraftPlan withSink = planner(catalog).plan(
            water,
            3,
            new ResourceLedger(stock(empty, 3), emptyStock()),
            new CraftPlanner.Context(noFuel, noMachines, Collections.singleton("water")));
        CraftPlan without = planner(catalog).plan(
            water,
            3,
            new ResourceLedger(stock(empty, 3), emptyStock()),
            new CraftPlanner.Context(noFuel, noMachines));

        assertTrue(withSink.isFeasible());
        assertFalse(without.isFeasible());
    }

    @Test
    void drawsAHotFluidIntoCellsOnlyWhenProtectedFromCarryingThem() {
        StackKey ingot = key("test:solder_ingot");
        StackKey empty = key("test:empty_cell");
        StackKey cell = key("test:molten_solder_cell");
        String extractor = "gt.recipe.fluidextractor";
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(
            new RecipeDefinition(
                "extract",
                "test",
                RecipeStation.GREGTECH,
                extractor,
                cell,
                1,
                Arrays.asList(ingredient(ingot, 1)),
                1,
                1,
                false,
                true,
                new MachineRecipe(extractor, 30, 40, MachineRecipe.NO_CIRCUIT, null, 0, SOLDER, 144),
                new FluidContainer(empty, cell, SOLDER, 144, true)));
        Map<StackKey, Integer> inventory = stock(ingot, 1);
        inventory.put(empty, Integer.valueOf(1));
        Map<String, Long> voltage = new HashMap<String, Long>();
        voltage.put(extractor, Long.valueOf(32L));
        List<CraftPlanner.Fuel> noFuel = new ArrayList<CraftPlanner.Fuel>();
        java.util.Set<String> noSources = Collections.emptySet();

        CraftPlan bare = planner(catalog).plan(
            cell,
            1,
            new ResourceLedger(inventory, emptyStock()),
            new CraftPlanner.Context(noFuel, voltage, noSources, false));
        CraftPlan suited = planner(catalog).plan(
            cell,
            1,
            new ResourceLedger(inventory, emptyStock()),
            new CraftPlanner.Context(noFuel, voltage, noSources, true));

        assertFalse(bare.isFeasible());
        assertTrue(
            bare.getFailure()
                .contains("hazmat"));
        assertTrue(suited.isFeasible());
    }

    @Test
    void blamesTheHazardOverARecipeTheBotCanNeverRun() {
        StackKey ingot = key("test:hot_ingot");
        StackKey cell = key("test:molten_cell");
        RecipeCatalog catalog = new RecipeCatalog();
        catalog.add(
            new RecipeDefinition(
                "craft",
                "test",
                RecipeStation.CRAFTING_TABLE,
                "minecraft:crafting_table",
                cell,
                1,
                Arrays.asList(ingredient(ingot, 1)),
                1,
                1,
                false,
                true,
                null,
                null,
                true));
        catalog.add(
            new RecipeDefinition(
                "multiblock",
                "test",
                RecipeStation.GREGTECH,
                "gt.recipe.multiblock:fluids_or_conditions",
                cell,
                1,
                Arrays.asList(ingredient(ingot, 1)),
                1,
                1,
                false,
                false));

        CraftPlan plan = planner(catalog).plan(
            cell,
            1,
            new ResourceLedger(stock(ingot, 1), emptyStock()),
            new CraftPlanner.Context(new ArrayList<CraftPlanner.Fuel>(), new HashMap<String, Long>()));

        assertFalse(plan.isFeasible());
        assertTrue(
            plan.getFailure()
                .contains("hazmat"));
    }

    private static final String ASSEMBLER = "gt.recipe.circuitassembler";
    private static final String SOLDER = "molten.solderingalloy";

    private static RecipeDefinition solderedRecipe(StackKey output) {
        return new RecipeDefinition(
            "soldered",
            "test",
            RecipeStation.GREGTECH,
            ASSEMBLER,
            output,
            1,
            Arrays.asList(ingredient(PLANK, 1)),
            1,
            1,
            false,
            true,
            new MachineRecipe(ASSEMBLER, 30, 200, MachineRecipe.NO_CIRCUIT, SOLDER, 144));
    }

    private static CraftPlanner.Context assemblerContext() {
        Map<String, Long> voltage = new HashMap<String, Long>();
        voltage.put(ASSEMBLER, Long.valueOf(32L));
        return new CraftPlanner.Context(new ArrayList<CraftPlanner.Fuel>(), voltage);
    }

    private CraftPlanner planner(RecipeCatalog catalog) {
        return new CraftPlanner(catalog, 100, 10, TimeUnit.SECONDS.toNanos(1));
    }

    private static RecipeDefinition recipe(String id, StackKey output, int outputCount,
        IngredientRequirement... ingredients) {
        List<IngredientRequirement> slots = new ArrayList<IngredientRequirement>();
        slots.addAll(Arrays.asList(ingredients));
        return new RecipeDefinition(
            id,
            "test",
            RecipeStation.CRAFTING_TABLE,
            "minecraft:crafting_table",
            output,
            outputCount,
            slots,
            3,
            3,
            false,
            true);
    }

    private static IngredientRequirement ingredient(StackKey key, int count) {
        return new IngredientRequirement(Arrays.asList(key), count, true);
    }

    private static StackKey key(String itemId) {
        return new StackKey(itemId, 0, "");
    }

    private static Map<StackKey, Integer> stock(StackKey key, int count) {
        Map<StackKey, Integer> stock = new HashMap<StackKey, Integer>();
        stock.put(key, Integer.valueOf(count));
        return stock;
    }

    private static Map<StackKey, Integer> emptyStock() {
        return new HashMap<StackKey, Integer>();
    }

    private static boolean hasWithdrawal(CraftPlan plan, StackKey key) {
        for (ResourceLedger.Withdrawal withdrawal : plan.getWithdrawals()) if (withdrawal.getKey()
            .equals(key)) return true;
        return false;
    }

    private static boolean hasChestWithdrawal(CraftPlan plan, StackKey key, int count) {
        for (ResourceLedger.Withdrawal withdrawal : plan.getWithdrawals()) {
            if (withdrawal.getSource() == ResourceLedger.Source.CHEST && withdrawal.getKey()
                .equals(key) && withdrawal.getCount() == count) return true;
        }
        return false;
    }
}
