package dev.nottambok.gtnhaibot.client.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.nottambok.gtnhaibot.client.build.BuildRules.State;
import dev.nottambok.gtnhaibot.client.build.BuildRules.Step;
import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;

class BuildRulesTest {

    private static final StackKey MACHINE = new StackKey("gregtech:gt.blockmachines", 301, null);
    private static final StackKey CABLE = new StackKey("gregtech:gt.blockmachines", 1246, null);
    private static final StackKey COVER = new StackKey("gregtech:gt.metaitem.01", 32630, null);

    private final Placement generator = put(Placement.Kind.GENERATOR, MACHINE, 0, -1);
    private final Placement generatorCover = put(Placement.Kind.COVER, COVER, 0, 1);
    private final Placement cable = put(Placement.Kind.CABLE, CABLE, 1, -1);
    private final Placement machine = put(Placement.Kind.MACHINE, MACHINE, 2, -1);

    private static Placement put(Placement.Kind kind, StackKey item, int x, int side) {
        return new Placement(kind, item, x, 64, 0, -1, -1, side, null, "");
    }

    private static BuildPlan plan(Placement... placements) {
        return new BuildPlan(
            "p1",
            0,
            0,
            64,
            0,
            4,
            66,
            4,
            Arrays.asList(placements),
            Collections.<StackKey, Integer>emptyMap(),
            Collections.<String>emptyList(),
            Collections.<Station>emptyList(),
            "");
    }

    @Test
    void acceptsOnlyOneBlockPerPlaceAndCoversOnPlannedBlocks() {
        assertNull(BuildRules.contradiction(plan(generator, generatorCover, cable, machine)));
        assertNotNull(BuildRules.contradiction(plan(machine, put(Placement.Kind.CABLE, CABLE, 2, -1))));
        assertNotNull(BuildRules.contradiction(plan(machine, generatorCover)));
    }

    @Test
    void acceptsNoPlacementOutsideTheArea() {
        assertThrows(IllegalArgumentException.class, () -> plan(put(Placement.Kind.CABLE, CABLE, 5, -1)));
    }

    @Test
    void buildsOnlyIntoEmptyPlacesAndSkipsWhatIsBuilt() {
        BuildPlan plan = plan(generator, cable, machine);
        BuildRules.Site site = placement -> placement == machine ? State.BUILT
            : placement == cable ? State.BLOCKED : State.EMPTY;
        assertEquals(Collections.singletonList(generator), BuildRules.remaining(plan, site));
        assertEquals(Collections.singletonList(cable), BuildRules.blocked(plan, site));
    }

    /** The plan's area on a stone floor under a roof, with one block or change in it. */
    private static SiteFinder.BlockGrid area(Pos block, Pos noFloor, Pos rain) {
        return new SiteFinder.BlockGrid() {

            @Override
            public boolean isLoaded(int x, int z) {
                return true;
            }

            @Override
            public boolean isAir(int x, int y, int z) {
                return !new Pos(x, y, z).equals(block);
            }

            @Override
            public boolean isFloor(int x, int y, int z) {
                return y == 63 && !new Pos(x, y, z).equals(noFloor);
            }

            @Override
            public boolean isDry(int x, int y, int z) {
                return !new Pos(x, y, z).equals(rain);
            }
        };
    }

    @Test
    void refusesAnAreaChangedInItsMarginFloorHeadroomOrRoof() {
        BuildPlan plan = plan(generator, cable, machine);
        Set<Pos> none = Collections.<Pos>emptySet();
        assertNull(BuildRules.changed(plan, area(null, null, null), none));
        for (Pos block : Arrays.asList(new Pos(4, 64, 4), new Pos(2, 66, 0)))
            assertNotNull(BuildRules.changed(plan, area(block, null, null), none), "block at " + block);
        assertNotNull(BuildRules.changed(plan, area(null, new Pos(4, 63, 4), null), none));
        assertNotNull(BuildRules.changed(plan, area(null, null, new Pos(4, 66, 4)), none));

        // A block in a planned place is only fine when the bot put it there.
        Pos own = BuildRules.at(machine);
        assertNotNull(BuildRules.changed(plan, area(own, null, null), none));
        assertNull(BuildRules.changed(plan, area(own, null, null), Collections.singleton(own)));
    }

    @Test
    void listsHowManyOfEachMaterialAreMissing() {
        List<Placement> placements = Arrays.asList(generator, machine, cable);
        assertEquals(Collections.singletonMap(MACHINE, Integer.valueOf(1)), BuildRules.missing(placements, key -> 1));
        assertEquals(Collections.emptyMap(), BuildRules.missing(placements, key -> 2));
    }

    @Test
    void placesGeneratorsAfterEverythingElseAndConnectsThemLast() {
        List<Step> steps = BuildRules.steps(
            Arrays.asList(generator, generatorCover, cable, machine),
            placement -> placement.kind == Placement.Kind.GENERATOR);
        Placement[] order = { cable, machine, generator, generatorCover, generator };
        assertEquals(order.length, steps.size());
        for (int i = 0; i < order.length; i++) {
            assertSame(order[i], steps.get(i).placement);
            assertEquals(i == 4, steps.get(i).connectsGenerator);
        }

        // The cable has nothing to be placed against yet: the machine goes first, but never the generator.
        Set<Step> done = new HashSet<Step>();
        assertSame(steps.get(1), BuildRules.next(steps, done, step -> step.placement != cable));
        done.add(steps.get(1));
        assertNull(BuildRules.next(steps, done, step -> step.placement != cable));
    }
}
