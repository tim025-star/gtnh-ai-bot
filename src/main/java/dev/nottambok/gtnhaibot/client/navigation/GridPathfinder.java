package dev.nottambok.gtnhaibot.client.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Grid A* over positions a player can stand in (the feet and head cells are passable and the cell below is solid
 * ground, or the feet cell holds a low floor such as a lily pad), hold on to a ladder in, or swim in. Moves are
 * cardinal
 * steps that stay level, climb one block, or drop up to three blocks, and climbs or swims straight up or down. Closed
 * doors, fence gates and trapdoors are crossed at an extra cost, since the walker opens them, and so is water, more so
 * with the head under it. Paths only end where the player stands.
 */
public final class GridPathfinder {

    /** Eye height above the feet of a standing player. */
    public static final double EYE_HEIGHT = 1.62D;
    /** Squared reach from the eyes to a block centre; vanilla survival reach is 4.5 blocks. */
    public static final double REACH_SQ = 4.5D * 4.5D;

    private static final int[][] DIRECTIONS = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
    /** Deepest drop taken without a ladder; three blocks is the most a player falls without damage. */
    private static final int MAX_DROP = 3;

    public interface Terrain {

        /** True when a player can occupy the cell (air, plants, open doors). */
        boolean isPassable(int x, int y, int z);

        /** True when the cell can carry a player standing in the cell above it. */
        boolean isFloor(int x, int y, int z);

        /**
         * True when a player overlapping the cell is hurt or held by it (thorns, fire, cobwebs, sinking mud). Paths
         * cross such cells only to save a long detour and never stop in them.
         */
        default boolean isHazard(int x, int y, int z) {
            return false;
        }

        /** True when a player whose feet are in the cell holds on to it and can climb (ladders, vines). */
        default boolean isClimbable(int x, int y, int z) {
            return false;
        }

        /** True when the cell holds water, which a player swims through in any direction. */
        default boolean isWater(int x, int y, int z) {
            return false;
        }

        /** True when the cell holds a closed door, fence gate or trapdoor the player can open by hand. */
        default boolean isOpenable(int x, int y, int z) {
            return false;
        }

        /** True when a passable cell has a low collision box (lily pad, carpet, snow layer) the player stands in. */
        default boolean isLowFloor(int x, int y, int z) {
            return false;
        }
    }

    public enum Status {
        ARRIVED,
        FOUND,
        /** The node budget ran out; the path leads to the explored position closest to the goal. */
        PARTIAL,
        NO_PATH,
        /** The node budget ran out without finding any position closer to the goal than the start. */
        SEARCH_LIMIT,
        BLOCKED_START,
        INVALID_GOAL
    }

    public static final class Pos {

        public final int x, y, z;

        public Pos(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Pos)) return false;
            Pos p = (Pos) o;
            return x == p.x && y == p.y && z == p.z;
        }

        @Override
        public int hashCode() {
            return (x * 31 + y) * 31 + z;
        }

        @Override
        public String toString() {
            return x + "," + y + "," + z;
        }
    }

    /** A step between two adjacent path positions, used to keep a search off a move that failed in the world. */
    public static final class Move {

        public final Pos from, to;

        public Move(Pos from, Pos to) {
            this.from = from;
            this.to = to;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Move)) return false;
            Move m = (Move) o;
            return from.equals(m.from) && to.equals(m.to);
        }

        @Override
        public int hashCode() {
            return from.hashCode() * 31 + to.hashCode();
        }
    }

    /** A navigation destination; {@link #isSatisfiedBy} decides when a stand position completes the move. */
    public abstract static class Goal {

        abstract boolean isSatisfiedBy(Pos stand);

        abstract int estimate(Pos from);

        /** The position the goal is centred on, for reporting. */
        abstract Pos target();

        /** An exact stand position was asked for, so no other stand position will do. */
        boolean isExact() {
            return false;
        }

        /** An exact stand position was asked for, so it is accepted even when hazardous. */
        boolean allowsHazard() {
            return isExact();
        }

        /** Resolves goal coordinates against the terrain, or returns null when the goal can never be satisfied. */
        Goal resolve(Terrain terrain) {
            return this;
        }

        /** Stand exactly at a position. The requested height may be off by up to two blocks. */
        public static Goal standAt(Pos target) {
            return new StandGoal(target, 0);
        }

        /** Stand within a horizontal radius of a position, at most one block above or below it. */
        public static Goal near(Pos target, int radius) {
            return new StandGoal(target, radius);
        }

        /**
         * Stand where the player can reach a block. {@code forbidden} is a cell the player must not occupy, such as
         * the cell a placed block will fill; it may be null.
         */
        public static Goal interact(Pos target, Pos forbidden) {
            return interactOutside(
                target,
                forbidden == null ? Collections.<Pos>emptySet() : Collections.singleton(forbidden));
        }

        /** As {@link #interact}, for several cells the player must not occupy. */
        public static Goal interactOutside(Pos target, Set<Pos> forbidden) {
            return new InteractionGoal(target, forbidden);
        }
    }

    public static final class Result {

        public final Status status;
        /** Remaining nodes after the start position, in walking order. */
        public final List<Pos> path;
        /** The explored position the goal estimate rated closest, or null when no search ran. */
        public final Pos closest;
        /** Positions expanded by the search. */
        public final int explored;

        Result(Status status, List<Pos> path, Pos closest, int explored) {
            this.status = status;
            this.path = path;
            this.closest = closest;
            this.explored = explored;
        }

        private static Result of(Status status) {
            return new Result(status, Collections.<Pos>emptyList(), null, 0);
        }
    }

    /** How far below an open-air target to look for the ground. */
    private static final int MAX_GROUND_SEARCH = 32;
    /** Extra path cost of standing in a hazard, so any detour shorter than this is taken instead. */
    private static final int HAZARD_COST = 16;
    /** Extra path cost of each closed door, gate or trapdoor cell, which takes the walker a few ticks to open. */
    private static final int OPEN_COST = 4;
    /** Extra path cost of a position in water, which is slower to cross and dark to see in. */
    private static final int WATER_COST = 1;
    /** Further cost of a position with the head under water, where the player holds its breath. */
    private static final int SUBMERGED_COST = 4;

    private GridPathfinder() {}

    public static boolean canStand(Terrain terrain, Pos p) {
        return terrain.isPassable(p.x, p.y, p.z) && terrain.isPassable(p.x, p.y + 1, p.z)
            && (terrain.isFloor(p.x, p.y - 1, p.z) || terrain.isLowFloor(p.x, p.y, p.z));
    }

    /**
     * The player's feet are on a ladder or vine, or in water, with room for its head, so it hangs or swims there and
     * can climb.
     */
    public static boolean canHold(Terrain terrain, Pos p) {
        return (terrain.isClimbable(p.x, p.y, p.z) || terrain.isWater(p.x, p.y, p.z))
            && terrain.isPassable(p.x, p.y, p.z)
            && terrain.isPassable(p.x, p.y + 1, p.z);
    }

    private static boolean canOccupy(Terrain terrain, Pos p) {
        return canStand(terrain, p) || canHold(terrain, p);
    }

    /**
     * Finds the closest stand position at or near a requested height, preferring the requested cell. A target in open
     * air resolves to the ground below it, where the player would land.
     */
    public static Pos normalizeStand(Terrain terrain, Pos requested) {
        int[] offsets = { 0, 1, -1, 2, -2 };
        for (int i = 0; i < offsets.length; i++) {
            Pos candidate = new Pos(requested.x, requested.y + offsets[i], requested.z);
            if (canStand(terrain, candidate)) return candidate;
        }
        for (int y = requested.y; y >= requested.y - MAX_GROUND_SEARCH
            && terrain.isPassable(requested.x, y, requested.z); y--) {
            Pos candidate = new Pos(requested.x, y, requested.z);
            if (canStand(terrain, candidate)) return candidate;
        }
        return null;
    }

    public static boolean isSatisfied(Terrain terrain, Pos stand, Goal goal) {
        Goal resolved = goal.resolve(terrain);
        return resolved != null && accepts(terrain, resolved, stand);
    }

    private static boolean accepts(Terrain terrain, Goal goal, Pos stand) {
        return goal.isSatisfiedBy(stand) && canStand(terrain, stand)
            && (goal.allowsHazard() || !inHazard(terrain, stand));
    }

    /** The feet and head cells, and the floor in case the player sinks into it. */
    private static boolean inHazard(Terrain terrain, Pos p) {
        return terrain.isHazard(p.x, p.y, p.z) || terrain.isHazard(p.x, p.y + 1, p.z)
            || terrain.isHazard(p.x, p.y - 1, p.z);
    }

    public static Result find(Terrain terrain, Pos start, Goal goal, int maxNodes) {
        return search(terrain, start, goal, Collections.<Move>emptySet(), Collections.<Pos>emptySet(), maxNodes)
            .advance(Integer.MAX_VALUE);
    }

    /**
     * Starts a search that {@link Search#advance} runs a slice at a time. It never takes a move in
     * {@code blockedMoves} and never ends at a position in {@code rejectedStands}.
     */
    public static Search search(Terrain terrain, Pos start, Goal goal, Set<Move> blockedMoves, Set<Pos> rejectedStands,
        int maxNodes) {
        return new Search(terrain, start, goal, blockedMoves, rejectedStands, maxNodes);
    }

    /** One A* search whose open and closed sets persist between calls, so it can be spread over several ticks. */
    public static final class Search {

        private final SearchTerrain terrain;
        private final Goal goal;
        private final Set<Move> blockedMoves;
        private final Set<Pos> rejectedStands;
        private final int maxNodes;
        private final PriorityQueue<Node> open = new PriorityQueue<Node>(64, new Comparator<Node>() {

            @Override
            public int compare(Node a, Node b) {
                return a.f != b.f ? a.f - b.f : a.h - b.h;
            }
        });
        private final Map<Pos, Node> nodes = new HashMap<Pos, Node>();
        private final Set<Pos> closed = new HashSet<Pos>();
        private Node first, best;
        private int expanded;
        private Result result;

        private Search(Terrain terrain, Pos start, Goal goal, Set<Move> blockedMoves, Set<Pos> rejectedStands,
            int maxNodes) {
            this.terrain = new SearchTerrain(terrain);
            this.goal = goal.resolve(terrain);
            this.blockedMoves = new HashSet<Move>(blockedMoves);
            this.rejectedStands = new HashSet<Pos>(rejectedStands);
            this.maxNodes = maxNodes;
            if (this.goal == null) result = Result.of(Status.INVALID_GOAL);
            else if (!canOccupy(this.terrain, start)) result = Result.of(Status.BLOCKED_START);
            else if (acceptable(start)) result = Result.of(Status.ARRIVED);
            else {
                first = new Node(start, null, 0, this.goal.estimate(start));
                best = first;
                open.add(first);
                nodes.put(start, first);
            }
        }

        /** Expands up to {@code budget} more positions; returns the result, or null while the search continues. */
        public Result advance(int budget) {
            for (int i = 0; result == null && i < budget; i++) {
                Node current = open.poll();
                if (current == null) {
                    result = finish(Status.NO_PATH, null);
                    break;
                }
                if (!closed.add(current.pos)) continue;
                if (acceptable(current.pos)) {
                    result = finish(Status.FOUND, current);
                    break;
                }
                if (current.h < best.h || current.h == best.h && current.g < best.g) best = current;
                if (++expanded > maxNodes) {
                    result = best == first ? finish(Status.SEARCH_LIMIT, null) : finish(Status.PARTIAL, best);
                    break;
                }
                expand(current);
            }
            return result;
        }

        private boolean acceptable(Pos stand) {
            return accepts(terrain, goal, stand) && !rejectedStands.contains(stand);
        }

        private Result finish(Status status, Node end) {
            return new Result(status, end == null ? Collections.<Pos>emptyList() : build(end), best.pos, expanded);
        }

        private void expand(Node current) {
            Pos p = current.pos;
            for (int d = 0; d < DIRECTIONS.length; d++) {
                // -1 steps up a block, 0 stays level, and positive values drop.
                for (int drop = -1; drop <= MAX_DROP; drop++) {
                    Pos next = new Pos(p.x + DIRECTIONS[d][0], p.y - drop, p.z + DIRECTIONS[d][1]);
                    if (canMove(p, next)) consider(current, next, drop == 0 ? 1 : drop <= 1 ? 2 : 2 + drop);
                }
            }
            Pos up = new Pos(p.x, p.y + 1, p.z);
            if (canHold(terrain, p) && canOccupy(terrain, up)) consider(current, up, 2);
            Pos down = new Pos(p.x, p.y - 1, p.z);
            if (canHold(terrain, down) || canHold(terrain, p) && canStand(terrain, down)) consider(current, down, 2);
        }

        private boolean canMove(Pos from, Pos to) {
            if (!canOccupy(terrain, to)) return false;
            // Climbing needs headroom above the start; dropping needs a clear column above the destination.
            if (to.y > from.y) return terrain.isPassable(from.x, from.y + 2, from.z);
            for (int y = to.y + 2; y <= from.y + 1; y++) if (!terrain.isClear(to.x, y, to.z)) return false;
            return true;
        }

        private void consider(Node current, Pos next, int cost) {
            if (closed.contains(next)) return;
            if (!blockedMoves.isEmpty() && blockedMoves.contains(new Move(current.pos, next))) return;
            int g = current.g + cost
                + (inHazard(terrain, next) ? HAZARD_COST : 0)
                + (terrain.isWater(next.x, next.y, next.z) ? WATER_COST : 0)
                + (terrain.isWater(next.x, next.y + 1, next.z) ? SUBMERGED_COST : 0)
                + (terrain.isOpenable(next.x, next.y, next.z) ? OPEN_COST : 0)
                + (terrain.isOpenable(next.x, next.y + 1, next.z) ? OPEN_COST : 0);
            Node seen = nodes.get(next);
            if (seen != null && seen.g <= g) return;
            Node node = new Node(next, current, g, goal.estimate(next));
            nodes.put(next, node);
            open.add(node);
        }
    }

    /**
     * Terrain answers memoised for one search. A closed door, gate or trapdoor counts as passable because the walker
     * opens it; {@link #isClear} reports only what is passable now.
     */
    private static final class SearchTerrain implements Terrain {

        private static final int PASSABLE = 1, OPENABLE = 2, FLOOR = 4, LOW_FLOOR = 8, HAZARD = 16, CLIMBABLE = 32,
            WATER = 64;
        /** Shift from an answer bit to the bit recording that it was asked. */
        private static final int ASKED = 7;

        private final Terrain world;
        private final Map<Pos, Integer> answers = new HashMap<Pos, Integer>();

        private SearchTerrain(Terrain world) {
            this.world = world;
        }

        private boolean ask(int x, int y, int z, int flag) {
            Pos key = new Pos(x, y, z);
            Integer known = answers.get(key);
            int bits = known == null ? 0 : known.intValue();
            if ((bits & (flag << ASKED)) == 0) {
                bits |= (flag << ASKED) | (query(x, y, z, flag) ? flag : 0);
                answers.put(key, Integer.valueOf(bits));
            }
            return (bits & flag) != 0;
        }

        private boolean query(int x, int y, int z, int flag) {
            switch (flag) {
                case PASSABLE:
                    return world.isPassable(x, y, z);
                case OPENABLE:
                    return world.isOpenable(x, y, z);
                case FLOOR:
                    return world.isFloor(x, y, z);
                case LOW_FLOOR:
                    return world.isLowFloor(x, y, z);
                case HAZARD:
                    return world.isHazard(x, y, z);
                case WATER:
                    return world.isWater(x, y, z);
                default:
                    return world.isClimbable(x, y, z);
            }
        }

        boolean isClear(int x, int y, int z) {
            return ask(x, y, z, PASSABLE);
        }

        @Override
        public boolean isPassable(int x, int y, int z) {
            return ask(x, y, z, PASSABLE) || ask(x, y, z, OPENABLE);
        }

        @Override
        public boolean isFloor(int x, int y, int z) {
            return ask(x, y, z, FLOOR);
        }

        @Override
        public boolean isHazard(int x, int y, int z) {
            return ask(x, y, z, HAZARD);
        }

        @Override
        public boolean isClimbable(int x, int y, int z) {
            return ask(x, y, z, CLIMBABLE);
        }

        @Override
        public boolean isWater(int x, int y, int z) {
            return ask(x, y, z, WATER);
        }

        @Override
        public boolean isOpenable(int x, int y, int z) {
            return ask(x, y, z, OPENABLE);
        }

        @Override
        public boolean isLowFloor(int x, int y, int z) {
            return ask(x, y, z, LOW_FLOOR);
        }
    }

    private static List<Pos> build(Node end) {
        List<Pos> path = new ArrayList<Pos>();
        for (Node node = end; node.parent != null; node = node.parent) path.add(node.pos);
        Collections.reverse(path);
        return path;
    }

    private static int manhattan(Pos a, Pos b) {
        return Math.abs(a.x - b.x) + Math.abs(a.y - b.y) + Math.abs(a.z - b.z);
    }

    private static final class StandGoal extends Goal {

        private final Pos target;
        private final int radius;

        private StandGoal(Pos target, int radius) {
            this.target = target;
            this.radius = radius;
        }

        @Override
        Pos target() {
            return target;
        }

        @Override
        boolean isExact() {
            return radius == 0;
        }

        @Override
        Goal resolve(Terrain terrain) {
            if (radius > 0) return this;
            Pos stand = normalizeStand(terrain, target);
            return stand == null ? null : new StandGoal(stand, 0);
        }

        @Override
        boolean isSatisfiedBy(Pos stand) {
            if (radius == 0) return stand.equals(target);
            int dx = stand.x - target.x;
            int dz = stand.z - target.z;
            return dx * dx + dz * dz <= radius * radius && Math.abs(stand.y - target.y) <= 1;
        }

        @Override
        int estimate(Pos from) {
            return Math.max(0, manhattan(from, target) - radius);
        }
    }

    private static final class InteractionGoal extends Goal {

        private final Pos target;
        private final Set<Pos> forbidden;

        private InteractionGoal(Pos target, Set<Pos> forbidden) {
            this.target = target;
            this.forbidden = forbidden;
        }

        @Override
        Pos target() {
            return target;
        }

        @Override
        boolean isSatisfiedBy(Pos stand) {
            if (forbidden.contains(stand) || forbidden.contains(new Pos(stand.x, stand.y + 1, stand.z))) return false;
            return eyeDistanceSq(stand, target) <= REACH_SQ;
        }

        @Override
        int estimate(Pos from) {
            return Math.max(0, manhattan(from, target) - 4);
        }
    }

    public static double eyeDistanceSq(Pos stand, Pos block) {
        double dx = stand.x + 0.5D - (block.x + 0.5D);
        double dy = stand.y + EYE_HEIGHT - (block.y + 0.5D);
        double dz = stand.z + 0.5D - (block.z + 0.5D);
        return dx * dx + dy * dy + dz * dz;
    }

    private static final class Node {

        private final Pos pos;
        private final Node parent;
        private final int g, h, f;

        private Node(Pos pos, Node parent, int g, int h) {
            this.pos = pos;
            this.parent = parent;
            this.g = g;
            this.h = h;
            this.f = g + h;
        }
    }
}
