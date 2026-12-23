package dev.nottambok.gtnhaibot.client.crafting;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CraftPlanner {

    /** Ticks a vanilla furnace takes per item. */
    public static final int SMELT_TICKS = 200;

    private static final StackKey ANY_FUEL = new StackKey("minecraft:coal", StackKey.WILDCARD_DAMAGE, "");
    /** Most items the cost estimate explores; a pump's whole tree in GT New Horizons is a few thousand. */
    private static final int MAX_ESTIMATED_ITEMS = 50000;
    private static final double UNREACHABLE = Double.POSITIVE_INFINITY;
    /** Score per item a recipe needs that nothing can supply, so doomed recipes rank by how much they lack. */
    private static final double MISSING = 1.0E9D;
    /** Cost of a machine recipe no reachable machine runs: only a greedy plan with no other route takes it. */
    private static final double MACHINE_GAP = 1.0E4D;
    /**
     * Cost of relying on a chanced output: a route that may fall short ranks after every sure route the stock can
     * supply, yet before one that lacks something.
     */
    private static final double CHANCED = 1.0E6D;
    /** Fuel cost of one smelt when no fuel is known. */
    private static final double UNKNOWN_FUEL = 0.25D;
    private static final int MAX_REPORTED_DEBTS = 5;
    /** Multiblocks a failure names when none of a recipe map's can run the recipe. */
    private static final int MAX_NAMED_MULTIBLOCKS = 2;

    /** What the bot can work with besides its stock: furnace fuels and the machines it can reach. */
    public static final class Context {

        private final List<Fuel> fuels;
        private final Map<String, Long> machineVoltage;
        private final Map<String, Long> cleanroomVoltage;
        private final Set<String> fluidSources;
        private final boolean hazardProof;
        /** By recipe map. */
        private final Map<String, List<MultiblockCapability>> multiblocks = new HashMap<String, List<MultiblockCapability>>();

        /**
         * @param machineVoltage for each recipe map a reachable machine runs, the highest EU/t such a machine accepts
         */
        public Context(List<Fuel> fuels, Map<String, Long> machineVoltage) {
            this(fuels, machineVoltage, Collections.<String>emptySet());
        }

        /** @param fluidSources fluids a reachable tank or sink fills empty containers with */
        public Context(List<Fuel> fuels, Map<String, Long> machineVoltage, Set<String> fluidSources) {
            this(fuels, machineVoltage, fluidSources, false);
        }

        /**
         * @param hazardProof whether the player wears what protects from carrying hot and radioactive items, so recipes
         *                    that mean carrying them may run
         */
        public Context(List<Fuel> fuels, Map<String, Long> machineVoltage, Set<String> fluidSources,
            boolean hazardProof) {
            this(
                fuels,
                machineVoltage,
                fluidSources,
                hazardProof,
                Collections.<String, Long>emptyMap(),
                Collections.<MultiblockCapability>emptyList());
        }

        /**
         * @param cleanroomVoltage like machineVoltage, for the machines inside a running cleanroom
         * @param multiblocks      the GregTech multiblocks the bot may load, with what each can run
         */
        public Context(List<Fuel> fuels, Map<String, Long> machineVoltage, Set<String> fluidSources,
            boolean hazardProof, Map<String, Long> cleanroomVoltage, List<MultiblockCapability> multiblocks) {
            this.fuels = fuels;
            this.machineVoltage = machineVoltage;
            this.fluidSources = fluidSources;
            this.hazardProof = hazardProof;
            this.cleanroomVoltage = cleanroomVoltage;
            for (MultiblockCapability multiblock : multiblocks) {
                List<MultiblockCapability> same = this.multiblocks.get(multiblock.getRecipeMap());
                if (same == null)
                    this.multiblocks.put(multiblock.getRecipeMap(), same = new ArrayList<MultiblockCapability>());
                same.add(multiblock);
            }
        }

        /** The multiblocks that run the recipe map. */
        private List<MultiblockCapability> multiblocks(String recipeMap) {
            List<MultiblockCapability> found = multiblocks.get(recipeMap);
            return found == null ? Collections.<MultiblockCapability>emptyList() : found;
        }
    }

    /** An item the stock holds that may be burnt in a furnace, and how long one burns. */
    public static final class Fuel {

        private final StackKey key;
        private final int burnTicks;

        public Fuel(StackKey key, int burnTicks) {
            if (burnTicks < 1) throw new IllegalArgumentException("burnTicks must be positive");
            this.key = key;
            this.burnTicks = burnTicks;
        }

        public StackKey getKey() {
            return key;
        }
    }

    private final RecipeCatalog recipes;
    private final int maxNodes;
    private final int maxDepth;
    private final long maxNanos;

    public CraftPlanner(RecipeCatalog recipes, int maxNodes, int maxDepth, long maxNanos) {
        this.recipes = recipes;
        this.maxNodes = maxNodes;
        this.maxDepth = maxDepth;
        this.maxNanos = maxNanos;
    }

    public CraftPlan plan(StackKey target, int count, ResourceLedger resources) {
        return plan(target, count, resources, Collections.<Fuel>emptyList());
    }

    /** Fuels are tried in the given order, so callers list the ones they would rather burn first. */
    public CraftPlan plan(StackKey target, int count, ResourceLedger resources, List<Fuel> fuels) {
        return plan(target, count, resources, new Context(fuels, Collections.<String, Long>emptyMap()));
    }

    /**
     * First estimates what one more of each item reachable from the target costs, then plans greedily: every item
     * takes its best-scored recipe against the stock its branch has left, and whatever cannot be obtained is recorded
     * as a debt and assumed. A plan without debts is the answer. Otherwise a backtracking search looks for another
     * route, and if it finds none the debts of the cheapest route name what the stock lacks.
     */
    public CraftPlan plan(StackKey target, int count, ResourceLedger resources, Context context) {
        Budget budget = new Budget(System.nanoTime() + maxNanos, resources, context);
        estimateCosts(target, budget);
        Search greedy = start(target, count, resources, budget, true);
        Failure failure = produce(target, count, greedy, new HashSet<String>(), 0);
        if (failure == null && greedy.debts.isEmpty())
            return CraftPlan.feasible(greedy.steps, greedy.ledger.getWithdrawals());
        if (failure == null) {
            Search search = start(target, count, resources, budget, false);
            failure = produce(target, count, search, new HashSet<String>(), 0);
            if (failure == null) return CraftPlan.feasible(search.steps, search.ledger.getWithdrawals());
        }
        String exhausted = "the planning budget ran out after " + budget.nodes + " recipe options";
        // The greedy pass turns every other failure into a debt, so without debts it ran out of budget.
        if (greedy.debts.isEmpty()) return CraftPlan.failed(failure.missing(), "no plan found: " + exhausted);
        String message = describe(greedy.debts, budget);
        if (failure.kind == Failure.Kind.BUDGET) message += " | no other route was found before " + exhausted;
        return CraftPlan.failed(greedy.debts.get(0).item, message);
    }

    private static Search start(StackKey target, int count, ResourceLedger resources, Budget budget, boolean greedy) {
        Search search = new Search(resources.copy(), budget, greedy);
        int inventoryShortage = count - search.ledger.countInventory(target);
        if (inventoryShortage > 0) search.ledger.moveFromChestToInventory(target, inventoryShortage);
        return search;
    }

    /** The debts grouped by item, in the order the greedy plan met them. */
    private static String describe(List<Debt> debts, Budget budget) {
        Map<StackKey, Debt> first = new LinkedHashMap<StackKey, Debt>();
        Map<StackKey, Integer> totals = new HashMap<StackKey, Integer>();
        for (Debt debt : debts) {
            if (!first.containsKey(debt.item)) first.put(debt.item, debt);
            Integer total = totals.get(debt.item);
            totals.put(debt.item, Integer.valueOf((total == null ? 0 : total.intValue()) + debt.shortage));
        }
        StringBuilder message = new StringBuilder();
        int shown = 0;
        for (Debt debt : first.values()) {
            if (shown == MAX_REPORTED_DEBTS) {
                message.append(" | and ")
                    .append(first.size() - shown)
                    .append(" more");
                break;
            }
            if (shown++ > 0) message.append(" | ");
            if (!debt.item.equals(ANY_FUEL)) message.append("missing ")
                .append(
                    Fluids.describe(
                        debt.item,
                        totals.get(debt.item)
                            .intValue()))
                .append(" (have ")
                .append(budget.have(debt.item))
                .append("); ");
            message.append(debt.reason);
        }
        return message.toString();
    }

    private Failure produce(StackKey target, int required, Search search, Set<String> visiting, int depth) {
        int shortage = required - search.ledger.count(target);
        if (shortage <= 0) return null;
        Budget budget = search.budget;
        if (!search.greedy) {
            Failure known = budget.knownFailure(target, shortage, search.ledger);
            if (known != null) return known;
            if (budget.makeCost(target) == UNREACHABLE) return unobtainable(target, search);
        }
        if (depth > maxDepth)
            return Failure.of(target, search.ledger, Failure.Kind.CONTEXTUAL, "dependency depth exceeded");
        if (!budget.visit()) return Failure.budget(target);
        String visitKey = target.canonical();
        if (!visiting.add(visitKey))
            return Failure.of(target, search.ledger, Failure.Kind.CONTEXTUAL, "its recipes form a cycle");
        Failure failure;
        try {
            failure = craft(target, shortage, search, visiting, depth);
        } finally {
            visiting.remove(visitKey);
        }
        if (failure == null || failure.kind == Failure.Kind.BUDGET) return failure;
        if (search.greedy) {
            search.debts.add(new Debt(target, shortage, failure.reason));
            search.ledger.addInventory(target, shortage);
            return null;
        }
        if (failure.kind == Failure.Kind.MISSING) budget.remember(target, shortage, failure);
        return failure;
    }

    /**
     * Tries the target's recipes best-scored first. The backtracking search skips recipes that lack something nothing
     * can supply; the greedy pass descends into the least lacking one so its debts name the raw material.
     */
    private Failure craft(StackKey target, int shortage, Search search, Set<String> visiting, int depth) {
        Budget budget = search.budget;
        List<Candidate> candidates = rank(target, shortage, search);
        Failure firstFailure = null;
        for (int i = 0; i < candidates.size(); i++) {
            Candidate candidate = candidates.get(i);
            if (!search.greedy && candidate.score >= MISSING) break;
            RecipeDefinition recipe = candidate.recipe;
            // Only the greedy pass ranks machine recipes no reachable machine runs, to name the gap.
            if (!runnable(recipe, budget))
                return Failure.of(target, search.ledger, Failure.Kind.MISSING, unrunnableReason(recipe, budget));
            if (!budget.visit()) return Failure.budget(target);
            Search branch = search.copy();
            Failure failure = satisfyRecipe(recipe, candidate.crafts, branch, visiting, depth + 1);
            Map<StackKey, Integer> fuel = new LinkedHashMap<StackKey, Integer>();
            if (failure == null && recipe.getStation() == RecipeStation.FURNACE) {
                failure = reserveFuel(candidate.crafts, branch, fuel);
                if (failure != null && search.greedy) {
                    branch.debts.add(new Debt(ANY_FUEL, candidate.crafts, failure.reason));
                    failure = null;
                }
            }
            if (failure == null) {
                branch.ledger.addInventory(recipe.getOutput(), recipe.expectedOutput(candidate.crafts));
                branch.steps.add(new CraftPlan.Step(recipe, candidate.crafts, fuel));
                search.replaceWith(branch);
                return null;
            }
            if (failure.kind == Failure.Kind.BUDGET) return failure;
            if (firstFailure == null) firstFailure = failure;
        }
        if (firstFailure != null) return firstFailure;
        if (!candidates.isEmpty() && candidates.get(0).lacking != null) return Failure
            .of(candidates.get(0).lacking.getAlternatives(), search.ledger, Failure.Kind.MISSING, "missing ingredient");
        return unobtainable(target, search);
    }

    /**
     * Why no recipe can make the item from the stock: none is loaded, none can run, or none has a route. Of the
     * recipes that cannot run, the one the player can most easily fix names the reason.
     */
    private Failure unobtainable(StackKey target, Search search) {
        String reason = "no loaded recipe makes it";
        int best = Integer.MAX_VALUE;
        for (RecipeDefinition recipe : recipes.find(target)) {
            if (runnable(recipe, search.budget)) return Failure
                .of(target, search.ledger, Failure.Kind.MISSING, "nothing in stock can be turned into it");
            int fix = !recipe.isExecutable() ? 2 : recipe.isHazardous() ? 0 : 1;
            if (fix < best) {
                best = fix;
                reason = unrunnableReason(recipe, search.budget);
            }
        }
        return Failure.of(target, search.ledger, Failure.Kind.MISSING, reason);
    }

    private static boolean runnable(RecipeDefinition recipe, Budget budget) {
        if (!recipe.isExecutable()) return false;
        // GTNH burns or irradiates whoever carries hot or radioactive items, such as molten cells.
        if (recipe.isHazardous() && !budget.context.hazardProof) return false;
        if (recipe.getStation() == RecipeStation.FLUID_SOURCE)
            return budget.context.fluidSources.contains(recipe.getStationId());
        MachineRecipe machine = recipe.getMachine();
        if (machine == null) return true;
        Long voltage = (machine.needsCleanroom() ? budget.context.cleanroomVoltage : budget.context.machineVoltage)
            .get(machine.getRecipeMap());
        if (machine.fitsBasicMachine() && voltage != null && voltage.longValue() >= machine.getEuPerTick()) return true;
        // The multiblock executor does not know whether a multiblock stands in a cleanroom.
        if (machine.needsCleanroom()) return false;
        for (MultiblockCapability multiblock : budget.context.multiblocks(machine.getRecipeMap()))
            if (multiblock.refusal(recipe) == null) return true;
        return false;
    }

    /** A machine recipe the bot could run if a machine of its map and voltage were reachable. */
    private static boolean machineGap(RecipeDefinition recipe, Budget budget) {
        return recipe.isExecutable() && recipe.getMachine() != null
            && recipe.getStation() == RecipeStation.GREGTECH
            && !runnable(recipe, budget);
    }

    private static String unrunnableReason(RecipeDefinition recipe, Budget budget) {
        MachineRecipe machine = recipe.getMachine();
        if (recipe.isExecutable() && recipe.isHazardous() && !budget.context.hazardProof)
            return "it means carrying an item that burns or irradiates its carrier, such as a"
                + " molten cell; a full hazmat suit allows it";
        if (recipe.isExecutable() && recipe.getStation() == RecipeStation.FLUID_SOURCE)
            return "no reachable tank or sink holds " + recipe.getStationId();
        if (machine == null || !recipe.isExecutable())
            return "the only recipes need special conditions, or need a station the bot cannot run, such as "
                + recipe.getStationId();
        // The multiblocks that could run the map name what keeps each from this recipe, such as cold coils.
        StringBuilder refusals = new StringBuilder();
        int named = 0;
        for (MultiblockCapability multiblock : machine.needsCleanroom() ? Collections.<MultiblockCapability>emptyList()
            : budget.context.multiblocks(machine.getRecipeMap())) {
            if (named == MAX_NAMED_MULTIBLOCKS) break;
            String refusal = multiblock.refusal(recipe);
            if (refusal == null) continue;
            refusals.append(named++ == 0 ? "the " : "; the ")
                .append(multiblock.getName())
                .append(' ')
                .append(refusal);
        }
        if (named > 0) return refusals.toString();
        return "no reachable " + machine.getRecipeMap()
            + (machine.fitsBasicMachine() ? " machine" : " multiblock")
            + (machine.needsCleanroom() ? " inside a running cleanroom" : "")
            + " accepting "
            + machine.getEuPerTick()
            + " EU/t";
    }

    /** The target's recipes the pass may take, best score first; equally good recipes keep the catalog's order. */
    private List<Candidate> rank(StackKey target, int amount, Search search) {
        List<Candidate> candidates = new ArrayList<Candidate>();
        for (RecipeDefinition recipe : recipes.find(target))
            if (runnable(recipe, search.budget) || search.greedy && machineGap(recipe, search.budget))
                candidates.add(score(recipe, amount, search));
        Collections.sort(candidates, new Comparator<Candidate>() {

            @Override
            public int compare(Candidate left, Candidate right) {
                return Double.compare(left.score, right.score);
            }
        });
        return candidates;
    }

    /**
     * What making the amount with the recipe costs against the branch's stock: its steps, plus for each ingredient the
     * stock it drains, dearer the larger the share of a stack it takes, and the cost of making the rest.
     */
    private static Candidate score(RecipeDefinition recipe, int amount, Search search) {
        Budget budget = search.budget;
        int crafts = recipe.craftsFor(amount);
        double score = crafts * budget.craftCost(recipe);
        if (recipe.getOutputChance() < RecipeDefinition.CERTAIN) score += CHANCED;
        IngredientRequirement lacking = null;
        // A machine gap is costed by its penalty alone; its ingredients were never explored.
        if (runnable(recipe, budget)) for (IngredientRequirement ingredient : budget.ingredients(recipe)) {
            int needed = ingredient.getCount() * (ingredient.isConsumed() ? crafts : 1);
            int have = search.ledger.count(ingredient.getAlternatives());
            int taken = Math.min(have, needed);
            if (taken > 0) score += taken * use(taken, have) * weight(ingredient);
            if (taken == needed) continue;
            double make = budget.cheapest(ingredient.getAlternatives());
            if (make == UNREACHABLE) {
                score += (needed - taken) * MISSING;
                if (lacking == null) lacking = ingredient;
            } else {
                score += (needed - taken) * make;
            }
        }
        return new Candidate(recipe, crafts, score, lacking);
    }

    /** Stock is costed per item; a millibucket of fluid weighs a fraction of one. */
    private static double weight(IngredientRequirement ingredient) {
        return Fluids.isFluid(
            ingredient.getAlternatives()
                .get(0)) ? 1.0D / Fluids.MILLIBUCKETS_PER_ITEM : 1.0D;
    }

    /**
     * Cost per item of taking count of a stocked item: draining a small stack is dear, dipping into a large one cheap.
     */
    private static double use(int count, int have) {
        return 0.02D + 0.5D * count / have;
    }

    /** Rough time one craft takes, travel included, so a quick hand craft beats a slow machine. */
    private static int stationTicks(RecipeDefinition recipe) {
        if (recipe.getMachine() != null) return 100 + recipe.getMachine()
            .getDurationTicks();
        if (recipe.getStation() == RecipeStation.FURNACE) return 100 + SMELT_TICKS;
        return recipe.getStation() == RecipeStation.PLAYER_2X2 ? 10 : 20;
    }

    /**
     * Discovers the items and recipes reachable from the target, then relaxes to a fixed point what making one more of
     * each costs, ignoring its own stock. Machine gaps get their penalty but their ingredients are not explored. Items
     * left unexplored when the budget runs short stay unreachable, which only makes the search more cautious.
     */
    private void estimateCosts(StackKey target, Budget budget) {
        long deadline = System.nanoTime() + maxNanos / 2;
        Map<StackKey, List<RecipeDefinition>> graph = new LinkedHashMap<StackKey, List<RecipeDefinition>>();
        ArrayDeque<StackKey> queue = new ArrayDeque<StackKey>();
        queue.add(target);
        while (!queue.isEmpty() && graph.size() < MAX_ESTIMATED_ITEMS && System.nanoTime() - deadline < 0L) {
            StackKey item = queue.poll();
            if (graph.containsKey(item)) continue;
            List<RecipeDefinition> usable = new ArrayList<RecipeDefinition>();
            for (RecipeDefinition recipe : recipes.find(item)) {
                if (runnable(recipe, budget)) {
                    for (IngredientRequirement ingredient : budget.ingredients(recipe))
                        for (StackKey alternative : ingredient.getAlternatives())
                            if (!graph.containsKey(alternative)) queue.add(alternative);
                } else if (!machineGap(recipe, budget)) continue;
                usable.add(recipe);
            }
            graph.put(item, usable);
        }
        // Leaves were discovered last, so relaxing in reverse settles most costs in one pass.
        List<Map.Entry<StackKey, List<RecipeDefinition>>> items = new ArrayList<Map.Entry<StackKey, List<RecipeDefinition>>>(
            graph.entrySet());
        Collections.reverse(items);
        boolean changed = true;
        while (changed && System.nanoTime() - deadline < 0L) {
            changed = false;
            for (Map.Entry<StackKey, List<RecipeDefinition>> item : items) {
                double best = budget.makeCost(item.getKey());
                for (RecipeDefinition recipe : item.getValue()) best = Math.min(best, makeCost(recipe, budget));
                if (best < budget.makeCost(item.getKey())) {
                    budget.makeCosts.put(item.getKey(), Double.valueOf(best));
                    changed = true;
                }
            }
        }
    }

    /** One more of the recipe's output: its step plus each ingredient's cheapest variant, per item made. */
    private static double makeCost(RecipeDefinition recipe, Budget budget) {
        double total = budget.craftCost(recipe);
        if (runnable(recipe, budget)) for (IngredientRequirement ingredient : budget.ingredients(recipe)) {
            double cheapest = UNREACHABLE;
            for (StackKey alternative : ingredient.getAlternatives())
                cheapest = Math.min(cheapest, budget.unit(alternative, weight(ingredient)));
            if (cheapest == UNREACHABLE) return UNREACHABLE;
            total += cheapest * ingredient.getCount();
        }
        return total * RecipeDefinition.CERTAIN / ((double) recipe.getOutputCount() * recipe.getOutputChance());
    }

    private Failure satisfyRecipe(RecipeDefinition recipe, int crafts, Search search, Set<String> visiting, int depth) {
        for (IngredientRequirement ingredient : search.budget.ingredients(recipe)) {
            int needed = ingredient.getCount() * (ingredient.isConsumed() ? crafts : 1);
            int available = search.ledger.count(ingredient.getAlternatives());
            if (available < needed) {
                Failure failure = produceAlternative(ingredient, needed - available, search, visiting, depth);
                if (failure != null) return failure;
            }
            if (ingredient.isConsumed()) {
                if (search.ledger.consume(ingredient.getAlternatives(), needed) < needed) return Failure.of(
                    ingredient.getAlternatives(),
                    search.ledger,
                    Failure.Kind.MISSING,
                    "resource reservation failed");
            } else if (search.ledger.retainInInventory(ingredient.getAlternatives(), needed) < needed) {
                return Failure.of(
                    ingredient.getAlternatives(),
                    search.ledger,
                    Failure.Kind.MISSING,
                    "reusable ingredient reservation failed");
            }
        }
        return null;
    }

    /** Reserves enough fuel for the smelts from the stock, in the caller's order of preference. */
    private Failure reserveFuel(int smelts, Search search, Map<StackKey, Integer> used) {
        int remaining = smelts * SMELT_TICKS;
        List<Fuel> fuels = search.budget.context.fuels;
        for (int i = 0; i < fuels.size() && remaining > 0; i++) {
            Fuel fuel = fuels.get(i);
            List<StackKey> key = Collections.singletonList(fuel.key);
            int wanted = Math.min((remaining + fuel.burnTicks - 1) / fuel.burnTicks, search.ledger.count(key));
            if (wanted <= 0) continue;
            int taken = search.ledger.consume(key, wanted);
            used.put(fuel.key, Integer.valueOf(taken));
            remaining -= taken * fuel.burnTicks;
        }
        return remaining <= 0 ? null
            : Failure
                .of(ANY_FUEL, search.ledger, Failure.Kind.MISSING, "not enough furnace fuel for " + smelts + " smelts");
    }

    /**
     * Makes the shortfall of an ore-dictionary ingredient (GTNH has over a hundred kinds of planks) from the variant
     * whose best recipe scores best against the branch's stock; the backtracking search skips doomed variants.
     */
    private Failure produceAlternative(IngredientRequirement ingredient, int shortage, Search search,
        Set<String> visiting, int depth) {
        final Map<StackKey, Double> scores = new HashMap<StackKey, Double>();
        List<StackKey> alternatives = new ArrayList<StackKey>();
        for (StackKey alternative : ingredient.getAlternatives()) {
            double score = UNREACHABLE;
            if (search.budget.makeCost(alternative) != UNREACHABLE) {
                List<Candidate> ranked = rank(alternative, shortage, search);
                if (!ranked.isEmpty()) score = ranked.get(0).score;
            }
            if (score >= MISSING && !search.greedy) continue;
            scores.put(alternative, Double.valueOf(score));
            alternatives.add(alternative);
        }
        Collections.sort(alternatives, new Comparator<StackKey>() {

            @Override
            public int compare(StackKey left, StackKey right) {
                return Double.compare(
                    scores.get(left)
                        .doubleValue(),
                    scores.get(right)
                        .doubleValue());
            }
        });
        Failure firstFailure = null;
        for (int i = 0; i < alternatives.size(); i++) {
            StackKey alternative = alternatives.get(i);
            Search branch = search.copy();
            Failure failure = produce(
                alternative,
                branch.ledger.count(alternative) + shortage,
                branch,
                visiting,
                depth);
            if (failure == null) {
                search.replaceWith(branch);
                return null;
            }
            if (failure.kind == Failure.Kind.BUDGET) return failure;
            if (firstFailure == null) firstFailure = failure;
        }
        return firstFailure != null ? firstFailure
            : Failure.of(ingredient.getAlternatives(), search.ledger, Failure.Kind.MISSING, "missing ingredient");
    }

    private static final class Search {

        private ResourceLedger ledger;
        private List<CraftPlan.Step> steps;
        /** What the greedy pass could not obtain and assumed; always empty when backtracking. */
        private List<Debt> debts;
        private final Budget budget;
        private final boolean greedy;

        private Search(ResourceLedger ledger, Budget budget, boolean greedy) {
            this(ledger, new ArrayList<CraftPlan.Step>(), new ArrayList<Debt>(), budget, greedy);
        }

        private Search(ResourceLedger ledger, List<CraftPlan.Step> steps, List<Debt> debts, Budget budget,
            boolean greedy) {
            this.ledger = ledger;
            this.steps = steps;
            this.debts = debts;
            this.budget = budget;
            this.greedy = greedy;
        }

        private Search copy() {
            return new Search(
                ledger.copy(),
                new ArrayList<CraftPlan.Step>(steps),
                new ArrayList<Debt>(debts),
                budget,
                greedy);
        }

        private void replaceWith(Search branch) {
            ledger = branch.ledger;
            steps = branch.steps;
            debts = branch.debts;
        }
    }

    private final class Budget {

        private final long deadline;
        private int nodes;

        /** The stock at the start of planning, which the cost estimate measures against. */
        private final ResourceLedger stock;
        private final Context context;
        private final double fuelCost;
        private final Map<StackKey, Double> makeCosts = new HashMap<StackKey, Double>();
        private final Map<StackKey, Integer> stocked = new HashMap<StackKey, Integer>();
        private final Map<RecipeDefinition, List<IngredientRequirement>> ingredients = new IdentityHashMap<RecipeDefinition, List<IngredientRequirement>>();
        /** For each item, the smallest shortfall the backtracking search failed to make for want of stock. */
        private final Map<StackKey, KnownFailure> failures = new HashMap<StackKey, KnownFailure>();

        private Budget(long deadline, ResourceLedger stock, Context context) {
            this.deadline = deadline;
            this.stock = stock;
            this.context = context;
            int bestBurn = 0;
            for (Fuel fuel : context.fuels) bestBurn = Math.max(bestBurn, fuel.burnTicks);
            fuelCost = bestBurn > 0 ? (double) SMELT_TICKS / bestBurn : UNKNOWN_FUEL;
        }

        private boolean available() {
            return nodes <= maxNodes && System.nanoTime() - deadline < 0L;
        }

        private boolean visit() {
            nodes++;
            return available();
        }

        private List<IngredientRequirement> ingredients(RecipeDefinition recipe) {
            List<IngredientRequirement> combined = ingredients.get(recipe);
            if (combined == null) {
                combined = recipe.getRequirements();
                ingredients.put(recipe, combined);
            }
            return combined;
        }

        private int have(StackKey item) {
            Integer have = stocked.get(item);
            if (have == null) {
                have = Integer.valueOf(stock.count(item));
                stocked.put(item, have);
            }
            return have.intValue();
        }

        /** What one more of the item costs, ignoring its own stock. */
        private double makeCost(StackKey item) {
            Double cost = makeCosts.get(item);
            return cost == null ? UNREACHABLE : cost.doubleValue();
        }

        /** What one of the item costs: taking it from stock, or making it if that is cheaper. */
        private double unit(StackKey item, double weight) {
            int have = have(item);
            return have > 0 ? Math.min(use(1, have) * weight, makeCost(item)) : makeCost(item);
        }

        private double cheapest(List<StackKey> alternatives) {
            double cheapest = UNREACHABLE;
            for (int i = 0; i < alternatives.size(); i++) cheapest = Math.min(cheapest, makeCost(alternatives.get(i)));
            return cheapest;
        }

        /** One craft's step: its station time, fuel for a smelt, and the penalty of a machine gap. */
        private double craftCost(RecipeDefinition recipe) {
            double cost = 1.0D + stationTicks(recipe) / 1000.0D;
            if (recipe.getStation() == RecipeStation.FURNACE) cost += fuelCost;
            return runnable(recipe, this) ? cost : cost + MACHINE_GAP;
        }

        /** A remembered failure stands while what it lacked has not become more plentiful in this branch. */
        private Failure knownFailure(StackKey item, int shortage, ResourceLedger ledger) {
            KnownFailure known = failures.get(item);
            if (known == null || shortage < known.shortage) return null;
            return ledger.count(known.failure.lacking) <= known.failure.available ? known.failure : null;
        }

        private void remember(StackKey item, int shortage, Failure failure) {
            KnownFailure known = failures.get(item);
            if (known == null || shortage < known.shortage) failures.put(item, new KnownFailure(shortage, failure));
        }
    }

    private static final class Candidate {

        private final RecipeDefinition recipe;
        private final int crafts;
        private final double score;
        /** The first ingredient that is short and that nothing can make, or null. */
        private final IngredientRequirement lacking;

        private Candidate(RecipeDefinition recipe, int crafts, double score, IngredientRequirement lacking) {
            this.recipe = recipe;
            this.crafts = crafts;
            this.score = score;
            this.lacking = lacking;
        }
    }

    private static final class Failure {

        private enum Kind {
            /** The stock lacks something; holds wherever there is no more of it. */
            MISSING,
            /** Depends on the path to the item, such as a cycle or the depth limit. */
            CONTEXTUAL,
            BUDGET
        }

        /** The ingredient variants that ran short, and how many the branch had of them. */
        private final List<StackKey> lacking;
        private final int available;
        private final Kind kind;
        private final String reason;

        private Failure(List<StackKey> lacking, int available, Kind kind, String reason) {
            this.lacking = lacking;
            this.available = available;
            this.kind = kind;
            this.reason = reason;
        }

        private static Failure of(List<StackKey> lacking, ResourceLedger ledger, Kind kind, String reason) {
            return new Failure(lacking, ledger.count(lacking), kind, reason);
        }

        private static Failure of(StackKey lacking, ResourceLedger ledger, Kind kind, String reason) {
            return of(Collections.singletonList(lacking), ledger, kind, reason);
        }

        private static Failure budget(StackKey item) {
            return new Failure(Collections.singletonList(item), 0, Kind.BUDGET, "planning budget exhausted");
        }

        private StackKey missing() {
            return lacking.get(0);
        }
    }

    private static final class KnownFailure {

        private final int shortage;
        private final Failure failure;

        private KnownFailure(int shortage, Failure failure) {
            this.shortage = shortage;
            this.failure = failure;
        }
    }

    /** What the greedy pass could not obtain, how many it lacked, and why. */
    private static final class Debt {

        private final StackKey item;
        private final int shortage;
        private final String reason;

        private Debt(StackKey item, int shortage, String reason) {
            this.item = item;
            this.shortage = shortage;
            this.reason = reason;
        }
    }
}
