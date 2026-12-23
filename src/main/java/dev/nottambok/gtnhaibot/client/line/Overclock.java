package dev.nottambok.gtnhaibot.client.line;

/**
 * How fast a machine of a given voltage runs a recipe and what it then draws, as GTNH 5.09.51 overclocks it. A port of
 * the non-laser branch of {@code gregtech.api.util.OverclockCalculator.calculateOverclock()}, configured the way its
 * callers configure it: {@code MTEBasicMachine.calculateCustomOverclock} through {@code EUOverclockDescriber} for a
 * single block, and {@code ProcessingLogic.createOverclockCalculator} with {@code ParallelHelper.determineParallel} for
 * a multiblock.
 * <p>
 * With {@code log4(x) = floor(log4 x)} (0 for x &lt;= 1) and {@code log4ceil(x) = ceil(log4 x)} (0 for x &lt;= 1), as
 * GTUtility defines them, and P the recipe's EU/t:
 * <ul>
 * <li><b>Overclocks</b>: {@code n = log4(available / max(P, 32))}, in whole numbers, where available is the machine
 * voltage for a single block and voltage times amps for a multiblock. A recipe below 32 EU/t counts as 32, so a ULV
 * recipe of 8 EU/t gets one overclock in an MV machine (to 32 EU/t), not two.</li>
 * <li><b>Single blocks only</b>: n is also capped at {@code max(log4ceil(V/8), 1) - max(log4ceil(P/8), 1)}, the tiers
 * between machine and recipe, where ULV and LV recipes both count as LV.</li>
 * <li><b>Power</b>: {@code ceil(P * 4^n)}. <b>Time</b>: {@code max(floor(t / 2^n), 1)} ticks; perfect overclocks divide
 * by 4 instead of 2.</li>
 * <li><b>1-tick floor</b>: overclocking does not stop at one tick. Every overclock the voltage allows is taken and
 * multiplies the power by 4, so a single block past one tick wastes power. A multiblock instead turns the time it would
 * have saved into parallel runs, see {@link Run#parallel}.</li>
 * </ul>
 */
public final class Overclock {

    /**
     * OverclockCalculator.HEAT_DISCOUNT_THRESHOLD: the blast furnace saves 5% EU per this many kelvin of spare heat.
     */
    private static final int HEAT_DISCOUNT_KELVIN = 900;
    /**
     * OverclockCalculator.HEAT_OVERCLOCK_THRESHOLD: each this many kelvin of spare heat makes one overclock perfect.
     */
    private static final int HEAT_OVERCLOCK_KELVIN = 1800;
    /** OverclockCalculator.heatDiscountExponent's default. */
    private static final double HEAT_DISCOUNT = 0.95d;
    /** The EU/t below which a recipe counts as 32 when overclocks are counted. */
    private static final long MIN_COUNTED_EU = 32L;
    /** ProcessingLogic.maxTierSkips' default: a multiblock runs recipes at most one tier above its hatches. */
    private static final int MAX_TIER_SKIPS = 1;

    private Overclock() {}

    /** One recipe run at a machine's voltage. */
    public static final class Run {

        public final long euPerTick;
        public final int durationTicks;
        public final int overclocks;
        /**
         * Recipes done in each run: 1, except in a multiblock whose overclocks would take a run below one tick. GT then
         * gives it {@code ceil(4^(h-h1) * 2^(r-r1) * f)} parallels (ParallelHelper with
         * OverclockCalculator.calculateMultiplierUnderOneTick), where h and r are its heat and regular overclocks, h1
         * and r1 those that bring the recipe to one tick, and f the fraction of a tick the last of those leaves; never
         * more than the hatches can power at the recipe's own EU/t. The run's power stays as it is.
         */
        public final int parallel;

        public Run(long euPerTick, int durationTicks, int overclocks) {
            this(euPerTick, durationTicks, overclocks, 1);
        }

        public Run(long euPerTick, int durationTicks, int overclocks, int parallel) {
            this.euPerTick = euPerTick;
            this.durationTicks = durationTicks;
            this.overclocks = overclocks;
            this.parallel = parallel;
        }
    }

    /**
     * How a multiblock overclocks, as its ProcessingLogic and OverclockCalculator are configured. Most use
     * {@link #STANDARD}; the catalog reads each controller's own.
     */
    public static final class Rules {

        /** Overclocks halve the time and quadruple the power. */
        public static final Rules STANDARD = new Rules(2d, 4d, false, false, 1d, 1d);
        /** Perfect overclocks (ProcessingLogic.enablePerfectOverclock), such as the large chemical reactor's. */
        public static final Rules PERFECT = new Rules(4d, 4d, false, false, 1d, 1d);
        /** The electric blast furnace's: heat overclocks and the heat discount on standard ones. */
        public static final Rules BLAST_FURNACE = new Rules(2d, 4d, true, true, 1d, 1d);

        /** What each regular overclock divides the time by: 2, or 4 for a perfect one. */
        public final double durationDivisor;
        /** What each overclock multiplies the power by; 4 almost everywhere. */
        public final double euMultiplier;
        /** Whether each 1800 K of heat above the recipe's makes one overclock perfect (setHeatOC). */
        public final boolean heatOverclock;
        /** Whether each 900 K of heat above the recipe's takes 5% off its EU/t, before overclocks (setHeatDiscount). */
        public final boolean heatDiscount;
        /** What the recipe's time is multiplied by before overclocks: below 1 for a machine with a speed bonus. */
        public final double speedModifier;
        /** What the recipe's EU/t is multiplied by before overclocks: below 1 for a machine with an EU discount. */
        public final double euModifier;

        public Rules(double durationDivisor, double euMultiplier, boolean heatOverclock, boolean heatDiscount,
            double speedModifier, double euModifier) {
            this.durationDivisor = durationDivisor;
            this.euMultiplier = euMultiplier;
            this.heatOverclock = heatOverclock;
            this.heatDiscount = heatDiscount;
            this.speedModifier = speedModifier;
            this.euModifier = euModifier;
        }

        /** The shared constant when these are its values, so the usual rules compare by identity. */
        Rules canonical() {
            for (Rules known : new Rules[] { STANDARD, PERFECT, BLAST_FURNACE })
                if (known.durationDivisor == durationDivisor && known.euMultiplier == euMultiplier
                    && known.heatOverclock == heatOverclock
                    && known.heatDiscount == heatDiscount
                    && known.speedModifier == speedModifier
                    && known.euModifier == euModifier) return known;
            return this;
        }
    }

    /**
     * The run of a recipe of recipeEuPerTick and durationTicks in a single-block machine of machineVoltage, or null
     * when the machine cannot take the recipe. mapAmps is the recipe map's amperage ({@link MachineKind#amps}): GT's
     * recipe lookup accepts a recipe of up to voltage times the map's amperage (FindRecipeQuery), but overclocks
     * against the voltage alone (EUOverclockDescriber: V[tier] times the machine's own amperage, 1 for every standard
     * machine).
     */
    public static Run basicMachine(long recipeEuPerTick, int durationTicks, long machineVoltage, int mapAmps) {
        if (recipeEuPerTick > machineVoltage * Math.max(1, mapAmps)) return null;
        int overclocks = overclocks(machineVoltage, recipeEuPerTick);
        int voltageTier = (int) Math.max(log4ceil(machineVoltage / 8), 1L);
        int recipeTier = (int) Math.max(log4ceil(recipeEuPerTick / 8), 1L);
        overclocks = Math.max(0, Math.min(overclocks, voltageTier - recipeTier));
        return new Run(
            (long) Math.ceil(recipeEuPerTick * powInt(4d, overclocks)),
            (int) Math.max(durationTicks / powInt(2d, overclocks), 1d),
            overclocks);
    }

    /**
     * The run of a recipe in a multiblock with the given rules, whose energy hatches give it voltage at up to amps
     * (GTNH counts a lone standard energy hatch as 1 A, and otherwise adds up the hatches' amps), at machineHeat kelvin
     * for a recipe needing recipeHeat; null when it cannot run it. As ProcessingLogic and ParallelHelper decide:
     * <ul>
     * <li>it fails when recipeHeat is above machineHeat, when voltage times amps is below
     * {@code ceil(P * euModifier * discount)}, or when P is above {@code voltage * 4}: a multiblock runs a recipe one
     * tier above its hatches when their amps carry it, never two;</li>
     * <li>the heat discount is {@code 0.95^floor((machineHeat - recipeHeat) / 900)}, and of the n overclocks
     * {@code min(floor((machineHeat - recipeHeat) / 1800), n)} divide the time by 4, the rest by the rules' divisor.
     * Overclocks are counted against voltage times amps, with no cap by tier.</li>
     * </ul>
     */
    public static Run multiblock(long recipeEuPerTick, int durationTicks, long voltage, int amps, int recipeHeat,
        int machineHeat, Rules rules) {
        if (recipeHeat > machineHeat) return null;
        Rules applied = rules == null ? Rules.STANDARD : rules;
        long available = voltage * Math.max(1, amps);
        double discount = applied.heatDiscount
            ? powInt(HEAT_DISCOUNT, (machineHeat - recipeHeat) / HEAT_DISCOUNT_KELVIN)
            : 1d;
        double euPerTick = recipeEuPerTick * applied.euModifier * discount;
        long perRecipe = (long) Math.ceil(euPerTick);
        if (available < perRecipe) return null;
        if (recipeEuPerTick > voltage * (long) powInt(4d, MAX_TIER_SKIPS)) return null;
        int overclocks = Math.max(0, overclocks(available, (long) euPerTick));
        int heatOverclocks = applied.heatOverclock
            ? Math.min((machineHeat - recipeHeat) / HEAT_OVERCLOCK_KELVIN, overclocks)
            : 0;
        int regular = overclocks - heatOverclocks;
        double duration = durationTicks * applied.speedModifier;
        double overclocked = duration / powInt(4d, heatOverclocks) / powInt(applied.durationDivisor, regular);
        long multiplier = (long) multiplierUnderOneTick(duration, heatOverclocks, regular, applied.durationDivisor);
        long parallel = perRecipe > 0 ? Math.min(multiplier, available / perRecipe) : multiplier;
        return new Run(
            (long) Math.ceil(euPerTick * powInt(applied.euMultiplier, overclocks)),
            (int) Math.max(overclocked, 1d),
            overclocks,
            (int) Math.max(1L, Math.min(parallel, Integer.MAX_VALUE)));
    }

    /** OverclockCalculator: {@code log4(available / max(P, 32))}. */
    private static int overclocks(long available, long recipeEuPerTick) {
        return (int) log4(available / Math.max(recipeEuPerTick, MIN_COUNTED_EU));
    }

    /** OverclockCalculator.calculateMultiplierUnderOneTick's non-laser branch, kept as GT computes it. */
    private static double multiplierUnderOneTick(double duration, int heatOverclocks, int regular, double divisor) {
        double original = duration;
        int heatToOneTick = (int) Math.ceil(Math.log(original) / Math.log(4d));
        double afterHeat = original / powInt(4d, heatOverclocks);
        int regularToOneTick = (int) Math.ceil(Math.log(afterHeat) / Math.log(divisor));
        int heatMultiplier = (int) powInt(4d, Math.max(heatOverclocks - heatToOneTick, 0));
        int regularMultiplier = (int) powInt(divisor, Math.max(regular - regularToOneTick, 0));
        double fraction = 1d;
        if (heatOverclocks >= heatToOneTick) fraction = 1d / (original / powInt(4d, heatToOneTick));
        // GT divides the original time here, not the time after heat overclocks.
        else if (regular >= regularToOneTick) fraction = 1d / (original / powInt(divisor, regularToOneTick));
        return Math.ceil(heatMultiplier * fraction * regularMultiplier);
    }

    /** GTUtility.log4: floor of log base 4, 0 for 1 or less. */
    static long log4(long x) {
        return x <= 1L ? 0L : (63 - Long.numberOfLeadingZeros(x)) >> 1;
    }

    /** GTUtility.log4ceil: ceiling of log base 4, 0 for 1 or less. */
    static long log4ceil(long x) {
        return x <= 1L ? 0L : (65 - Long.numberOfLeadingZeros(x - 1L)) >> 1;
    }

    /** GTUtility.powInt: exponentiation by squaring, which GT's rounding depends on. */
    private static double powInt(double base, int exponent) {
        if (exponent < 0) return 1d / powInt(base, -exponent);
        double result = 1d;
        double square = base;
        for (int left = exponent; left > 0; left >>= 1) {
            if ((left & 1) == 1) result *= square;
            square *= square;
        }
        return result;
    }
}
