package dev.nottambok.gtnhaibot.client.power;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Ranks ways to power a line that draws a given EU/t at a voltage tier: which generators, how many, burning which fuel,
 * how fast, and where that fuel comes from. It knows only what it is given, so a fuel without a known source or a
 * chain with machines the base lacks is reported as such, never assumed.
 */
public final class PowerPlanner {

    /** A fluid the base has: a continuous source such as a pump or pipeline, or a finite stock. */
    public static final class Supply {

        public final String fluid;
        public final boolean continuous;
        /** Millibuckets in stock, or -1 when unknown. */
        public final long amount;
        /** Litres per tick a continuous source delivers, or 0 when unknown. */
        public final int flowPerTick;
        /** Where it is, for the reader. */
        public final String where;

        public Supply(String fluid, boolean continuous, long amount, int flowPerTick, String where) {
            this.fluid = fluid;
            this.continuous = continuous;
            this.amount = amount;
            this.flowPerTick = flowPerTick;
            this.where = where;
        }

        /** Both supplies of one fluid as one: continuous if either is, with their stock and flow added. */
        public Supply merge(Supply other) {
            Supply first = continuous || !other.continuous ? this : other;
            Supply second = first == this ? other : this;
            return new Supply(
                fluid,
                continuous || other.continuous,
                amount < 0 || other.amount < 0 ? Math.max(amount, other.amount) : amount + other.amount,
                flowPerTick > 0 && other.flowPerTick > 0 ? flowPerTick + other.flowPerTick
                    : Math.max(flowPerTick, other.flowPerTick),
                first.where + (first.where.contains(" and more") ? "" : " and more"));
        }
    }

    /** A generator the base already has. */
    public static final class Generator {

        public final GeneratorType type;
        public final int tier;

        public Generator(GeneratorType type, int tier) {
            this.type = type;
            this.tier = tier;
        }
    }

    /** One way to power the line. */
    public static final class Option {

        public final GeneratorType type;
        public final int tier;
        public final int efficiency;
        /** The demand. */
        public final long euPerTick;
        /** Generators needed for the demand, and how many of them the base has. */
        public final int count, present;
        public final String fuel;
        public final double euPerLitre;
        public final double litresPerTick;
        /** How the fuel is had, or null when no source is known. */
        final FuelChains.Chain chain;
        /** Whether the search limit stopped the search for a chain to the fuel, so a better one may exist. */
        final boolean searchCut;

        Option(GeneratorType type, int tier, int efficiency, long euPerTick, int count, int present, String fuel,
            double euPerLitre, double litresPerTick, FuelChains.Chain chain, boolean searchCut) {
            this.type = type;
            this.tier = tier;
            this.efficiency = efficiency;
            this.euPerTick = euPerTick;
            this.count = count;
            this.present = present;
            this.fuel = fuel;
            this.euPerLitre = euPerLitre;
            this.litresPerTick = litresPerTick;
            this.chain = chain;
            this.searchCut = searchCut;
        }

        public boolean hasSource() {
            return chain != null;
        }

        public boolean continuous() {
            return chain != null && chain.root.continuous;
        }

        /** The fluid the fuel comes from: itself, or what its chain starts with; null without a source. */
        public String rootFluid() {
            return chain == null ? null : chain.root.fluid;
        }

        public int processingSteps() {
            return chain == null ? 0 : chain.steps.size();
        }

        /** Recipe maps the chain needs that no machine of the base runs. */
        public List<String> missingMachines() {
            return chain == null ? Collections.<String>emptyList() : chain.missing;
        }

        /** EU of the demand one litre of the root fluid supplies; less than it gives when an engine idles. */
        public double euPerRootLitre() {
            return chain == null ? 0.0D : euPerTick / rootLitresPerTick();
        }

        /** Litres per tick of the root fluid the line burns. */
        public double rootLitresPerTick() {
            return chain == null ? 0.0D : litresPerTick / chain.yield;
        }

        /** The share of the demand a continuous source of known flow covers, or -1 when unknown. */
        public double coverage() {
            if (!continuous() || chain.root.flowPerTick <= 0) return -1.0D;
            return chain.root.flowPerTick / rootLitresPerTick();
        }
    }

    /** Processing steps a fuel chain may take; GTNH's longest common route, oil to diesel, takes three. */
    private static final int MAX_CHAIN_STEPS = 4;
    private static final int MAX_OPTIONS = 6;
    private static final int MAX_OPTIONS_PER_TYPE = 3;
    private static final int MAX_FALLBACKS = 3;

    private PowerPlanner() {}

    /**
     * Ways to supply the EU/t at the tier, best first; when nothing the base has fuels any generator, the best fuel of
     * each generator type is listed without a source.
     *
     * @param machines recipe map to the most EU/t one of the base's machines for it accepts (0 when unknown)
     */
    public static List<Option> plan(long euPerTick, int tier, List<Supply> supplies, Map<String, Long> machines,
        List<Generator> present, PowerCatalog catalog) {
        if (euPerTick <= 0) throw new IllegalArgumentException("euPerTick must be positive");
        Map<String, Supply> byFluid = new LinkedHashMap<String, Supply>();
        for (Supply supply : supplies) {
            Supply known = byFluid.get(supply.fluid);
            byFluid.put(supply.fluid, known == null ? supply : known.merge(supply));
        }
        FuelChains chains = new FuelChains(catalog, byFluid, machines);
        Map<String, FuelChains.Chain> routes = new HashMap<String, FuelChains.Chain>();
        List<Option> sourced = new ArrayList<Option>();
        List<Option> unsourced = new ArrayList<Option>();
        for (GeneratorType type : GeneratorType.values()) {
            if (!type.hasTier(tier)) continue;
            Option bestUnsourced = null;
            for (Map.Entry<String, Integer> fuel : fuels(type, catalog).entrySet()) {
                int efficiency = type.efficiency(tier);
                int value = fuel.getValue()
                    .intValue();
                double euPerLitre = type.euPerLitre(tier, value, efficiency);
                if (euPerLitre <= 0.0D) continue;
                FuelChains.Chain route = route(fuel.getKey(), byFluid, chains, routes);
                Option option = new Option(
                    type,
                    tier,
                    efficiency,
                    euPerTick,
                    type.count(euPerTick, tier),
                    present(present, type, tier),
                    fuel.getKey(),
                    euPerLitre,
                    type.litresPerTick(euPerTick, tier, value, efficiency),
                    route,
                    chains.wasCut(fuel.getKey()));
                if (route != null) sourced.add(option);
                else if (bestUnsourced == null || euPerLitre > bestUnsourced.euPerLitre) bestUnsourced = option;
            }
            if (bestUnsourced != null) unsourced.add(bestUnsourced);
        }
        Collections.sort(sourced, RANKING);
        List<Option> ranked = new ArrayList<Option>();
        Map<GeneratorType, Integer> perType = new HashMap<GeneratorType, Integer>();
        for (Option option : sourced) {
            if (ranked.size() >= MAX_OPTIONS) break;
            Integer shown = perType.get(option.type);
            if (shown != null && shown.intValue() >= MAX_OPTIONS_PER_TYPE) continue;
            perType.put(option.type, Integer.valueOf(shown == null ? 1 : shown.intValue() + 1));
            ranked.add(option);
        }
        if (ranked.isEmpty()) {
            Collections.sort(unsourced, new Comparator<Option>() {

                @Override
                public int compare(Option a, Option b) {
                    return Double.compare(b.euPerLitre, a.euPerLitre);
                }
            });
            ranked.addAll(unsourced.subList(0, Math.min(MAX_FALLBACKS, unsourced.size())));
        }
        return ranked;
    }

    private static Map<String, Integer> fuels(GeneratorType type, PowerCatalog catalog) {
        if (type == GeneratorType.STEAM_TURBINE)
            return Collections.singletonMap(GeneratorType.STEAM, Integer.valueOf(1));
        return catalog.fuels(type.fuelMap());
    }

    /** The fuel itself when the base has it, else the best chain to it, whichever ranks first; null for neither. */
    private static FuelChains.Chain route(String fuel, Map<String, Supply> supplies, FuelChains chains,
        Map<String, FuelChains.Chain> routes) {
        if (routes.containsKey(fuel)) return routes.get(fuel);
        Supply supply = supplies.get(fuel);
        FuelChains.Chain direct = supply == null ? null : FuelChains.Chain.direct(supply);
        FuelChains.Chain made = direct != null && supply.continuous ? null : chains.best(fuel, MAX_CHAIN_STEPS);
        FuelChains.Chain best = made == null || direct != null && FuelChains.compare(direct, made) <= 0 ? direct : made;
        routes.put(fuel, best);
        return best;
    }

    private static int present(List<Generator> present, GeneratorType type, int tier) {
        int count = 0;
        for (Generator generator : present) if (generator.type == type && generator.tier == tier) count++;
        return count;
    }

    /**
     * What the base can use now before what it must build or find: a continuous source, then a stock, then a
     * continuous source that needs machines or fluids, then such a stock. Then a source known to fall short after
     * those that cover the line or are unknown; a chain that needs a fluid the base lacks after those that do not;
     * then EU per litre of the source fluid within a factor of two, so a route that wastes most of a scarce fluid
     * loses to processing it; then fewer machines or fluids missing, fewer generators to build, less fuel burnt.
     */
    static final Comparator<Option> RANKING = new Comparator<Option>() {

        @Override
        public int compare(Option a, Option b) {
            int byReadiness = Integer.compare(a.chain.readiness(), b.chain.readiness());
            if (byReadiness != 0) return byReadiness;
            boolean aShort = a.coverage() >= 0.0D && a.coverage() < 1.0D;
            boolean bShort = b.coverage() >= 0.0D && b.coverage() < 1.0D;
            if (aShort != bShort) return aShort ? 1 : -1;
            if (a.chain.needs.isEmpty() != b.chain.needs.isEmpty()) return a.chain.needs.isEmpty() ? -1 : 1;
            int byYield = Integer.compare(FuelChains.bucket(b.euPerRootLitre()), FuelChains.bucket(a.euPerRootLitre()));
            if (byYield != 0) return byYield;
            if (a.chain.gaps() != b.chain.gaps()) return Integer.compare(a.chain.gaps(), b.chain.gaps());
            int toBuild = Integer.compare(Math.max(0, a.count - a.present), Math.max(0, b.count - b.present));
            if (toBuild != 0) return toBuild;
            int byFuel = Double.compare(a.litresPerTick, b.litresPerTick);
            if (byFuel != 0) return byFuel;
            int byType = a.type.compareTo(b.type);
            return byType != 0 ? byType : a.fuel.compareTo(b.fuel);
        }
    };

    /** The plan as text for the companion, at most about maxLength characters. */
    public static String describe(long euPerTick, int tier, List<Option> options, List<Generator> present,
        int maxLength) {
        StringBuilder out = new StringBuilder("POWER need=").append(euPerTick)
            .append(" EU/t at ")
            .append(PowerTiers.describe(tier))
            .append(
                "; generators must put out exactly this voltage: a higher one explodes the line's machines unless a"
                    + " transformer steps it down. Cable loss not counted.");
        if (options.isEmpty()) out.append(" | No GregTech fuel generator exists at ")
            .append(PowerTiers.name(tier))
            .append("; use a lower tier with a transformer or a multiblock generator.");
        else if (!options.get(0)
            .hasSource())
            out.append(" | No fuel or fuel source the bot knows of feeds any generator; best fuels per generator:");
        for (int i = 0; i < options.size(); i++) {
            String line = " | #" + (i + 1) + " " + describe(options.get(i));
            if (out.length() + line.length() > maxLength) {
                out.append(" | truncated");
                return out.toString();
            }
            out.append(line);
        }
        String others = otherGenerators(present, tier);
        if (others.length() > 0 && out.length() + others.length() + 3 <= maxLength) out.append(" | ")
            .append(others);
        return out.toString();
    }

    static String describe(Option option) {
        StringBuilder out = new StringBuilder().append(option.count)
            .append("x ")
            .append(PowerTiers.name(option.tier))
            .append(' ')
            .append(option.type.label())
            .append(" (")
            .append(option.efficiency)
            .append("%");
        if (option.present > 0) out.append(", ")
            .append(option.present)
            .append(" present");
        out.append(") burning ")
            .append(option.fuel)
            .append(": ")
            .append(number(option.euPerLitre))
            .append(" EU/L, ")
            .append(number(option.litresPerTick))
            .append(" L/t (")
            .append(number(option.litresPerTick * 20.0D))
            .append(" L/s)");
        if (option.type == GeneratorType.LARGE_COMBUSTION_ENGINE) out.append(
            "; outputs EV through a dynamo hatch, needs lubricant, and burns its full rate whatever the load;"
                + " 2 L/t oxygen triples its output for about twice the fuel");
        FuelChains.Chain chain = option.chain;
        if (chain == null) return out.append("; no source of it known")
            .append(option.searchCut ? " (route search stopped at its limit)" : "")
            .toString();
        Supply root = chain.root;
        out.append("; source ")
            .append(root.continuous ? "continuous" : "stock")
            .append(": ")
            .append(root.fluid)
            .append(" from ")
            .append(root.where);
        if (root.amount >= 0) out.append(", ")
            .append(root.amount)
            .append(" mB stored");
        double coverage = option.coverage();
        if (coverage >= 0.0D) out.append(", flow covers ")
            .append(Math.round(coverage * 100.0D))
            .append("% of the need");
        if (!root.continuous && root.amount > 0)
            out.append(", lasts ~" + number(root.amount / option.rootLitresPerTick() / 72000.0D) + " h at this draw");
        if (chain.steps.isEmpty()) return out.append("; burnt as it is")
            .toString();
        out.append("; chain: ")
            .append(root.fluid);
        for (int i = 0; i < chain.steps.size(); i++) out.append(" -> ")
            .append(
                chain.steps.get(i)
                    .getMachine()
                    .getRecipeMap())
            .append(" -> ")
            .append(chain.line.get(i + 1));
        out.append(" (")
            .append(number(chain.yield))
            .append(" L fuel per L ")
            .append(root.fluid)
            .append(", ")
            .append(number(option.euPerRootLitre()))
            .append(" EU per L)");
        if (!chain.missing.isEmpty()) out.append("; machines missing: ")
            .append(chain.missing);
        if (!chain.needs.isEmpty()) out.append("; also needs: ")
            .append(chain.needs);
        if (!chain.uses.isEmpty()) out.append("; also uses: ")
            .append(chain.uses);
        if (!chain.unchecked.isEmpty()) out.append("; not checked (search limit): ")
            .append(chain.unchecked);
        if (option.searchCut) out.append("; route search stopped at its limit, so a better chain may exist");
        return out.toString();
    }

    /** Generators of the base that do not fit the line as they are. */
    private static String otherGenerators(List<Generator> present, int tier) {
        Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        for (Generator generator : present) {
            if (generator.tier == tier) continue;
            String key = PowerTiers.name(generator.tier) + " "
                + generator.type.label()
                + (generator.tier > tier ? " (too high a voltage without a transformer)"
                    : " (too low a voltage for this tier)");
            Integer count = counts.get(key);
            counts.put(key, Integer.valueOf(count == null ? 1 : count.intValue() + 1));
        }
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, Integer> entry : counts.entrySet())
            out.append(out.length() == 0 ? "also present: " : ", ")
                .append(entry.getValue())
                .append("x ")
                .append(entry.getKey());
        return out.toString();
    }

    private static String number(double value) {
        return value >= 100.0D ? String.valueOf(Math.round(value))
            : String.format(Locale.ROOT, "%.2f", value)
                .replaceAll("\\.?0+$", "");
    }
}
