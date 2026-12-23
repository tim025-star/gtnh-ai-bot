package dev.nottambok.gtnhaibot.client.line;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import dev.nottambok.gtnhaibot.client.crafting.CraftPlanner;
import dev.nottambok.gtnhaibot.client.crafting.Fluids;
import dev.nottambok.gtnhaibot.client.crafting.RecipeDefinition;
import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.power.PowerTiers;

/** A designed production line: its steps, what flows between them, and what it takes from the base. */
public final class LineDesign {

    /** Display names for the text; null when an item has none known. */
    public interface Names {

        String of(StackKey key);
    }

    /** Identical machines doing a share of a step's crafts: new ones to obtain, or one the base already has. */
    public static final class Group {

        public final String name;
        /** The kind of a new machine; null for one of the base's. */
        public final MachineKind kind;
        /** The tier its power is drawn at: a single block's own, a multiblock's energy hatches'. */
        public final int tier;
        /** Energy hatches of a new multiblock, 0 otherwise. */
        public final int hatches;
        public final Overclock.Run run;
        public final int count;
        public final double craftsPerMinute;
        /** Where the base's machine stands, or null for new ones. */
        public final String where;

        Group(String name, MachineKind kind, int tier, int hatches, Overclock.Run run, int count,
            double craftsPerMinute, String where) {
            this.name = name;
            this.kind = kind;
            this.tier = tier;
            this.hatches = hatches;
            this.run = run;
            this.count = count;
            this.craftsPerMinute = craftsPerMinute;
            this.where = where;
        }

        /** With every machine running. */
        long peak() {
            return count * run.euPerTick;
        }

        /** With the machines running only as much as their share of the crafts needs. */
        double average() {
            return craftsPerMinute * run.durationTicks * run.euPerTick / (1200.0D * run.parallel);
        }
    }

    /** One step of the line: an item made by one recipe. */
    public static final class Step {

        public final int number;
        public final StackKey key;
        public final RecipeDefinition recipe;
        /** The recipe map, "furnace" or "crafting". */
        public final String station;
        /** Of the item, per minute, items or litres. */
        public final double rate;
        public final double craftsPerMinute;
        /** The machines that run it: the base's free ones first, then new ones; empty off a machine. */
        public final List<Group> groups;
        /** Plain furnaces a furnace step needs. */
        public final int furnaces;
        /** New machines at a higher tier within the cap that would need fewer, or null. */
        public final Group fewer;
        public final List<Flow> inputs;
        public final Map<StackKey, Double> byproducts;
        public final List<StackKey> kept;
        public final List<String> flags;

        Step(int number, StackKey key, RecipeDefinition recipe, String station, double rate, double craftsPerMinute,
            List<Group> groups, int furnaces, Group fewer, List<Flow> inputs, Map<StackKey, Double> byproducts,
            List<StackKey> kept, List<String> flags) {
            this.number = number;
            this.key = key;
            this.recipe = recipe;
            this.station = station;
            this.rate = rate;
            this.craftsPerMinute = craftsPerMinute;
            this.groups = groups;
            this.furnaces = furnaces;
            this.fewer = fewer;
            this.inputs = inputs;
            this.byproducts = byproducts;
            this.kept = kept;
            this.flags = flags;
        }
    }

    /** An input of a step, per minute, and the step it comes from, or 0 when the base supplies it. */
    public static final class Flow {

        public final StackKey key;
        public final double perMinute;
        public final int fromStep;

        Flow(StackKey key, double perMinute, int fromStep) {
            this.key = key;
            this.perMinute = perMinute;
            this.fromStep = fromStep;
        }
    }

    public enum Source {
        /** Stock that lasts the line {@link LinePlanner#STOCK_HOURS} hours or more. */
        STOCK,
        /** A pump, drill or pipeline. */
        CONTINUOUS,
        /** Stock that runs out sooner, with nothing in reach to make more. */
        SHORT,
        MISSING
    }

    /** Something the line takes from the base. */
    public static final class Raw {

        public final StackKey key;
        public final double perMinute;
        public final Source source;
        public final long stock;
        /** How long the stock lasts at the line's rate. */
        public final double hours;
        /** The share of the rate a continuous source's known flow covers, or -1 when unknown. */
        public final double coverage;
        /** Where a continuous source is, or why nothing makes the item. */
        public final String note;

        Raw(StackKey key, double perMinute, Source source, long stock, double hours, double coverage, String note) {
            this.key = key;
            this.perMinute = perMinute;
            this.source = source;
            this.stock = stock;
            this.hours = hours;
            this.coverage = coverage;
            this.note = note;
        }
    }

    /** New machines of one kind, tier and hatches the line needs, and how to get them. */
    public static final class MachineNeed {

        public final MachineKind kind;
        public final int tier;
        public final int hatches;
        public final int count;
        /** Machine items of the kind in storage, up to the count. */
        public final int stored;
        public final boolean recipeKnown;

        MachineNeed(MachineKind kind, int tier, int hatches, int count, int stored, boolean recipeKnown) {
            this.kind = kind;
            this.tier = tier;
            this.hatches = hatches;
            this.count = count;
            this.stored = stored;
            this.recipeKnown = recipeKnown;
        }

        public int toMake() {
            return count - stored;
        }
    }

    /** The power of the machines at one voltage tier. */
    public static final class TierPower {

        public final int tier;
        /** With every machine running. */
        public final long peak;
        /** With each machine running only as much as the rate needs. */
        public final double average;

        TierPower(int tier, long peak, double average) {
            this.tier = tier;
            this.peak = peak;
            this.average = average;
        }
    }

    public final StackKey target;
    public final double perMinute;
    public final int maxTier;
    /** The target's step first, each step before the steps feeding it. */
    public final List<Step> steps;
    public final List<Raw> raws;
    public final Map<StackKey, Double> byproducts;
    public final List<MachineNeed> machines;
    /** Whether the search stopped at its limit, so a branch may have a route it did not see. */
    public final boolean searchCut;
    /** Why the target cannot be made, or null. */
    public final String failure;

    LineDesign(StackKey target, double perMinute, int maxTier, List<Step> steps, List<Raw> raws,
        Map<StackKey, Double> byproducts, List<MachineNeed> machines, boolean searchCut, String failure) {
        this.target = target;
        this.perMinute = perMinute;
        this.maxTier = maxTier;
        this.steps = steps;
        this.raws = raws;
        this.byproducts = byproducts;
        this.machines = machines;
        this.searchCut = searchCut;
        this.failure = failure;
    }

    static LineDesign failed(StackKey target, double perMinute, int maxTier, String failure, boolean searchCut) {
        return new LineDesign(
            target,
            perMinute,
            maxTier,
            Collections.<Step>emptyList(),
            Collections.<Raw>emptyList(),
            Collections.<StackKey, Double>emptyMap(),
            Collections.<MachineNeed>emptyList(),
            searchCut,
            failure);
    }

    /** Power per voltage tier, lowest tier first. */
    public List<TierPower> power() {
        Map<Integer, double[]> byTier = new TreeMap<Integer, double[]>();
        for (Step step : steps) for (Group group : step.groups) {
            double[] power = byTier.get(group.tier);
            if (power == null) byTier.put(group.tier, power = new double[2]);
            power[0] += group.peak();
            power[1] += group.average();
        }
        List<TierPower> out = new ArrayList<TierPower>();
        for (Map.Entry<Integer, double[]> entry : byTier.entrySet())
            out.add(new TierPower(entry.getKey(), Math.round(entry.getValue()[0]), entry.getValue()[1]));
        return out;
    }

    /** The tier drawing the most at peak, or -1 when no step is powered. */
    public int dominantTier() {
        TierPower most = null;
        for (TierPower power : power()) if (most == null || power.peak > most.peak) most = power;
        return most == null ? -1 : most.tier;
    }

    /** EU/t of every machine running at once, all tiers together. */
    public long peak() {
        long peak = 0L;
        for (TierPower power : power()) peak += power.peak;
        return peak;
    }

    /** The design as text for the companion, at most about maxLength characters. */
    public String describe(int maxLength, Names names) {
        List<String> parts = new ArrayList<String>();
        parts.add(
            "LINE " + label(target, names)
                + " "
                + amount(target, perMinute)
                + "/min, machines up to "
                + PowerTiers.describe(maxTier)
                + "; steady state, chanced outputs at their average; nothing is built");
        if (failure != null) parts.add("cannot make it: " + failure);
        if (searchCut) parts.add("the search stopped at its limit, so some inputs may have routes it did not see");
        // Least needed last, as the text is cut at maxLength.
        for (Step step : steps) parts.add(step(step, names));
        for (Raw raw : raws) parts.add(raw(raw, names));
        String power = power(power());
        if (power != null) parts.add(power);
        for (MachineNeed need : machines) parts.add(machine(need));
        if (!byproducts.isEmpty()) {
            StringBuilder out = new StringBuilder("byproducts:");
            for (Map.Entry<StackKey, Double> byproduct : byproducts.entrySet()) out.append(' ')
                .append(amount(byproduct.getKey(), byproduct.getValue()))
                .append("/min ")
                .append(label(byproduct.getKey(), names))
                .append(',');
            parts.add(out.substring(0, out.length() - 1));
        }
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            String piece = out.length() == 0 ? part : " | " + part;
            if (out.length() + piece.length() > maxLength - 12) {
                out.append(" | truncated");
                break;
            }
            out.append(piece);
        }
        return out.toString();
    }

    private static String step(Step step, Names names) {
        StringBuilder out = new StringBuilder("#").append(step.number)
            .append(' ')
            .append(label(step.key, names))
            .append(' ')
            .append(amount(step.key, step.rate))
            .append("/min, ")
            .append(number(step.craftsPerMinute))
            .append(" crafts/min: ");
        if (!step.groups.isEmpty()) for (int i = 0; i < step.groups.size(); i++) out.append(i == 0 ? "" : " + ")
            .append(group(step.groups.get(i)));
        else if ("furnace".equals(step.station)) out.append(step.furnaces)
            .append("x furnace (")
            .append(number(CraftPlanner.SMELT_TICKS / 20.0D))
            .append(" s/smelt)");
        else out.append("crafting grid");
        if (step.fewer != null) out.append("; or ")
            .append(group(step.fewer));
        out.append("; in:");
        for (int i = 0; i < step.inputs.size(); i++) {
            Flow flow = step.inputs.get(i);
            out.append(i == 0 ? " " : ", ")
                .append(amount(flow.key, flow.perMinute))
                .append("/min ")
                .append(shortLabel(flow.key, names));
            if (flow.fromStep > 0) out.append(" from #")
                .append(flow.fromStep);
        }
        if (!step.byproducts.isEmpty()) {
            out.append("; also makes:");
            for (Map.Entry<StackKey, Double> byproduct : step.byproducts.entrySet()) out.append(' ')
                .append(amount(byproduct.getKey(), byproduct.getValue()))
                .append("/min ")
                .append(shortLabel(byproduct.getKey(), names));
        }
        if (!step.kept.isEmpty()) {
            out.append("; keeps in each machine:");
            for (StackKey kept : step.kept) out.append(' ')
                .append(shortLabel(kept, names));
        }
        if (!step.flags.isEmpty()) out.append("; ")
            .append(join(step.flags));
        return out.toString();
    }

    /** "2x Basic Bender (LV, 16 EU/t, 10 s/craft)", or "idle Bender at 1,2,3 (HV, ...)" for one of the base's. */
    private static String group(Group group) {
        StringBuilder out = new StringBuilder();
        if (group.where != null) out.append("idle ")
            .append(group.name)
            .append(" at ")
            .append(group.where);
        else out.append(group.count)
            .append("x ")
            .append(group.name);
        out.append(" (")
            .append(PowerTiers.name(group.tier));
        if (group.hatches > 0) out.append(", ")
            .append(group.hatches)
            .append(" energy hatch")
            .append(group.hatches > 1 ? "es" : "");
        out.append(", ")
            .append(group.run.euPerTick)
            .append(" EU/t, ")
            .append(number(group.run.durationTicks / 20.0D))
            .append(" s/craft");
        if (group.run.parallel > 1) out.append(", ")
            .append(group.run.parallel)
            .append(" parallel");
        return out.append(')')
            .toString();
    }

    private static String raw(Raw raw, Names names) {
        StringBuilder out = new StringBuilder("raw ").append(label(raw.key, names))
            .append(' ')
            .append(amount(raw.key, raw.perMinute))
            .append("/min: ");
        switch (raw.source) {
            case CONTINUOUS:
                out.append("continuous from ")
                    .append(raw.note);
                if (raw.coverage >= 0.0D) out.append(", flow covers ")
                    .append(Math.round(raw.coverage * 100.0D))
                    .append("%");
                else out.append(", flow unknown");
                break;
            case STOCK:
                out.append("stock ")
                    .append(amount(raw.key, raw.stock))
                    .append(" lasts ")
                    .append(number(raw.hours))
                    .append(" h");
                break;
            case SHORT:
                out.append("stock ")
                    .append(amount(raw.key, raw.stock))
                    .append(" lasts only ")
                    .append(number(raw.hours))
                    .append(" h and it cannot be made here: ")
                    .append(raw.note);
                break;
            default:
                out.append("MISSING: ")
                    .append(raw.note);
        }
        return out.toString();
    }

    private static String machine(MachineNeed need) {
        StringBuilder out = new StringBuilder("machines ").append(need.count)
            .append("x ")
            .append(need.kind.name)
            .append(" (")
            .append(PowerTiers.name(need.tier));
        if (need.hatches > 0) out.append(", ")
            .append(need.hatches)
            .append("x ")
            .append(PowerTiers.name(need.tier))
            .append(" energy hatch");
        out.append(")");
        if (need.stored > 0) out.append(": ")
            .append(need.stored)
            .append(" in storage");
        if (need.toMake() > 0) out.append(need.stored > 0 ? "; " : ": ")
            .append("make ")
            .append(need.toMake())
            .append(" of ")
            .append(need.kind.item)
            .append(need.recipeKnown ? " (recipe known)" : " (no recipe known)");
        return out.toString();
    }

    private static String power(List<TierPower> tiers) {
        if (tiers.isEmpty()) return null;
        StringBuilder out = new StringBuilder("power:");
        for (TierPower power : tiers) out.append(' ')
            .append(PowerTiers.name(power.tier))
            .append(" peak ")
            .append(power.peak)
            .append(" EU/t, average ")
            .append(number(power.average))
            .append(" EU/t;");
        out.append(
            tiers.size() > 1
                ? " each tier needs its own supply or a transformer, since a higher voltage explodes lower-tier machines"
                : " feed exactly this voltage, since a higher one explodes the machines");
        return out.toString();
    }

    private static String label(StackKey key, Names names) {
        String fluid = Fluids.fluidOf(key);
        if (fluid != null) return fluid;
        String name = names == null ? null : names.of(key);
        return name == null ? key.canonical() : name + " [" + key.canonical() + "]";
    }

    private static String shortLabel(StackKey key, Names names) {
        String fluid = Fluids.fluidOf(key);
        if (fluid != null) return fluid;
        String name = names == null ? null : names.of(key);
        return name == null ? key.canonical() : name;
    }

    /** "12.5" items, or "250 L" of a fluid. */
    private static String amount(StackKey key, double value) {
        return number(value) + (Fluids.isFluid(key) ? " L" : "");
    }

    private static String join(List<String> parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) out.append(out.length() == 0 ? "" : ", ")
            .append(part);
        return out.toString();
    }

    static String number(double value) {
        return value >= 100.0D ? String.valueOf(Math.round(value))
            : String.format(Locale.ROOT, "%.2f", value)
                .replaceAll("\\.?0+$", "");
    }
}
