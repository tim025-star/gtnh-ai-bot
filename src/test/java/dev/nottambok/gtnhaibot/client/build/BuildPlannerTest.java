package dev.nottambok.gtnhaibot.client.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.nottambok.gtnhaibot.client.build.Placement.Kind;
import dev.nottambok.gtnhaibot.client.crafting.Fluids;
import dev.nottambok.gtnhaibot.client.crafting.IngredientRequirement;
import dev.nottambok.gtnhaibot.client.crafting.MachineRecipe;
import dev.nottambok.gtnhaibot.client.crafting.RecipeCatalog;
import dev.nottambok.gtnhaibot.client.crafting.RecipeDefinition;
import dev.nottambok.gtnhaibot.client.crafting.RecipeStation;
import dev.nottambok.gtnhaibot.client.crafting.ResourceLedger;
import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.line.LineDesign;
import dev.nottambok.gtnhaibot.client.line.LinePlanner;
import dev.nottambok.gtnhaibot.client.line.MachineKind;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;
import dev.nottambok.gtnhaibot.client.power.GeneratorType;
import dev.nottambok.gtnhaibot.client.power.PowerCatalog;
import dev.nottambok.gtnhaibot.client.power.PowerPlanner;

class BuildPlannerTest {

    private static final int LV = 1, MV = 2;
    private static final String BENDER = "gt.recipe.metalbender", MACERATOR = "gt.recipe.macerator",
        ALLOY = "gt.recipe.alloysmelter", CHEMICAL = "gt.recipe.chemicalreactor", BLAST = "gt.recipe.blastfurnace";
    private static final StackKey PLATE = key("plate"), INGOT = key("ingot"), DUST = key("dust"), ORE = key("ore"),
        SAND = key("sand"), MOLD = key("mold");
    private static final StackKey ACID = Fluids.bulk("acid"), WATER = Fluids.bulk("water");
    private static final StackKey CHEST = key("chest"), BUFFER = key("buffer"), TANK = key("tank"), PUMP = key("pump"),
        ITEM_PIPE = key("item_pipe"), CABLE = key("cable"), FLUID_PIPE = key("fluid_pipe"),
        GENERATOR = key("generator");
    /** Offsets by ForgeDirection ordinal. */
    private static final int[][] SIDES = { { 0, -1, 0 }, { 0, 1, 0 }, { 0, 0, -1 }, { 0, 0, 1 }, { -1, 0, 0 },
        { 1, 0, 0 } };

    private static final SiteFinder.Site PLAIN = new SiteFinder.Site(100, 64, -20, false);
    private static final SiteFinder.Site TURNED = new SiteFinder.Site(100, 64, -20, true);

    @Test
    void laysOutAPipedLineInsideItsAreaInBuildOrder() throws BuildPlanner.Refusal {
        // 4 macerators feed 2 benders.
        LineDesign design = design(PLATE, 12, LV, ingotsAndPlates(200, 400, null));
        for (SiteFinder.Site site : Arrays.asList(PLAIN, TURNED)) {
            BuildPlan plan = plan(design, site);
            assertSound(plan);

            assertEquals(
                design.machines.get(0)
                    .toMake()
                    + design.machines.get(1)
                        .toMake(),
                count(plan, Kind.MACHINE));
            Map<StackKey, Integer> used = new HashMap<StackKey, Integer>();
            for (Placement placement : plan.placements)
                used.put(placement.item, 1 + (used.containsKey(placement.item) ? used.get(placement.item) : 0));
            assertEquals(used, plan.materials);

            // Machines first; every cover after its block; the piece joining the generators to the line last.
            assertEquals(Kind.MACHINE, plan.placements.get(0).kind);
            assertTrue(last(plan, Kind.MACHINE) < first(plan, Kind.STORAGE));
            assertTrue(last(plan, Kind.ITEM_PIPE) < first(plan, Kind.GENERATOR));
            assertTrue(last(plan, Kind.GENERATOR) < first(plan, Kind.CABLE));
            Placement link = plan.placements.get(plan.placements.size() - 1);
            assertEquals(Kind.CABLE, link.kind);
            assertNull(at(plan, link.x, link.y - 1, link.z));
            int joined = 0;
            for (int side = 2; side < 6; side++)
                if (at(plan, link.x + SIDES[side][0], link.y, link.z + SIDES[side][2]) != null) joined++;
            assertEquals(2, joined);

            assertTrue(plan.summary.contains("the player must approve"), plan.summary);
            assertTrue(plan.summary.contains("set programmed circuit 1"), plan.summary);
            assertTrue(plan.summary.contains("put one mold"), plan.summary);
            assertTrue(
                plan.brief(600)
                    .length() <= 600);
        }
    }

    @Test
    void feedsSingleMachinesDirectlyAndFluidsFromTanks() throws BuildPlanner.Refusal {
        LineDesign chain = design(PLATE, 2, LV, ingotsAndPlates(200, 200, null));
        BuildPlan direct = plan(chain, TURNED);
        assertSound(direct);
        assertEquals(2, count(direct, Kind.MACHINE));
        assertEquals(0, count(direct, Kind.ITEM_PIPE));

        // One reactor taking an item and a fluid, and several taking only fluid.
        RecipeDefinition etch = recipe(CHEMICAL, 100, MachineRecipe.NO_CIRCUIT, fluid("acid", 100), PLATE, ore(1));
        BuildPlan mixed = plan(design(PLATE, 6, LV, etch), PLAIN);
        assertSound(mixed);
        assertEquals(0, count(mixed, Kind.ITEM_PIPE));
        RecipeDefinition settle = recipe(CHEMICAL, 200, MachineRecipe.NO_CIRCUIT, fluid("acid", 100), PLATE);
        BuildPlan fluids = plan(design(PLATE, 15, LV, settle), TURNED);
        assertSound(fluids);
        assertTrue(count(fluids, Kind.FLUID_PIPE) > 0);
    }

    @Test
    void joinsStepsAndRawItemsInOnePipe() throws BuildPlanner.Refusal {
        BuildPlan plan = plan(
            design(
                PLATE,
                12,
                LV,
                recipe(ALLOY, 200, MachineRecipe.NO_CIRCUIT, null, PLATE, need(INGOT), need(DUST), need(SAND)),
                recipe(BENDER, 200, MachineRecipe.NO_CIRCUIT, null, INGOT, ore(1)),
                recipe(MACERATOR, 200, MachineRecipe.NO_CIRCUIT, null, DUST, ore(2))),
            PLAIN);
        assertSound(plan);
        // Ore for each of the first two steps, and sand for the last.
        assertEquals(3, plan.materials.get(BUFFER));
    }

    @Test
    void refusesMoreRawItemsThanABufferMoves() throws BuildPlanner.Refusal {
        // An LV buffer moves a stack every 200 ticks: 384 a minute.
        RecipeDefinition press = recipe(BENDER, 100, MachineRecipe.NO_CIRCUIT, null, PLATE, ore(32));
        assertEquals(1, plan(design(PLATE, 12, LV, press), PLAIN).materials.get(BUFFER));
        assertRefused("384", design(PLATE, 13, LV, press));
        // MV buffers are no faster, and several kinds of item share a buffer's moves.
        assertEquals(384, Parts.bufferItemsPerMinute(MV, 1));
        assertEquals(192, Parts.bufferItemsPerMinute(0, 1));
        assertEquals(192, Parts.bufferItemsPerMinute(LV, 2));
    }

    /** Tending trusts these to find the buffers, tanks and chest, and to know how much each takes. */
    @Test
    void tellsWhereTheLineIsSupplied() throws BuildPlanner.Refusal {
        RecipeDefinition etch = recipe(CHEMICAL, 100, MachineRecipe.NO_CIRCUIT, fluid("acid", 100), PLATE, ore(1));
        for (SiteFinder.Site site : Arrays.asList(PLAIN, TURNED)) {
            BuildPlan plan = plan(design(PLATE, 6, LV, etch), site);
            Map<StackKey, StackKey> blocks = new HashMap<StackKey, StackKey>();
            Map<StackKey, Double> rates = new HashMap<StackKey, Double>();
            for (Station station : plan.stations)
                for (Map.Entry<StackKey, Double> rate : station.perMinute.entrySet()) {
                    blocks.put(rate.getKey(), at(plan, station.x, station.y, station.z).item);
                    rates.put(rate.getKey(), rate.getValue());
                }
            Map<StackKey, StackKey> expected = new HashMap<StackKey, StackKey>();
            expected.put(PLATE, CHEST);
            expected.put(ORE, BUFFER);
            expected.put(ACID, TANK);
            expected.put(Fluids.bulk("diesel"), TANK);
            assertEquals(expected, blocks);
            assertEquals(6.0D, rates.get(PLATE), 0.01D);
            assertEquals(6.0D, rates.get(ORE), 0.01D);
            assertEquals(600.0D, rates.get(ACID), 1.0D);
            assertTrue(rates.get(Fluids.bulk("diesel")) > 0.0D);
        }
    }

    @Test
    void refusesWhatItCannotBuild() {
        assertRefused("multiblock", design(INGOT, 1, LV, recipe(BLAST, 200, 0, null, INGOT, ore(1))));
        // The bending takes MV, the macerating LV.
        LineDesign mixed = design(PLATE, 2, MV, ingotsAndPlates(200, 200, 100));
        assertRefused("mixes", mixed);
        assertRefused("machines", design(PLATE, 600, LV, ingotsAndPlates(200, 200, null)));
    }

    private static void assertRefused(String why, final LineDesign design) {
        BuildPlanner.Refusal refusal = assertThrows(BuildPlanner.Refusal.class, () -> plan(design, PLAIN));
        assertTrue(
            refusal.getMessage()
                .contains(why),
            refusal.getMessage());
    }

    /**
     * What must hold for any plan: blocks at distinct places inside the area with its margin free, each on the floor or
     * against an earlier one, covers on earlier blocks, and nothing joined that must not be.
     */
    private static void assertSound(BuildPlan plan) {
        Map<Pos, Placement> placed = new LinkedHashMap<Pos, Placement>();
        for (Placement placement : plan.placements) {
            Pos at = new Pos(placement.x, placement.y, placement.z);
            if (placement.kind == Kind.COVER) {
                assertNotNull(placed.get(at), "cover before its block");
                assertTrue(placement.side >= 0);
                continue;
            }
            assertTrue(
                at.x > plan.minX && at.x < plan.maxX && at.z > plan.minZ && at.z < plan.maxZ && at.y < plan.maxY,
                "no margin at " + placement.purpose);
            assertNull(placed.put(at, placement), "two blocks at one place: " + placement.purpose);
            boolean supported = at.y == plan.minY;
            for (int side = 0; side < 6; side++) supported |= placed.containsKey(beside(at, side));
            assertTrue(supported, "nothing to place against: " + placement.purpose);
        }
        for (Map.Entry<Pos, Placement> entry : placed.entrySet()) {
            Placement block = entry.getValue();
            if (block.kind == Kind.MACHINE) {
                // The main face takes nothing, so nothing may feed or be fed there.
                assertTrue(block.facing >= 2 && block.outputSide >= 2 && block.facing != block.outputSide);
                Placement front = placed.get(beside(entry.getKey(), block.outputSide));
                assertNotNull(front, "outputs into nothing: " + block.purpose);
                assertTrue(front.kind != Kind.GENERATOR && !BUFFER.equals(front.item), block.purpose);
                assertEquals(Kind.CABLE, placed.get(beside(entry.getKey(), 1)).kind);
            }
            if (block.kind == Kind.GENERATOR) assertEquals(Kind.CABLE, placed.get(beside(entry.getKey(), 1)).kind);
            if (BUFFER.equals(block.item)) {
                Placement fed = placed.get(beside(entry.getKey(), block.outputSide));
                assertTrue(
                    fed.kind == Kind.MACHINE && fed.outputSide != opposite(block.outputSide)
                        && fed.facing != opposite(block.outputSide) || fed.kind == Kind.ITEM_PIPE,
                    block.purpose);
            }
        }
        // Pipes that touch carry the same.
        for (Map.Entry<Pos, Placement> entry : placed.entrySet()) {
            Kind kind = entry.getValue().kind;
            if (kind != Kind.FLUID_PIPE && kind != Kind.ITEM_PIPE) continue;
            for (int side = 0; side < 6; side++) {
                Placement next = placed.get(beside(entry.getKey(), side));
                if (next != null && next.kind == kind) assertEquals(entry.getValue().purpose, next.purpose);
            }
        }
    }

    private static Pos beside(Pos at, int side) {
        return new Pos(at.x + SIDES[side][0], at.y + SIDES[side][1], at.z + SIDES[side][2]);
    }

    private static int opposite(int side) {
        return side ^ 1;
    }

    private static Placement at(BuildPlan plan, int x, int y, int z) {
        for (Placement placement : plan.placements)
            if (placement.x == x && placement.y == y && placement.z == z) return placement;
        return null;
    }

    private static int count(BuildPlan plan, Kind kind) {
        int count = 0;
        for (Placement placement : plan.placements) if (placement.kind == kind) count++;
        return count;
    }

    private static int first(BuildPlan plan, Kind kind) {
        for (int i = 0; i < plan.placements.size(); i++) if (plan.placements.get(i).kind == kind) return i;
        throw new AssertionError("no " + kind);
    }

    private static int last(BuildPlan plan, Kind kind) {
        int last = -1;
        for (int i = 0; i < plan.placements.size(); i++) if (plan.placements.get(i).kind == kind) last = i;
        return last;
    }

    private static BuildPlan plan(LineDesign design, SiteFinder.Site site) throws BuildPlanner.Refusal {
        PowerCatalog fuels = new PowerCatalog();
        fuels.addFuel("gt.recipe.dieselgeneratorfuel", "diesel", 480);
        LineDesign.Names names = new LineDesign.Names() {

            @Override
            public String of(StackKey key) {
                return key.getItemId()
                    .substring("test:".length());
            }
        };
        List<PowerPlanner.Option> options = design.dominantTier() < 0 ? Collections.<PowerPlanner.Option>emptyList()
            : PowerPlanner.plan(
                design.peak(),
                design.dominantTier(),
                Arrays.asList(new PowerPlanner.Supply("diesel", true, 64000L, 0, "tank")),
                Collections.<String, Long>emptyMap(),
                Collections.<PowerPlanner.Generator>emptyList(),
                fuels);
        BuildPlanner.Layout layout = BuildPlanner.layout(design, options, parts(), names);
        return BuildPlanner.plan("plan-1", design, layout, site, 0, parts(), names);
    }

    private static Parts parts() {
        return new Parts(
            CHEST,
            Collections.singletonMap(LV, BUFFER),
            TANK,
            PUMP,
            Arrays.asList(ITEM_PIPE),
            Arrays.asList(new Parts.Cable(CABLE, 32L, 8L, 1L)),
            Arrays.asList(new Parts.FluidPipe(FLUID_PIPE, 40, 1000, true)),
            Arrays.asList(new Parts.Generator(GeneratorType.COMBUSTION, LV, GENERATOR)),
            new Parts.Stock() {

                @Override
                public int count(StackKey item) {
                    return CHEST.equals(item) ? 5 : 0;
                }

                @Override
                public boolean craftable(StackKey item) {
                    return true;
                }
            },
            new Parts.FluidTraits() {

                @Override
                public int kelvin(String fluid) {
                    return 300;
                }

                @Override
                public boolean gas(String fluid) {
                    return false;
                }
            });
    }

    /** Ore is macerated to ingots, and an ingot bent with a mold into a plate. */
    private static RecipeDefinition[] ingotsAndPlates(int bendTicks, int macerateTicks, Integer bendEu) {
        MachineRecipe bend = machine(BENDER, bendEu == null ? 16 : bendEu, bendTicks, 1, null, PLATE);
        return new RecipeDefinition[] {
            definition(bend, PLATE, need(INGOT), new IngredientRequirement(Collections.singletonList(MOLD), 1, false)),
            recipe(MACERATOR, macerateTicks, MachineRecipe.NO_CIRCUIT, null, INGOT, ore(1)) };
    }

    private static LineDesign design(StackKey target, int perMinute, int tier, RecipeDefinition... recipes) {
        RecipeCatalog catalog = new RecipeCatalog();
        for (RecipeDefinition recipe : recipes) catalog.add(recipe);
        List<MachineKind> kinds = new ArrayList<MachineKind>();
        for (String map : Arrays.asList(BENDER, MACERATOR, ALLOY, CHEMICAL)) for (int t = LV; t <= MV; t++)
            kinds.add(new MachineKind(map + t, key(map + t), map, t, 8L << (2 * t), 1, false, 3, 2, 1, 1));
        kinds.add(new MachineKind("Blast Furnace", key("ebf"), BLAST, LV, 32L, 1, true, 0, 0, 0, 0));
        Map<StackKey, Integer> stock = new HashMap<StackKey, Integer>();
        stock.put(ORE, 1000000);
        stock.put(SAND, 1000000);
        stock.put(MOLD, 1);
        LineDesign design = new LinePlanner(
            catalog,
            kinds,
            new LinePlanner.Base(
                new ResourceLedger(new HashMap<StackKey, Integer>(), stock),
                Arrays.asList(
                    new PowerPlanner.Supply("acid", true, -1L, 0, "pump"),
                    new PowerPlanner.Supply("water", true, -1L, 0, "pump")),
                Collections.<LinePlanner.Machine>emptyList())).design(target, perMinute, tier);
        assertNull(design.failure);
        return design;
    }

    private static RecipeDefinition recipe(String map, int ticks, int circuit, List<MachineRecipe.Fluid> fluids,
        StackKey output, IngredientRequirement... inputs) {
        return definition(machine(map, 16, ticks, circuit, fluids, output), output, inputs);
    }

    private static MachineRecipe machine(String map, int eu, int ticks, int circuit, List<MachineRecipe.Fluid> fluids,
        StackKey output) {
        return new MachineRecipe(
            map,
            eu,
            ticks,
            circuit,
            fluids == null ? Collections.<MachineRecipe.Fluid>emptyList() : fluids,
            Collections.<MachineRecipe.Fluid>emptyList(),
            0,
            false,
            Collections.singletonMap(output, 1));
    }

    private static RecipeDefinition definition(MachineRecipe machine, StackKey output, IngredientRequirement... in) {
        return new RecipeDefinition(
            machine.getRecipeMap() + output.getItemId(),
            "test",
            RecipeStation.GREGTECH,
            machine.getRecipeMap(),
            output,
            1,
            Arrays.asList(in),
            in.length,
            1,
            false,
            true,
            machine,
            null,
            false,
            RecipeDefinition.CERTAIN);
    }

    private static List<MachineRecipe.Fluid> fluid(String name, int litres) {
        return Collections.singletonList(new MachineRecipe.Fluid(name, litres));
    }

    private static IngredientRequirement ore(int count) {
        return new IngredientRequirement(Collections.singletonList(ORE), count, true);
    }

    private static IngredientRequirement need(StackKey item) {
        return new IngredientRequirement(Collections.singletonList(item), 1, true);
    }

    private static StackKey key(String name) {
        return new StackKey("test:" + name, 0, "");
    }
}
