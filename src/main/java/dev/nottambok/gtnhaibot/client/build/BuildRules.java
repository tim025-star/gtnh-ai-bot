package dev.nottambok.gtnhaibot.client.build;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;

/** What a build may do and in which order, apart from the world so it can be tested. */
final class BuildRules {

    /** How a placement's place in the world looks. */
    enum State {
        /** Nothing is there yet, so the bot may put the block or cover in. */
        EMPTY,
        /** The planned block or cover is there. */
        BUILT,
        /** Something else is there, which the bot never removes. */
        BLOCKED
    }

    interface Site {

        State stateOf(Placement placement);
    }

    /** One thing to do: put a placement in, or connect a generator that is already in to the cables beside it. */
    static final class Step {

        final Placement placement;
        final boolean connectsGenerator;
        /** Steps of a stage start only once every step of the stages before it is done. */
        final int stage;

        private Step(Placement placement, boolean connectsGenerator, int stage) {
            this.placement = placement;
            this.connectsGenerator = connectsGenerator;
            this.stage = stage;
        }
    }

    private static final int CONSUMERS = 0, GENERATORS = 1, GENERATOR_COVERS = 2, CONNECTIONS = 3;

    private BuildRules() {}

    static Pos at(Placement placement) {
        return new Pos(placement.x, placement.y, placement.z);
    }

    static Pos beside(Pos at, int side) {
        return new Pos(
            at.x + (side == 5 ? 1 : side == 4 ? -1 : 0),
            at.y + (side == 1 ? 1 : side == 0 ? -1 : 0),
            at.z + (side == 3 ? 1 : side == 2 ? -1 : 0));
    }

    /**
     * The plan's order, except that generators come after everything else and are connected to their cables last of
     * all, so nothing is powered before the whole network is there to be checked.
     */
    static List<Step> steps(List<Placement> placements, Predicate<Placement> isGenerator) {
        Set<Pos> generators = new HashSet<Pos>();
        for (Placement placement : placements)
            if (placement.kind != Placement.Kind.COVER && isGenerator.test(placement)) generators.add(at(placement));
        List<List<Step>> stages = new ArrayList<List<Step>>();
        for (int stage = 0; stage <= CONNECTIONS; stage++) stages.add(new ArrayList<Step>());
        for (Placement placement : placements) {
            boolean cover = placement.kind == Placement.Kind.COVER;
            int stage = !generators.contains(at(placement)) ? CONSUMERS : cover ? GENERATOR_COVERS : GENERATORS;
            stages.get(stage)
                .add(new Step(placement, false, stage));
            if (stage == GENERATORS) stages.get(CONNECTIONS)
                .add(new Step(placement, true, CONNECTIONS));
        }
        List<Step> steps = new ArrayList<Step>();
        for (List<Step> stage : stages) steps.addAll(stage);
        return steps;
    }

    /**
     * The first step not done that can be done now, or null. One that cannot yet, such as a block with nothing beside
     * it to place it against, waits for later ones of its stage but never for a later stage.
     */
    static Step next(List<Step> steps, Set<Step> done, Predicate<Step> possible) {
        int stage = -1;
        for (Step step : steps) {
            if (done.contains(step)) continue;
            if (stage < 0) stage = step.stage;
            if (step.stage != stage) return null;
            if (possible.test(step)) return step;
        }
        return null;
    }

    /** Why the plan cannot be built whatever the world looks like, or null. */
    static String contradiction(BuildPlan plan) {
        Set<Pos> blocks = new HashSet<Pos>();
        for (Placement placement : plan.placements) {
            if (placement.item.getDamage() == StackKey.WILDCARD_DAMAGE)
                return "it names no exact item for " + at(placement) + ": " + placement.item.getItemId();
            if (!plan.contains(placement.x, placement.y, placement.z) || placement.y < 0 || placement.y > 255)
                return "it places " + placement.item + " outside its area at " + at(placement);
            if (placement.kind != Placement.Kind.COVER && !blocks.add(at(placement)))
                return "it places two blocks at " + at(placement);
        }
        Set<String> covers = new HashSet<String>();
        for (Placement placement : plan.placements) {
            if (placement.kind != Placement.Kind.COVER) continue;
            if (placement.side < 0 || placement.side > 5 || !blocks.contains(at(placement)))
                return "its cover " + placement.item + " at " + at(placement) + " is on no side of a planned block";
            if (!covers.add(at(placement) + " " + placement.side))
                return "it puts two covers on one side of " + at(placement);
        }
        return null;
    }

    /**
     * How the plan's area differs from what it was laid out on, or null: a floor of full blocks, a roof where it can
     * rain, and inside nothing but air and the blocks the bot has placed for the plan.
     */
    static String changed(BuildPlan plan, SiteFinder.BlockGrid grid, Set<Pos> placed) {
        for (int x = plan.minX; x <= plan.maxX; x++) for (int z = plan.minZ; z <= plan.maxZ; z++) {
            if (!grid.isFloor(x, plan.minY - 1, z))
                return "the floor at " + new Pos(x, plan.minY - 1, z) + " is no longer a plain full block";
            if (!grid.isDry(x, plan.maxY, z)) return "there is no roof above " + new Pos(x, plan.maxY, z)
                + ", and GregTech machines explode when rain reaches them";
            for (int y = plan.minY; y <= plan.maxY; y++) {
                Pos at = new Pos(x, y, z);
                if (!grid.isAir(x, y, z) && !placed.contains(at))
                    return "there is a block at " + at + " that the bot did not place";
            }
        }
        return null;
    }

    /** The placements still to put in: those built already are never placed again. */
    static List<Placement> remaining(BuildPlan plan, Site site) {
        List<Placement> remaining = new ArrayList<Placement>();
        for (Placement placement : plan.placements)
            if (site.stateOf(placement) == State.EMPTY) remaining.add(placement);
        return remaining;
    }

    /** The placements whose place holds something else, so that the plan no longer fits. */
    static List<Placement> blocked(BuildPlan plan, Site site) {
        List<Placement> blocked = new ArrayList<Placement>();
        for (Placement placement : plan.placements)
            if (site.stateOf(placement) == State.BLOCKED) blocked.add(placement);
        return blocked;
    }

    /** How many of each item the placements need beyond what there is. */
    static Map<StackKey, Integer> missing(List<Placement> placements, ToIntFunction<StackKey> available) {
        Map<StackKey, Integer> needed = new LinkedHashMap<StackKey, Integer>();
        for (Placement placement : placements) {
            Integer count = needed.get(placement.item);
            needed.put(placement.item, Integer.valueOf(count == null ? 1 : count.intValue() + 1));
        }
        Map<StackKey, Integer> missing = new LinkedHashMap<StackKey, Integer>();
        for (Map.Entry<StackKey, Integer> need : needed.entrySet()) {
            int count = need.getValue()
                .intValue() - available.applyAsInt(need.getKey());
            if (count > 0) missing.put(need.getKey(), Integer.valueOf(count));
        }
        return missing;
    }
}
