package dev.nottambok.gtnhaibot.client.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Goal;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Move;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Result;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Status;

class GridPathfinderTest {

    /** Flat ground up to y=63 (players stand at y=64) plus any extra solid blocks and dug-out air. */
    private static final class World implements GridPathfinder.Terrain {

        private final Set<Pos> solid = new HashSet<Pos>();
        private final Set<Pos> air = new HashSet<Pos>();
        private final Set<Pos> openables = new HashSet<Pos>();
        /** Blocked cells too high (fences) or too thin (doors) to stand on. */
        private final Set<Pos> notFloors = new HashSet<Pos>();
        private final Set<Pos> lowFloors = new HashSet<Pos>();
        private final Set<Pos> hazards = new HashSet<Pos>();
        private final Set<Pos> ladders = new HashSet<Pos>();
        private final Set<Pos> water = new HashSet<Pos>();

        /** Water replacing the ground. */
        World water(int x, int y, int z) {
            water.add(new Pos(x, y, z));
            return air(x, y, z);
        }

        @Override
        public boolean isWater(int x, int y, int z) {
            return water.contains(new Pos(x, y, z));
        }

        World ladder(int x, int y, int z) {
            ladders.add(new Pos(x, y, z));
            return this;
        }

        @Override
        public boolean isClimbable(int x, int y, int z) {
            return ladders.contains(new Pos(x, y, z));
        }

        World solid(int x, int y, int z) {
            solid.add(new Pos(x, y, z));
            return this;
        }

        World hazard(int x, int y, int z) {
            hazards.add(new Pos(x, y, z));
            return this;
        }

        @Override
        public boolean isHazard(int x, int y, int z) {
            return hazards.contains(new Pos(x, y, z));
        }

        World air(int x, int y, int z) {
            air.add(new Pos(x, y, z));
            return this;
        }

        /** A closed trapdoor or fence gate. */
        World openable(int x, int y, int z) {
            openables.add(new Pos(x, y, z));
            return this;
        }

        /** A closed two-block door with its lower half at y. */
        World door(int x, int y, int z) {
            for (int dy = 0; dy <= 1; dy++) {
                openables.add(new Pos(x, y + dy, z));
                notFloors.add(new Pos(x, y + dy, z));
            }
            return this;
        }

        World fence(int x, int y, int z) {
            notFloors.add(new Pos(x, y, z));
            return this;
        }

        World lowFloor(int x, int y, int z) {
            lowFloors.add(new Pos(x, y, z));
            return this;
        }

        @Override
        public boolean isOpenable(int x, int y, int z) {
            return openables.contains(new Pos(x, y, z));
        }

        @Override
        public boolean isLowFloor(int x, int y, int z) {
            return lowFloors.contains(new Pos(x, y, z));
        }

        @Override
        public boolean isPassable(int x, int y, int z) {
            Pos p = new Pos(x, y, z);
            return (y > 63 || air.contains(p)) && !solid.contains(p)
                && !openables.contains(p)
                && !notFloors.contains(p);
        }

        @Override
        public boolean isFloor(int x, int y, int z) {
            return !isPassable(x, y, z) && !notFloors.contains(new Pos(x, y, z));
        }
    }

    @Test
    void climbsALadderToALedgeItCannotJumpOnto() {
        // A wall at x=2 rises four blocks to a ledge; ladders cover its face at x=1.
        World world = new World();
        for (int y = 64; y <= 67; y++) world.solid(2, y, 0)
            .ladder(1, y, 0);
        world.solid(3, 67, 0);
        world.solid(4, 67, 0);

        Result result = GridPathfinder.find(world, new Pos(0, 64, 0), Goal.standAt(new Pos(4, 68, 0)), 1000);

        assertEquals(Status.FOUND, result.status);
        assertEquals(new Pos(4, 68, 0), last(result.path));
        assertEquals(
            Status.FOUND,
            GridPathfinder.find(world, new Pos(4, 68, 0), Goal.standAt(new Pos(0, 64, 0)), 1000).status);
    }

    @Test
    void gotoAimedAtTheGroundBlockArrivesOnTopOfIt() {
        World world = new World();
        Pos start = new Pos(0, 64, 0);
        Goal goal = Goal.standAt(new Pos(5, 63, 0));

        Result result = GridPathfinder.find(world, start, goal, 1000);

        assertEquals(Status.FOUND, result.status);
        assertEquals(new Pos(5, 64, 0), last(result.path));
        assertEquals(Status.ARRIVED, GridPathfinder.find(world, new Pos(5, 64, 0), goal, 1000).status);
        Goal inTheAir = Goal.standAt(new Pos(5, 70, 0));
        assertEquals(new Pos(5, 64, 0), last(GridPathfinder.find(world, start, inTheAir, 1000).path));
    }

    @Test
    void interactionNeverStopsInAHazardButAnExactGotoMay() {
        // Thorns fill the row in front of the block; the reachable cells beside it are clear.
        World world = new World().solid(5, 64, 0)
            .hazard(2, 64, 0)
            .hazard(3, 64, 0)
            .hazard(4, 64, 0);
        Pos start = new Pos(0, 64, 0);

        Pos stand = last(GridPathfinder.find(world, start, Goal.interact(new Pos(5, 64, 0), null), 1000).path);

        assertFalse(world.isHazard(stand.x, stand.y, stand.z));
        assertEquals(
            new Pos(3, 64, 0),
            last(GridPathfinder.find(world, start, Goal.standAt(new Pos(3, 64, 0)), 1000).path));
    }

    @Test
    void pathClimbsAOneBlockStepInsteadOfWalkingThroughIt() {
        World world = new World();
        for (int z = -3; z <= 3; z++) world.solid(2, 64, z);

        Result result = GridPathfinder.find(world, new Pos(0, 64, 0), Goal.standAt(new Pos(2, 65, 0)), 1000);

        assertEquals(Status.FOUND, result.status);
        assertEquals(new Pos(1, 64, 0), result.path.get(0));
        assertEquals(new Pos(2, 65, 0), result.path.get(1));
    }

    @Test
    void enclosedBlockIsReachableFromWithinArmReach() {
        World world = new World().solid(5, 64, 0)
            .solid(4, 64, 0)
            .solid(6, 64, 0)
            .solid(5, 64, 1)
            .solid(5, 64, -1);
        for (int x = 3; x <= 7; x++) for (int z = -2; z <= 2; z++) world.solid(x, 65, z)
            .solid(x, 66, z);

        Result result = GridPathfinder.find(world, new Pos(-5, 64, 0), Goal.interact(new Pos(5, 64, 0), null), 1000);

        assertEquals(Status.FOUND, result.status);
        assertEquals(new Pos(1, 64, 0), last(result.path));
    }

    @Test
    void walledOffDestinationHasNoPath() {
        World world = new World();
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
            if (Math.abs(x) == 2 || Math.abs(z) == 2) world.solid(x, 64, z)
                .solid(x, 65, z)
                .solid(x, 66, z);
        }

        Result result = GridPathfinder.find(world, new Pos(0, 64, 0), Goal.standAt(new Pos(10, 64, 0)), 5000);

        assertEquals(Status.NO_PATH, result.status);
    }

    @Test
    void searchLimitFromDeadEndIsNotNoPath() {
        // A long wall right in front of the start: no explored position gets closer to the goal than the start.
        World world = new World();
        for (int z = -100; z <= 100; z++) world.solid(1, 64, z)
            .solid(1, 65, z)
            .solid(1, 66, z);
        Pos start = new Pos(0, 64, 0);
        Goal goal = Goal.standAt(new Pos(10, 64, 0));

        GridPathfinder.Search search = GridPathfinder
            .search(world, start, goal, Collections.<Move>emptySet(), Collections.<Pos>emptySet(), 500);

        assertNull(search.advance(100));
        assertEquals(Status.SEARCH_LIMIT, search.advance(Integer.MAX_VALUE).status);
        assertEquals(Status.SEARCH_LIMIT, GridPathfinder.find(world, start, goal, 500).status);
    }

    @Test
    void blockedMoveIsAvoidedOnReplan() {
        World world = new World();
        Pos start = new Pos(0, 64, 0);
        Goal goal = Goal.standAt(new Pos(3, 64, 0));
        Set<Move> blocked = Collections.singleton(new Move(start, new Pos(1, 64, 0)));

        Result result = GridPathfinder.search(world, start, goal, blocked, Collections.<Pos>emptySet(), 1000)
            .advance(Integer.MAX_VALUE);

        assertEquals(new Pos(1, 64, 0), GridPathfinder.find(world, start, goal, 1000).path.get(0));
        assertEquals(Status.FOUND, result.status);
        assertNotEquals(new Pos(1, 64, 0), result.path.get(0));
    }

    @Test
    void closedDoorAndTrapdoorHatchAreCrossable() {
        // A wall with a closed door at z=0, then a trapdoor in the floor over a ladder shaft down to a room.
        World world = new World();
        for (int z = -6; z <= 6; z++) {
            if (z != 0) world.solid(-2, 64, z)
                .solid(-2, 65, z);
        }
        world.door(-2, 64, 0)
            .openable(0, 63, 0);
        for (int y = 59; y <= 62; y++) world.air(0, y, 0)
            .ladder(0, y, 0);
        for (int x = 1; x <= 4; x++) world.air(x, 59, 0)
            .air(x, 60, 0);

        Result result = GridPathfinder.find(world, new Pos(-4, 64, 0), Goal.standAt(new Pos(3, 59, 0)), 5000);

        assertEquals(Status.FOUND, result.status);
        assertTrue(result.path.contains(new Pos(-2, 64, 0)));
        assertTrue(result.path.contains(new Pos(0, 62, 0)));
        assertEquals(new Pos(3, 59, 0), last(result.path));
    }

    @Test
    void fenceIsNotAStepAndLilyPadIsStandable() {
        World world = new World();
        for (int z = -3; z <= 3; z++) world.fence(2, 64, z);
        // A lily pad on a pond: the player stands in the pad's cell, not on top of it.
        world.air(6, 63, 0)
            .lowFloor(6, 64, 0);

        Result result = GridPathfinder.find(world, new Pos(0, 64, 0), Goal.standAt(new Pos(4, 64, 0)), 1000);

        assertEquals(Status.FOUND, result.status);
        for (Pos p : result.path) assertEquals(64, p.y);
        assertTrue(GridPathfinder.canStand(world, new Pos(6, 64, 0)));
        assertFalse(GridPathfinder.canStand(world, new Pos(6, 65, 0)));
        assertEquals(
            new Pos(6, 64, 0),
            last(GridPathfinder.find(world, new Pos(4, 64, 0), Goal.standAt(new Pos(6, 64, 0)), 1000).path));
    }

    @Test
    void dropsTwoBlocksButNotFour() {
        World low = new World();
        World high = new World();
        for (int x = -3; x <= 0; x++) for (int z = -3; z <= 3; z++) {
            for (int y = 64; y <= 65; y++) low.solid(x, y, z);
            for (int y = 64; y <= 67; y++) high.solid(x, y, z);
        }

        Result result = GridPathfinder.find(low, new Pos(0, 66, 0), Goal.standAt(new Pos(2, 64, 0)), 1000);

        assertEquals(Status.FOUND, result.status);
        assertEquals(new Pos(1, 64, 0), result.path.get(0));
        assertEquals(
            Status.NO_PATH,
            GridPathfinder.find(high, new Pos(0, 68, 0), Goal.standAt(new Pos(2, 64, 0)), 1000).status);
    }

    @Test
    void swimsAcrossDeepWaterAtTheSurface() {
        // A trench four blocks deep and three wide, filled with water to the brim.
        World world = new World();
        for (int x = 1; x <= 3; x++) for (int z = -3; z <= 3; z++) for (int y = 60; y <= 63; y++) world.water(x, y, z);

        Result result = GridPathfinder.find(world, new Pos(0, 64, 0), Goal.standAt(new Pos(4, 64, 0)), 1000);

        assertEquals(Status.FOUND, result.status);
        // The surface is water too, so the swimmer keeps its head above it at y=63.
        for (Pos p : result.path) assertTrue(p.y >= 63, "dived to " + p);
        assertEquals(new Pos(4, 64, 0), last(result.path));
    }

    private static Pos last(List<Pos> path) {
        return path.get(path.size() - 1);
    }
}
