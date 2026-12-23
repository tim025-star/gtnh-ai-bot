package dev.nottambok.gtnhaibot.client.line;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.nottambok.gtnhaibot.client.crafting.CraftPlanner;
import dev.nottambok.gtnhaibot.client.crafting.Fluids;
import dev.nottambok.gtnhaibot.client.crafting.IngredientRequirement;
import dev.nottambok.gtnhaibot.client.crafting.MachineRecipe;
import dev.nottambok.gtnhaibot.client.crafting.RecipeCatalog;
import dev.nottambok.gtnhaibot.client.crafting.RecipeDefinition;
import dev.nottambok.gtnhaibot.client.crafting.ResourceLedger;
import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.power.PowerPlanner;
import dev.nottambok.gtnhaibot.client.power.PowerTiers;

/**
 * Designs a production line that makes an item continuously: which recipe makes each item of the chain, which machines
 * run them and how many, what flows between them, and what the line draws from the base. It works in steady-state
 * rates per minute, never places or crafts anything, and knows only what it is given.
 *
 * <p>
 * Recipe choice ranks each recipe of an item by, in order: how many inputs nothing can supply (a line that cannot be
 * fed is no line), how many steps need crafting by hand or a plain furnace, how many rely on a chanced output, and how
 * many steps the chain takes. A branch stops at an input the base has a continuous source of, or enough stock for
 * {@link #STOCK_HOURS} hours of the line; an input without stock or a runnable recipe is missing. Stock that turns out
 * too short, with nothing to make more, is left out and the recipes are chosen again.
 */
public final class LinePlanner {

    /** Stock lasting this long at the line's rate is used as it is; shorter stock is made instead when it can be. */
    static final double STOCK_HOURS = 4.0D;
    /**
     * GregTech's electric furnace finds smelting recipes as it runs (FurnaceBackend.overwriteFindRecipe), so its recipe
     * map lists none: every smelt takes one input, 4 EU/t and 128 ticks there.
     */
    static final String ELECTRIC_FURNACE = "gt.recipe.furnace";
    static final int ELECTRIC_FURNACE_EU = 4;
    static final int ELECTRIC_FURNACE_TICKS = 128;
    /**
     * Amps of two standard energy hatches. GTNH counts a lone hatch as 1 A and otherwise adds up the hatches' 2 A each
     * (MTEMultiBlockBase.setProcessingLogicPower), so a second hatch takes a multiblock from 1 A to 4 A.
     */
    static final int TWO_HATCH_AMPS = 4;
    /** Deepest chain followed; GTNH's common intermediates are a handful of steps from raw materials. */
    private static final int MAX_DEPTH = 10;
    /** Most items whose recipes are compared per round; past it, an item counts as missing and the design says so. */
    private static final int MAX_ITEMS = 300;
    /** Recipes compared per item, best-looking first; meta-items have dozens, mostly recycling. */
    private static final int MAX_CANDIDATES = 6;
    /** Ore-dictionary variants considered per ingredient, the most plentiful first. */
    private static final int MAX_ALTERNATIVES = 4;
    /** Times recipes are chosen again without stock that ran short; each round only rules out more stock. */
    private static final int MAX_ROUNDS = 4;
    /** Bounds the whole design on the client thread. */
    private static final long MAX_NANOS = 300_000_000L;
    /** Recipes read between checks of the time limit; a common dust has thousands of recycling recipes. */
    private static final int DEADLINE_STRIDE = 64;
    /** No item in progress was cut short. */
    private static final int NO_CUT = Integer.MAX_VALUE;
    /** A depth or search limit cut the search short, so the result holds only where it was reached from. */
    private static final int LIMIT_CUT = -1;

    /** A GregTech machine the base already has. */
    public static final class Machine {

        public final String name;
        public final List<String> recipeMaps;
        /** Voltage tier of a single-block machine; unused for a multiblock, whose hatches set its power. */
        public final int tier;
        /** The most EU/t one recipe may draw on it. */
        public final long euPerTick;
        /** Coil heat in kelvin, or -1 without coils. */
        public final int heat;
        public final boolean multiblock;
        /** Whether a new line may take it: idle and not part of another line. */
        public final boolean free;
        public final String where;

        public Machine(String name, List<String> recipeMaps, int tier, long euPerTick, int heat, boolean multiblock,
            boolean free, String where) {
            this.name = name;
            this.recipeMaps = recipeMaps;
            this.tier = tier;
            this.euPerTick = euPerTick;
            this.heat = heat;
            this.multiblock = multiblock;
            this.free = free;
            this.where = where;
        }
    }

    /** What the base has: item stock, its fluids, and its machines. */
    public static final class Base {

        final ResourceLedger stock;
        final Map<String, PowerPlanner.Supply> fluids = new HashMap<String, PowerPlanner.Supply>();
        final List<Machine> machines;

        /** @param fluids the base's fluids, finite or continuous, as the power survey reports them */
        public Base(ResourceLedger stock, List<PowerPlanner.Supply> fluids, List<Machine> machines) {
            this.stock = stock;
            for (PowerPlanner.Supply supply : fluids) {
                PowerPlanner.Supply known = this.fluids.get(supply.fluid);
                this.fluids.put(supply.fluid, known == null ? supply : known.merge(supply));
            }
            this.machines = machines;
        }

        /** Items in stock, or millibuckets of a fluid. */
        long stock(StackKey key) {
            String fluid = Fluids.fluidOf(key);
            if (fluid == null) return stock.count(key);
            PowerPlanner.Supply supply = fluids.get(fluid);
            return supply == null ? 0L : Math.max(0L, supply.amount);
        }

        PowerPlanner.Supply continuous(StackKey key) {
            String fluid = Fluids.fluidOf(key);
            PowerPlanner.Supply supply = fluid == null ? null : fluids.get(fluid);
            return supply != null && supply.continuous ? supply : null;
        }
    }

    enum Station {
        /** A GregTech machine, the electric furnace included. */
        MACHINE,
        /** A plain furnace, when no electric furnace is in reach of the tier. */
        FURNACE,
        /** A crafting grid: autocrafting or a player. */
        CRAFTING
    }

    /** A machine kind that runs a recipe at a voltage tier, and how. */
    static final class Option {

        final MachineKind kind;
        /** The machine's tier, or a multiblock's energy hatches' tier. */
        final int tier;
        /** Energy hatches of a multiblock, 0 for a single block. */
        final int hatches;
        final Overclock.Run run;

        Option(MachineKind kind, int tier, int hatches, Overclock.Run run) {
            this.kind = kind;
            this.tier = tier;
            this.hatches = hatches;
            this.run = run;
        }
    }

    /** One ingredient per craft: any of the alternatives, in items or millibuckets. */
    static final class Input {

        final List<StackKey> alternatives;
        final double perCraft;

        Input(List<StackKey> alternatives, double perCraft) {
            this.alternatives = alternatives;
            this.perCraft = perCraft;
        }
    }

    /** A recipe as the line sees it: what one craft takes and makes of the item, and where it runs. */
    static final class Process {

        final RecipeDefinition recipe;
        final MachineRecipe machine;
        final Station station;
        final String recipeMap;
        final long euPerTick;
        final int ticks;
        final int heat;
        final boolean cleanroom;
        /** Of the item planned, per craft and net of what the craft takes back of it; chanced outputs at average. */
        final double yield;
        /** Of the item planned that one craft consumes, which the step feeds back from its own output. */
        final double selfUse;
        final boolean chanced;
        final List<Input> inputs;
        /** Items the machine keeps between crafts, such as molds and lenses. */
        final List<StackKey> kept;
        /** Machine kinds and tiers within the cap that run it, lowest tier first; empty unless a machine step. */
        final List<Option> options;

        Process(RecipeDefinition recipe, MachineRecipe machine, Station station, String recipeMap, long euPerTick,
            int ticks, double yield, double selfUse, boolean chanced, List<Input> inputs, List<StackKey> kept,
            List<Option> options) {
            this.recipe = recipe;
            this.machine = machine;
            this.station = station;
            this.recipeMap = recipeMap;
            this.euPerTick = euPerTick;
            this.ticks = ticks;
            this.heat = machine == null ? 0 : machine.getHeat();
            this.cleanroom = machine != null && machine.needsCleanroom();
            this.yield = yield;
            this.selfUse = selfUse;
            this.chanced = chanced;
            this.inputs = inputs;
            this.kept = kept;
            this.options = options;
        }

        int stationRank() {
            return station == Station.MACHINE ? 0 : station == Station.FURNACE ? 1 : 2;
        }

        /** EU one item takes at the cheapest machine; 0 off a machine. */
        double energyPerItem() {
            if (options.isEmpty()) return 0.0D;
            Overclock.Run run = options.get(0).run;
            return (double) run.euPerTick * run.durationTicks / run.parallel / yield;
        }
    }

    /** Lexicographic cost of a chain: missing inputs, then hand steps, then chanced steps, then steps. */
    static final class Score implements Comparable<Score> {

        static final Score ZERO = new Score(0, 0, 0, 0);
        static final Score MISSING = new Score(1, 0, 0, 0);

        final int missing, manual, chanced, steps;

        Score(int missing, int manual, int chanced, int steps) {
            this.missing = missing;
            this.manual = manual;
            this.chanced = chanced;
            this.steps = steps;
        }

        Score plus(Score other) {
            return new Score(
                missing + other.missing,
                manual + other.manual,
                chanced + other.chanced,
                steps + other.steps);
        }

        @Override
        public int compareTo(Score other) {
            if (missing != other.missing) return Integer.compare(missing, other.missing);
            if (manual != other.manual) return Integer.compare(manual, other.manual);
            if (chanced != other.chanced) return Integer.compare(chanced, other.chanced);
            return Integer.compare(steps, other.steps);
        }
    }

    /** The recipe chosen for an item, with the variant chosen for each of its inputs. */
    static final class Choice {

        final Process process;
        final List<StackKey> inputKeys;
        final Score score;

        Choice(Process process, List<StackKey> inputKeys, Score score) {
            this.process = process;
            this.inputKeys = inputKeys;
            this.score = score;
        }
    }

    private final RecipeCatalog recipes;
    private final Map<String, List<MachineKind>> kindsByMap = new HashMap<String, List<MachineKind>>();
    private final Base base;
    private int maxTier;
    private long deadline;
    private int explored;
    private boolean searchCut;
    /**
     * The shallowest stack position of an item still being chosen that the result being worked out relied on, or
     * {@link #LIMIT_CUT}, or {@link #NO_CUT}. A result that relied on an item further up the stack is only right from
     * there, so it is not remembered.
     */
    private int lowLink;
    /** Results that hold wherever the item is reached from. */
    private final Map<StackKey, Choice> chosen = new HashMap<StackKey, Choice>();
    /** Items being chosen, by stack position. */
    private final Map<StackKey, Integer> visiting = new HashMap<StackKey, Integer>();
    /** The choices of the items the line makes. */
    private final Map<StackKey, Choice> plan = new HashMap<StackKey, Choice>();
    /** Why an item has no runnable recipe, for the items found missing. */
    private final Map<StackKey, String> reasons = new HashMap<StackKey, String>();
    /** Stock found too short for the line with nothing to make more, which choosing recipes no longer counts on. */
    private final Set<StackKey> exhausted = new HashSet<StackKey>();

    public LinePlanner(RecipeCatalog recipes, List<MachineKind> kinds, Base base) {
        this.recipes = recipes;
        for (MachineKind kind : kinds) {
            List<MachineKind> same = kindsByMap.get(kind.recipeMap);
            if (same == null) kindsByMap.put(kind.recipeMap, same = new ArrayList<MachineKind>());
            same.add(kind);
        }
        this.base = base;
    }

    /**
     * A line making perMinute of the target (litres for a fluid) from machines of at most maxTier. An item must name
     * one variant: GregTech's parts share a handful of item ids, so without a damage value the target is no one item.
     */
    public LineDesign design(StackKey target, double perMinute, int maxTier) {
        if (perMinute <= 0.0D) throw new IllegalArgumentException("perMinute must be positive");
        StackKey goal = Fluids.isFluid(target) ? Fluids.bulk(Fluids.fluidOf(target)) : target;
        if (!Fluids.isFluid(goal) && goal.getDamage() == StackKey.WILDCARD_DAMAGE) return LineDesign.failed(
            goal,
            perMinute,
            maxTier,
            "name one item with its damage value, such as " + goal.getItemId() + "@0",
            false);
        this.maxTier = maxTier;
        deadline = System.nanoTime() + MAX_NANOS;
        searchCut = false;
        exhausted.clear();
        for (int round = 1;; round++) {
            chosen.clear();
            plan.clear();
            reasons.clear();
            explored = 0;
            lowLink = NO_CUT;
            Choice root = choose(goal, 0);
            if (root == null) return LineDesign.failed(goal, perMinute, maxTier, reason(goal), searchCut);
            plan.put(goal, root);
            // The made set only grows, so this settles within one pass per item.
            Set<StackKey> made = new LinkedHashSet<StackKey>();
            made.add(goal);
            List<StackKey> order;
            Map<StackKey, Double> demand;
            while (true) {
                order = order(goal, made);
                demand = demand(order, made, goal, perMinute);
                boolean grew = false;
                for (StackKey key : order) {
                    if (made.contains(key) || base.continuous(key) != null) continue;
                    if (base.stock(key) >= demand.get(key) * 60.0D * STOCK_HOURS) continue;
                    Choice choice = choose(key, 0);
                    if (choice == null) continue;
                    if (reaches(choice, key, made)) reasons.put(key, "its recipe loops back through the line");
                    else {
                        made.add(key);
                        plan.put(key, choice);
                        grew = true;
                    }
                }
                if (!grew) break;
            }
            // Stock that runs short with nothing to make more only looked free: choose again without it, so a recipe
            // whose inputs the base really has can win.
            boolean ruledOut = false;
            if (round < MAX_ROUNDS) for (StackKey key : order) {
                long stock = base.stock(key);
                if (!made.contains(key) && base.continuous(key) == null
                    && stock > 0L
                    && stock < demand.get(key) * 60.0D * STOCK_HOURS
                    && exhausted.add(key)) ruledOut = true;
            }
            if (!ruledOut) return build(goal, perMinute, order, demand, made);
        }
    }

    /** What the base has of the item for choosing recipes: nothing once it ran short. */
    private long available(StackKey key) {
        return exhausted.contains(key) ? 0L : base.stock(key);
    }

    /** The best recipe for the item, or null when none runs. */
    private Choice choose(StackKey key, int depth) {
        if (chosen.containsKey(key)) return chosen.get(key);
        Integer inProgress = visiting.get(key);
        if (inProgress != null) {
            lowLink = Math.min(lowLink, inProgress.intValue());
            return null;
        }
        if (depth > MAX_DEPTH) {
            reasons.put(key, "chain deeper than " + MAX_DEPTH + " steps");
            lowLink = LIMIT_CUT;
            return null;
        }
        if (explored >= MAX_ITEMS || pastDeadline()) {
            searchCut = true;
            reasons.put(key, "search limit reached");
            lowLink = LIMIT_CUT;
            return null;
        }
        explored++;
        int position = visiting.size();
        visiting.put(key, position);
        int outer = lowLink;
        lowLink = NO_CUT;
        Choice best = null;
        try {
            List<Process> candidates = processes(key);
            Collections.sort(candidates, STATIC_ORDER);
            for (int i = 0; i < Math.min(MAX_CANDIDATES, candidates.size()); i++) {
                Choice choice = evaluate(candidates.get(i), depth, best == null ? null : best.score);
                if (choice != null && (best == null || choice.score.compareTo(best.score) < 0)) best = choice;
            }
        } finally {
            visiting.remove(key);
        }
        // Relying on itself in progress is a loop it has ruled out; relying on an item above it, or on a limit, gives a
        // result that holds only from where it was reached.
        boolean holds = lowLink >= position;
        if (holds) chosen.put(key, best);
        lowLink = Math.min(outer, holds ? NO_CUT : lowLink);
        return best;
    }

    private boolean pastDeadline() {
        if (System.nanoTime() - deadline <= 0L) return false;
        searchCut = true;
        return true;
    }

    /** Recipes that look cheapest before their inputs are explored come first. */
    private static final Comparator<Process> STATIC_ORDER = new Comparator<Process>() {

        @Override
        public int compare(Process a, Process b) {
            if (a.stationRank() != b.stationRank()) return Integer.compare(a.stationRank(), b.stationRank());
            if (a.chanced != b.chanced) return a.chanced ? 1 : -1;
            if (a.inputs.size() != b.inputs.size()) return Integer.compare(a.inputs.size(), b.inputs.size());
            int byEnergy = Double.compare(a.energyPerItem(), b.energyPerItem());
            return byEnergy != 0 ? byEnergy
                : a.recipe.getId()
                    .compareTo(b.recipe.getId());
        }
    };

    /** The recipe's chain cost, or null once it is no better than the bound. */
    private Choice evaluate(Process process, int depth, Score bound) {
        Score score = new Score(0, process.station == Station.MACHINE ? 0 : 1, process.chanced ? 1 : 0, 1);
        List<StackKey> keys = new ArrayList<StackKey>();
        for (Input input : process.inputs) {
            StackKey bestKey = null;
            Score bestScore = null;
            for (StackKey alternative : ranked(input.alternatives)) {
                Score inputScore = resolve(alternative, depth + 1);
                if (bestScore == null || inputScore.compareTo(bestScore) < 0) {
                    bestKey = alternative;
                    bestScore = inputScore;
                }
                // The variants come most plentiful first, so the first one the base has is the one to take.
                if (bestScore.compareTo(Score.ZERO) == 0) break;
            }
            score = score.plus(bestScore);
            keys.add(bestKey);
            if (bound != null && score.compareTo(bound) >= 0) return null;
        }
        return new Choice(process, keys, score);
    }

    /**
     * The variants of an ingredient worth trying: those with a continuous source or stock, most first, then the first
     * others, up to {@link #MAX_ALTERNATIVES}.
     */
    private List<StackKey> ranked(List<StackKey> alternatives) {
        if (alternatives.size() == 1) return alternatives;
        final Map<StackKey, Long> have = new HashMap<StackKey, Long>();
        List<StackKey> stocked = new ArrayList<StackKey>();
        List<StackKey> others = new ArrayList<StackKey>();
        for (StackKey alternative : alternatives) {
            long amount = base.continuous(alternative) != null ? Long.MAX_VALUE : available(alternative);
            if (amount > 0L) {
                have.put(alternative, amount);
                stocked.add(alternative);
            } else if (others.size() < MAX_ALTERNATIVES) others.add(alternative);
        }
        Collections.sort(stocked, new Comparator<StackKey>() {

            @Override
            public int compare(StackKey a, StackKey b) {
                return Long.compare(have.get(b), have.get(a));
            }
        });
        stocked.addAll(others);
        return stocked.size() > MAX_ALTERNATIVES ? stocked.subList(0, MAX_ALTERNATIVES) : stocked;
    }

    /** What supplying the item costs: nothing when the base has it, its chain when made, else one missing input. */
    private Score resolve(StackKey key, int depth) {
        if (base.continuous(key) != null || available(key) > 0L) return Score.ZERO;
        Choice choice = choose(key, depth);
        return choice == null ? Score.MISSING : choice.score;
    }

    /** Every recipe that makes the item, as line processes; recipes no machine within the tier runs are left out. */
    private List<Process> processes(StackKey key) {
        List<Process> out = new ArrayList<Process>();
        Set<MachineRecipe> seen = Collections.newSetFromMap(new IdentityHashMap<MachineRecipe, Boolean>());
        String refusal = null;
        String fluid = Fluids.fluidOf(key);
        List<RecipeDefinition> found = fluid == null ? recipes.find(key) : recipes.fluidMakers(fluid);
        Map<MachineRecipe, double[]> yields = fluid == null ? yields(found) : null;
        for (int i = 0; i < found.size(); i++) {
            if (i % DEADLINE_STRIDE == 0 && pastDeadline()) {
                refusal = "search limit reached";
                lowLink = LIMIT_CUT;
                break;
            }
            RecipeDefinition recipe = found.get(i);
            MachineRecipe machine = recipe.getMachine();
            // A GregTech recipe lists one definition per output slot; one is enough.
            if (machine != null && !seen.add(machine)) continue;
            Process process;
            switch (recipe.getStation()) {
                case GREGTECH:
                    if (machine == null || !recipe.isExecutable()) {
                        if (refusal == null) refusal = "its recipes need conditions such as low gravity";
                        continue;
                    }
                    process = machineProcess(recipe, machine, key, fluid, yields);
                    break;
                case FURNACE:
                    process = furnaceProcess(recipe, key);
                    break;
                case CRAFTING_TABLE:
                case PLAYER_2X2:
                    process = process(
                        key,
                        recipe,
                        null,
                        Station.CRAFTING,
                        "",
                        0L,
                        0,
                        recipe.getOutputCount(),
                        false,
                        inputs(recipe, null),
                        Collections.<Option>emptyList());
                    break;
                default:
                    // Pouring and filling containers is how a player moves fluid, not a line step.
                    continue;
            }
            if (process == null) {
                if (refusal == null) refusal = "its recipes use up as much of it as they make";
                continue;
            }
            if (process.station == Station.MACHINE && process.options.isEmpty()) {
                // Which tier or machine it lacks says more than special conditions do.
                refusal = refusal(process);
                continue;
            }
            out.add(process);
        }
        if (out.isEmpty()) reasons.put(key, refusal == null ? "no recipe makes it" : refusal);
        return out;
    }

    /**
     * What one craft of each GregTech recipe among the definitions makes of the item on average, and whether by
     * chance. GregTech rolls each output slot alone, and the index keeps one definition per slot sharing the recipe's
     * machine, so the slots are summed at their chances, in one pass over the item's recipes.
     */
    private static Map<MachineRecipe, double[]> yields(List<RecipeDefinition> found) {
        Map<MachineRecipe, double[]> yields = new IdentityHashMap<MachineRecipe, double[]>();
        for (RecipeDefinition slot : found) {
            if (slot.getMachine() == null || slot.getOutputContainer() != null) continue;
            double[] yield = yields.get(slot.getMachine());
            if (yield == null) yields.put(slot.getMachine(), yield = new double[2]);
            yield[0] += (double) slot.getOutputCount() * slot.getOutputChance() / RecipeDefinition.CERTAIN;
            if (slot.getOutputChance() < RecipeDefinition.CERTAIN) yield[1] = 1.0D;
        }
        return yields;
    }

    /** @param fluid the fluid planned, when the process makes it rather than the recipe's item */
    private Process machineProcess(RecipeDefinition recipe, MachineRecipe machine, StackKey planned, String fluid,
        Map<MachineRecipe, double[]> yields) {
        double yield;
        boolean chanced = false;
        if (fluid != null) yield = fluidAmount(machine.getFluidOutputs(), fluid);
        else if (recipe.getOutputContainer() != null) yield = recipe.getOutputCount();
        else {
            double[] made = yields.get(machine);
            yield = made[0];
            chanced = made[1] > 0.0D;
        }
        List<Input> inputs = inputs(recipe, machine);
        // A recipe drawing its fluid into containers needs the empty ones; a line pipes the fluid out instead.
        if (fluid == null && recipe.getOutputContainer() != null) inputs.add(
            new Input(
                Collections.singletonList(
                    recipe.getOutputContainer()
                        .getEmpty()),
                recipe.getOutputCount()));
        return process(
            planned,
            recipe,
            machine,
            Station.MACHINE,
            machine.getRecipeMap(),
            machine.getEuPerTick(),
            machine.getDurationTicks(),
            yield,
            chanced,
            inputs,
            options(
                machine.getRecipeMap(),
                machine.getEuPerTick(),
                machine.getDurationTicks(),
                machine.getHeat(),
                !machine.fitsBasicMachine(),
                slots(recipe),
                machine.getItemOutputs()
                    .size(),
                machine.getFluidInputs()
                    .size(),
                machine.getFluidOutputs()
                    .size(),
                maxTier));
    }

    /** A smelt in GregTech's electric furnace when one is within the tier, else in a plain furnace. */
    private Process furnaceProcess(RecipeDefinition recipe, StackKey planned) {
        List<Option> options = options(
            ELECTRIC_FURNACE,
            ELECTRIC_FURNACE_EU,
            ELECTRIC_FURNACE_TICKS,
            0,
            false,
            1,
            1,
            0,
            0,
            maxTier);
        return process(
            planned,
            recipe,
            null,
            options.isEmpty() ? Station.FURNACE : Station.MACHINE,
            options.isEmpty() ? "" : ELECTRIC_FURNACE,
            options.isEmpty() ? 0L : ELECTRIC_FURNACE_EU,
            options.isEmpty() ? CraftPlanner.SMELT_TICKS : ELECTRIC_FURNACE_TICKS,
            recipe.getOutputCount(),
            false,
            inputs(recipe, null),
            options);
    }

    /**
     * The process, with what a craft takes of its own output fed back from that output: its yield is what is left, so
     * a recipe turning 2 A into 3 A makes 1 A a craft. Null when nothing is left.
     */
    private static Process process(StackKey planned, RecipeDefinition recipe, MachineRecipe machine, Station station,
        String recipeMap, long euPerTick, int ticks, double yield, boolean chanced, List<Input> inputs,
        List<Option> options) {
        double selfUse = 0.0D;
        List<Input> others = new ArrayList<Input>();
        for (Input input : inputs) {
            if (feeds(input, planned)) selfUse += input.perCraft;
            else others.add(input);
        }
        if (yield - selfUse <= 0.0D) return null;
        return new Process(
            recipe,
            machine,
            station,
            recipeMap,
            euPerTick,
            ticks,
            yield - selfUse,
            selfUse,
            chanced,
            others,
            kept(recipe),
            options);
    }

    private static boolean feeds(Input input, StackKey planned) {
        for (StackKey alternative : input.alternatives)
            if (alternative.matches(planned) || planned.matches(alternative)) return true;
        return false;
    }

    /** The consumed ingredients and, for a machine recipe, its fluids per craft. */
    private static List<Input> inputs(RecipeDefinition recipe, MachineRecipe machine) {
        List<Input> inputs = new ArrayList<Input>();
        for (IngredientRequirement ingredient : recipe.getCombinedIngredients())
            if (ingredient.isConsumed()) inputs.add(new Input(ingredient.getAlternatives(), ingredient.getCount()));
        if (machine != null) for (MachineRecipe.Fluid fluid : machine.getFluidInputs())
            inputs.add(new Input(Collections.singletonList(Fluids.bulk(fluid.getName())), fluid.getAmount()));
        return inputs;
    }

    private static List<StackKey> kept(RecipeDefinition recipe) {
        List<StackKey> kept = new ArrayList<StackKey>();
        for (IngredientRequirement ingredient : recipe.getCombinedIngredients()) if (!ingredient.isConsumed()) kept.add(
            ingredient.getAlternatives()
                .get(0));
        return kept;
    }

    /** Input slots a craft fills: one per ingredient stack. */
    private static int slots(RecipeDefinition recipe) {
        int slots = 0;
        for (IngredientRequirement slot : recipe.getSlots()) if (slot != null) slots++;
        return slots;
    }

    /**
     * The machine kinds of the map that run the recipe within the tier, lowest tier first. A single block runs at its
     * own tier. A multiblock runs at whatever its energy hatches bring, so each hatch tier from its own up is tried,
     * with one hatch or, when one is too weak, two; its coils are planned just hot enough.
     */
    private List<Option> options(String recipeMap, long euPerTick, int ticks, int heat, boolean needsMultiblock,
        int itemInputs, int itemOutputs, int fluidInputs, int fluidOutputs, int tierCap) {
        List<MachineKind> kinds = kindsByMap.get(recipeMap);
        if (kinds == null) return Collections.emptyList();
        List<Option> options = new ArrayList<Option>();
        for (MachineKind kind : kinds) {
            if (kind.multiblock) {
                for (int tier = Math.max(kind.tier, 1); tier <= Math.min(tierCap, PowerTiers.MAX_TIER); tier++) {
                    long voltage = PowerTiers.voltage(tier);
                    // Each multiblock overclocks by its own rules, such as the large chemical reactor's perfect ones.
                    Overclock.Run run = Overclock.multiblock(euPerTick, ticks, voltage, 1, heat, heat, kind.overclock);
                    int hatches = 1;
                    if (run == null) {
                        run = Overclock
                            .multiblock(euPerTick, ticks, voltage, TWO_HATCH_AMPS, heat, heat, kind.overclock);
                        hatches = 2;
                    }
                    if (run != null) options.add(new Option(kind, tier, hatches, run));
                }
                continue;
            }
            if (kind.tier > tierCap || needsMultiblock
                || itemInputs > kind.itemInputs
                || itemOutputs > kind.itemOutputs
                || fluidInputs > kind.fluidInputs
                || fluidOutputs > kind.fluidOutputs) continue;
            // A recipe map of several amps lets a single block take a recipe above its voltage.
            Overclock.Run run = Overclock.basicMachine(euPerTick, ticks, kind.voltage, kind.amps);
            if (run != null) options.add(new Option(kind, kind.tier, 0, run));
        }
        Collections.sort(options, new Comparator<Option>() {

            @Override
            public int compare(Option a, Option b) {
                if (a.tier != b.tier) return Integer.compare(a.tier, b.tier);
                if (a.kind.multiblock != b.kind.multiblock) return a.kind.multiblock ? 1 : -1;
                if (a.hatches != b.hatches) return Integer.compare(a.hatches, b.hatches);
                return a.kind.name.compareTo(b.kind.name);
            }
        });
        return options;
    }

    /** Why no machine within the tier runs the recipe. */
    private String refusal(Process process) {
        String recipeMap = process.recipeMap;
        if (!kindsByMap.containsKey(recipeMap)) return "no machine in the catalog runs " + recipeMap;
        MachineRecipe machine = process.machine;
        if (machine != null) {
            List<Option> any = options(
                recipeMap,
                machine.getEuPerTick(),
                machine.getDurationTicks(),
                machine.getHeat(),
                !machine.fitsBasicMachine(),
                slots(process.recipe),
                machine.getItemOutputs()
                    .size(),
                machine.getFluidInputs()
                    .size(),
                machine.getFluidOutputs()
                    .size(),
                PowerTiers.MAX_TIER);
            if (!any.isEmpty()) return "needs " + PowerTiers.name(any.get(0).tier) + " (" + recipeMap + ")";
        }
        return "no " + recipeMap + " machine fits it (slots, tanks or voltage)";
    }

    private static double fluidAmount(List<MachineRecipe.Fluid> fluids, String fluid) {
        double amount = 0.0D;
        for (MachineRecipe.Fluid made : fluids) if (made.getName()
            .equals(fluid)) amount += made.getAmount();
        return amount;
    }

    /** What one craft of the machine's recipe makes of the item on average, over its output slots. */
    private double expectedYield(MachineRecipe machine, StackKey item) {
        double yield = 0.0D;
        for (RecipeDefinition slot : recipes.find(item))
            if (slot.getMachine() == machine && slot.getOutputContainer() == null
                && slot.getOutput()
                    .equals(item))
                yield += (double) slot.getOutputCount() * slot.getOutputChance() / RecipeDefinition.CERTAIN;
        return yield;
    }

    /** What else one craft makes, besides the item planned, at its average. */
    private Map<StackKey, Double> byproducts(Process process, StackKey planned) {
        Map<StackKey, Double> out = new LinkedHashMap<StackKey, Double>();
        MachineRecipe machine = process.machine;
        if (machine == null) return out;
        for (StackKey item : machine.getItemOutputs()
            .keySet()) {
            if (item.equals(planned)) continue;
            double made = expectedYield(machine, item);
            if (made > 0.0D) out.put(item, made);
        }
        // A fluid drawn into containers is the planned output itself.
        String plannedFluid = Fluids.fluidOf(planned);
        if (plannedFluid == null && process.recipe.getOutputContainer() != null)
            plannedFluid = process.recipe.getOutputContainer()
                .getFluid();
        for (MachineRecipe.Fluid fluid : machine.getFluidOutputs()) {
            if (fluid.getName()
                .equals(plannedFluid)) continue;
            StackKey key = Fluids.bulk(fluid.getName());
            Double known = out.get(key);
            out.put(key, (known == null ? 0.0D : known) + fluid.getAmount());
        }
        return out;
    }

    private String reason(StackKey key) {
        String reason = reasons.get(key);
        return reason == null ? "no recipe makes it" : reason;
    }

    /** Whether the choice's chain reaches the item through the items made, which would make a loop. */
    private boolean reaches(Choice choice, StackKey item, Set<StackKey> made) {
        List<StackKey> pending = new ArrayList<StackKey>(choice.inputKeys);
        Set<StackKey> seen = new HashSet<StackKey>();
        while (!pending.isEmpty()) {
            StackKey key = pending.remove(pending.size() - 1);
            if (key.equals(item)) return true;
            if (!seen.add(key) || !made.contains(key)) continue;
            pending.addAll(plan.get(key).inputKeys);
        }
        return false;
    }

    /** The line's items, each after every item it feeds, so demand settles in one pass. */
    private List<StackKey> order(StackKey goal, Set<StackKey> made) {
        List<StackKey> postOrder = new ArrayList<StackKey>();
        visit(goal, made, new HashSet<StackKey>(), postOrder);
        Collections.reverse(postOrder);
        return postOrder;
    }

    private void visit(StackKey key, Set<StackKey> made, Set<StackKey> seen, List<StackKey> postOrder) {
        if (!seen.add(key)) return;
        if (made.contains(key)) for (StackKey input : plan.get(key).inputKeys) visit(input, made, seen, postOrder);
        postOrder.add(key);
    }

    private Map<StackKey, Double> demand(List<StackKey> order, Set<StackKey> made, StackKey goal, double perMinute) {
        Map<StackKey, Double> demand = new HashMap<StackKey, Double>();
        for (StackKey key : order) demand.put(key, 0.0D);
        demand.put(goal, perMinute);
        for (StackKey key : order) {
            if (!made.contains(key)) continue;
            Choice choice = plan.get(key);
            double crafts = demand.get(key) / choice.process.yield;
            for (int i = 0; i < choice.inputKeys.size(); i++) {
                StackKey input = choice.inputKeys.get(i);
                demand.put(input, demand.get(input) + choice.process.inputs.get(i).perCraft * crafts);
            }
        }
        return demand;
    }

    private LineDesign build(StackKey goal, double perMinute, List<StackKey> order, Map<StackKey, Double> demand,
        Set<StackKey> made) {
        Map<StackKey, Integer> numbers = new HashMap<StackKey, Integer>();
        for (StackKey key : order) if (made.contains(key)) numbers.put(key, numbers.size() + 1);
        List<LineDesign.Step> steps = new ArrayList<LineDesign.Step>();
        List<LineDesign.Raw> raws = new ArrayList<LineDesign.Raw>();
        Map<StackKey, Double> byproducts = new LinkedHashMap<StackKey, Double>();
        Set<Machine> taken = Collections.newSetFromMap(new IdentityHashMap<Machine, Boolean>());
        for (StackKey key : order) {
            double rate = demand.get(key);
            if (!made.contains(key)) {
                raws.add(raw(key, rate));
                continue;
            }
            Choice choice = plan.get(key);
            Process process = choice.process;
            double crafts = rate / process.yield;
            List<LineDesign.Flow> flows = new ArrayList<LineDesign.Flow>();
            for (int i = 0; i < choice.inputKeys.size(); i++) {
                StackKey input = choice.inputKeys.get(i);
                Integer from = numbers.get(input);
                flows.add(
                    new LineDesign.Flow(
                        input,
                        process.inputs.get(i).perCraft * crafts,
                        from == null ? 0 : from.intValue()));
            }
            Map<StackKey, Double> stepByproducts = new LinkedHashMap<StackKey, Double>();
            for (Map.Entry<StackKey, Double> byproduct : byproducts(process, key).entrySet()) {
                double perMin = byproduct.getValue() * crafts;
                stepByproducts.put(byproduct.getKey(), perMin);
                Double known = byproducts.get(byproduct.getKey());
                byproducts.put(byproduct.getKey(), (known == null ? 0.0D : known) + perMin);
            }
            List<LineDesign.Group> groups = new ArrayList<LineDesign.Group>();
            LineDesign.Group fewer = null;
            Option cheapest = process.options.isEmpty() ? null : process.options.get(0);
            if (cheapest != null) {
                double left = crafts;
                // The base's free machines go first, each at its own tier, which sets its run and its power.
                for (Machine machine : base.machines) {
                    if (left <= 1.0E-9D) break;
                    if (taken.contains(machine)) continue;
                    Overclock.Run run = existingRun(machine, process, cheapest);
                    if (run == null) continue;
                    taken.add(machine);
                    double share = Math.min(left, 1200.0D * run.parallel / run.durationTicks);
                    left -= share;
                    groups.add(
                        new LineDesign.Group(
                            machine.name,
                            null,
                            machine.multiblock ? PowerTiers.tierOf(machine.euPerTick) : machine.tier,
                            0,
                            run,
                            1,
                            share,
                            machine.where));
                }
                if (left > 1.0E-9D) groups.add(group(cheapest, left));
                Option fewest = cheapest;
                for (Option option : process.options)
                    if (count(crafts, option.run) < count(crafts, fewest.run)) fewest = option;
                if (fewest != cheapest) fewer = group(fewest, crafts);
            }
            steps.add(
                new LineDesign.Step(
                    numbers.get(key),
                    key,
                    process.recipe,
                    process.station == Station.MACHINE ? process.recipeMap
                        : process.station == Station.FURNACE ? "furnace" : "crafting",
                    rate,
                    crafts,
                    groups,
                    process.station == Station.FURNACE ? count(crafts, new Overclock.Run(0L, process.ticks, 0)) : 0,
                    fewer,
                    flows,
                    stepByproducts,
                    process.kept,
                    flags(process)));
        }
        return new LineDesign(goal, perMinute, maxTier, steps, raws, byproducts, machines(steps), searchCut, null);
    }

    private static LineDesign.Group group(Option option, double crafts) {
        return new LineDesign.Group(
            option.kind.name,
            option.kind,
            option.tier,
            option.hatches,
            option.run,
            count(crafts, option.run),
            crafts,
            null);
    }

    /**
     * How a free machine of the base runs the step's recipe: a single block at its own tier, whatever the step was
     * planned at, and a multiblock at the EU/t its hatches allow, taken as one amp; null when it cannot stand in.
     */
    private Overclock.Run existingRun(Machine machine, Process process, Option planned) {
        if (!machine.free || machine.multiblock != planned.kind.multiblock
            || !machine.recipeMaps.contains(process.recipeMap)) return null;
        if (machine.multiblock) return Overclock.multiblock(
            process.euPerTick,
            process.ticks,
            machine.euPerTick,
            1,
            process.heat,
            Math.max(0, machine.heat),
            planned.kind.overclock);
        // A lower tier than the cheapest that runs it lacks the voltage or the slots.
        if (machine.tier < planned.tier || machine.tier > maxTier) return null;
        return Overclock
            .basicMachine(process.euPerTick, process.ticks, PowerTiers.voltage(machine.tier), planned.kind.amps);
    }

    /** Machines that keep up with the crafts per minute, each doing the run's parallel crafts per run. */
    static int count(double craftsPerMinute, Overclock.Run run) {
        // Rates in thirds and sevenths would otherwise round a machine up for a rounding error.
        return (int) Math.ceil(craftsPerMinute * run.durationTicks / (1200.0D * run.parallel) - 1.0E-9D);
    }

    private static List<String> flags(Process process) {
        List<String> flags = new ArrayList<String>();
        if (process.station == Station.CRAFTING) flags.add("crafting grid: needs autocrafting or a player");
        if (process.station == Station.FURNACE) flags.add("plain furnace: needs fuel; no electric furnace in tier");
        if (process.cleanroom) flags.add("cleanroom");
        if (process.heat > 0) flags
            .add("heat of at least " + process.heat + " K (an EBF adds 100 K to its coils per hatch tier above MV)");
        if (process.machine != null && !process.machine.fitsBasicMachine()) flags.add("multiblock");
        if (process.chanced) flags.add("chanced output, planned at its average");
        if (process.selfUse > 0.0D) flags.add(
            "feeds back " + LineDesign.number(process.selfUse) + " of its own output per craft; start it with that");
        return flags;
    }

    private LineDesign.Raw raw(StackKey key, double perMinute) {
        PowerPlanner.Supply source = base.continuous(key);
        if (source != null) {
            double coverage = source.flowPerTick > 0 ? source.flowPerTick * 1200.0D / perMinute : -1.0D;
            return new LineDesign.Raw(key, perMinute, LineDesign.Source.CONTINUOUS, -1L, 0.0D, coverage, source.where);
        }
        long stock = base.stock(key);
        double hours = stock / (perMinute * 60.0D);
        if (stock > 0L) return new LineDesign.Raw(
            key,
            perMinute,
            hours >= STOCK_HOURS ? LineDesign.Source.STOCK : LineDesign.Source.SHORT,
            stock,
            hours,
            -1.0D,
            hours >= STOCK_HOURS ? null : reason(key));
        return new LineDesign.Raw(key, perMinute, LineDesign.Source.MISSING, 0L, 0.0D, -1.0D, reason(key));
    }

    /** The new machines of each kind, tier and hatches the steps need, with those in storage counted. */
    private List<LineDesign.MachineNeed> machines(List<LineDesign.Step> steps) {
        Map<String, LineDesign.Group> first = new LinkedHashMap<String, LineDesign.Group>();
        Map<String, Integer> needed = new HashMap<String, Integer>();
        for (LineDesign.Step step : steps) for (LineDesign.Group group : step.groups) {
            if (group.kind == null) continue;
            String key = group.kind.name + "|" + group.kind.recipeMap + "|" + group.tier + "|" + group.hatches;
            if (!first.containsKey(key)) first.put(key, group);
            Integer count = needed.get(key);
            needed.put(key, (count == null ? 0 : count) + group.count);
        }
        // One machine item in storage serves one need, even when two steps want the same machine.
        Map<StackKey, Long> storedLeft = new HashMap<StackKey, Long>();
        List<LineDesign.MachineNeed> out = new ArrayList<LineDesign.MachineNeed>();
        for (Map.Entry<String, LineDesign.Group> entry : first.entrySet()) {
            LineDesign.Group group = entry.getValue();
            MachineKind kind = group.kind;
            int count = needed.get(entry.getKey());
            int stored = 0;
            if (kind.item != null) {
                Long left = storedLeft.get(kind.item);
                if (left == null) left = (long) base.stock.count(kind.item);
                stored = (int) Math.min(left, count);
                storedLeft.put(kind.item, left - stored);
            }
            out.add(
                new LineDesign.MachineNeed(
                    kind,
                    group.tier,
                    group.hatches,
                    count,
                    stored,
                    kind.item != null && !recipes.find(kind.item)
                        .isEmpty()));
        }
        return out;
    }
}
