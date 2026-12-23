package dev.nottambok.gtnhaibot.client.build;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import dev.nottambok.gtnhaibot.client.build.Placement.Kind;
import dev.nottambok.gtnhaibot.client.crafting.Fluids;
import dev.nottambok.gtnhaibot.client.crafting.IngredientRequirement;
import dev.nottambok.gtnhaibot.client.crafting.MachineRecipe;
import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.line.LineDesign;
import dev.nottambok.gtnhaibot.client.power.GeneratorType;
import dev.nottambok.gtnhaibot.client.power.PowerPlanner;
import dev.nottambok.gtnhaibot.client.power.PowerTiers;

/**
 * Lays a designed line out as one strip of single-block machines on a flat floor. The layout follows from how
 * GTNH 5.09.51 blocks behave:
 *
 * <ul>
 * <li>A basic machine takes nothing, neither items, fluid nor power, on its main face, the one turned to the player who
 * placed it (MTEBasicMachine.mMainFacing, horizontal only). Its front, which a wrench turns, is its output side: with
 * auto-output on it pushes into whatever is there, and takes no items or fluid from there. All other sides take items,
 * fluid and power.</li>
 * <li>A pipe or cable connects only to the block it is placed against. Every further side takes a wrench on a pipe and
 * a wire cutter on a cable (MetaPipeEntity.connect).</li>
 * <li>A generator puts out one amp, only through its front, and takes fuel on every side.</li>
 * <li>A chest does not push items out. A Chest Buffer does, from the side opposite its front, without power. A Super
 * Tank does with a pump module as a cover, which pushes out of the block it is on unless set otherwise.</li>
 * <li>A cable burns above its amps and takes its loss off the voltage of every packet, so the line runs on one cable
 * that carries every generator's amp, with generators enough to make up the loss.</li>
 * </ul>
 *
 * The strip runs along x. Seen from above, with north at the top:
 *
 * <pre>
 *   buffers    [T]              [B][B]            loaded by the player from the north
 *   inputs     =====            =========         pipe, along the group's north side
 *   machines   [G][G]   [M][M]  = [M][M][M][C]    power cable on top of all of them
 *   outputs             =========                 pipe, along the group's south side
 * </pre>
 *
 * A single machine fed by a single machine or only by raw inputs needs no pipe: it stands right after the one that
 * feeds it, which outputs east into it, and its buffer or tank stands against it. Otherwise the feeding machines output
 * south into a pipe that turns north past the last of them and runs along the machines it feeds. An item waits in the
 * pipe it entered by until a machine takes it, so each kind of item enters a pipe network at a pipe of its own and
 * cannot block the others.
 *
 * <p>
 * Every pipe and cable may connect to every block of the plan it touches that it can connect to: the layout keeps
 * apart what must not be joined. A machine's {@link Placement#facing} is its main face, set by how it is placed, and
 * its {@link Placement#outputSide} its front, set with a wrench; any other block's facing is its front.
 */
public final class BuildPlanner {

    /** Why a line cannot be laid out, for the player. */
    public static final class Refusal extends Exception {

        private static final long serialVersionUID = 1L;

        Refusal(String reason) {
            super(reason);
        }
    }

    /** Something to tell the player, about a place in the plan or, when x is negative, the whole of it. */
    private static final class Note {

        final String text;
        final int x, z;

        Note(String text, int x, int z) {
            this.text = text;
            this.x = x;
            this.z = z;
        }
    }

    /** A line laid out from the corner of its box, which has a margin of air around and above the placements. */
    public static final class Layout {

        public final int width, depth;
        final List<Placement> placements;
        private final List<Note> notes;
        /** With places in the layout, on its floor. */
        private final List<Station> stations;
        /** The fuel burnt. */
        public final String fuel;

        private Layout(int width, int depth, List<Placement> placements, List<Note> notes, List<Station> stations,
            String fuel) {
            this.width = width;
            this.depth = depth;
            this.placements = placements;
            this.notes = notes;
            this.stations = stations;
            this.fuel = fuel;
        }
    }

    /** The machines of one step, standing side by side. */
    private static final class Group {

        final LineDesign.Step step;
        final int firstX, count;
        /** Whether a pipe runs along its north side. */
        final boolean piped;
        /** Whether something feeds it from the west. */
        final boolean fedFromWest;

        Group(LineDesign.Step step, int firstX, int count, boolean piped, boolean fedFromWest) {
            this.step = step;
            this.firstX = firstX;
            this.count = count;
            this.piped = piped;
            this.fedFromWest = fedFromWest;
        }

        int lastX() {
            return firstX + count - 1;
        }
    }

    /** Layers of the box: the blocks on the floor, the cable on them, and air to reach the cable. */
    public static final int HEIGHT = 3;
    static final int MAX_MACHINES = 12;
    static final int MAX_GENERATORS = 8;
    /** The longest strip, margin included, that still finds room within the site finder's radius. */
    static final int MAX_WIDTH = 40;
    private static final int MARGIN = 1;
    /** Rows of the strip, by z. */
    private static final int BUFFERS = -2, INPUTS = -1, MACHINES = 0, OUTPUTS = 1;
    private static final int UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;

    private final LineDesign design;
    private final Parts parts;
    private final LineDesign.Names names;
    private final Map<Integer, LineDesign.Step> steps = new LinkedHashMap<Integer, LineDesign.Step>();
    private final List<Placement> machines = new ArrayList<Placement>();
    private final List<Placement> storage = new ArrayList<Placement>();
    private final List<int[]> itemPipes = new ArrayList<int[]>();
    /** Pipe cells by the fluid they carry. */
    private final Map<String, List<int[]>> fluidPipes = new LinkedHashMap<String, List<int[]>>();
    private final List<Placement> covers = new ArrayList<Placement>();
    private final List<Note> notes = new ArrayList<Note>();
    private final List<Station> stations = new ArrayList<Station>();
    /** The first free column. */
    private int cursor;

    private BuildPlanner(LineDesign design, Parts parts, LineDesign.Names names) {
        this.design = design;
        this.parts = parts;
        this.names = names;
    }

    /** Lays the line out with the best power option it can use, or says why it cannot. */
    public static Layout layout(LineDesign design, List<PowerPlanner.Option> power, Parts parts, LineDesign.Names names)
        throws Refusal {
        return new BuildPlanner(design, parts, names).layOut(power);
    }

    private Layout layOut(List<PowerPlanner.Option> power) throws Refusal {
        check();
        LineDesign.Step target = design.steps.get(0);
        Group last = place(target);
        boolean fluid = Fluids.isFluid(target.key);
        StackKey store = fluid ? need(parts.tank, "Super Tank") : parts.chest;
        // A tank takes no fluid through its front, so that faces away from the line.
        int storeX = last.lastX() + 1;
        int storeZ = last.count == 1 ? MACHINES : OUTPUTS;
        storage.add(block(Kind.STORAGE, store, storeX, storeZ, fluid ? SOUTH : -1, "output of the line"));
        Map<StackKey, Double> made = new LinkedHashMap<StackKey, Double>();
        made.put(target.key, design.perMinute);
        for (Map.Entry<StackKey, Double> byproduct : target.byproducts.entrySet())
            made.putIfAbsent(byproduct.getKey(), byproduct.getValue());
        stations.add(new Station(Station.Role.OUTPUT, storeX, 0, storeZ, made));
        if (last.count == 1) stand(last, EAST);
        else {
            stand(last, SOUTH);
            for (int x = last.firstX; x <= last.lastX(); x++) pipe(target.key, x, OUTPUTS);
        }
        notes.add(new Note("the finished " + label(target.key) + " collects in the block", storeX, storeZ));
        // East to west, as machines facing west are placed by a player standing west of them.
        Collections.sort(machines, new Comparator<Placement>() {

            @Override
            public int compare(Placement a, Placement b) {
                return Integer.compare(b.x, a.x);
            }
        });
        List<Placement> placements = new ArrayList<Placement>(machines);
        placements.addAll(storage);
        placements.addAll(pipes());
        placements.addAll(covers);
        String fuel = power(power, placements);
        return finish(placements, fuel);
    }

    /** Refuses what this first version does not build. */
    private void check() throws Refusal {
        if (design.failure != null) throw new Refusal(design.failure);
        int total = 0;
        Map<Integer, Integer> consumers = new LinkedHashMap<Integer, Integer>();
        Set<Integer> tiers = new LinkedHashSet<Integer>();
        for (LineDesign.Step step : design.steps) {
            steps.put(step.number, step);
            String name = name(step);
            if ("crafting".equals(step.station)) throw new Refusal(
                name + " is made in a crafting grid; make it by hand or with autocrafting, stock it, and plan again");
            if (step.groups.isEmpty()) throw new Refusal(
                name + " needs plain furnaces; plan at a voltage with an electric furnace, or smelt a stock of it first");
            MachineRecipe recipe = step.recipe.getMachine();
            if (recipe != null && recipe.needsCleanroom())
                throw new Refusal(name + " needs a cleanroom, which the player has to build and run it in");
            for (LineDesign.Group group : step.groups) {
                if (group.kind == null)
                    throw new Refusal(name + " uses a machine that already stands elsewhere in the base");
                if (group.kind.multiblock) throw new Refusal(
                    name + " needs the multiblock "
                        + group.name
                        + "; only single-block machines can be planned, so the player has to build it, make a stock of"
                        + " its product, and plan again");
                if (group.kind.item == null) throw new Refusal("the item of " + group.name + " is unknown");
                tiers.add(group.tier);
                total += group.count;
            }
            if (!Fluids.isFluid(step.key) && step.recipe.getOutputContainer() != null) throw new Refusal(
                name + " is a fluid filled into containers; plan a line for the fluid itself and fill them by hand");
            if (feedsItself(step)) throw new Refusal(
                name + " takes some of its own output back, which needs a loop the player has to build");
            for (StackKey byproduct : step.byproducts.keySet())
                if (step.number != 1 || Fluids.isFluid(byproduct) || Fluids.isFluid(step.key)) throw new Refusal(
                    name + " also makes "
                        + label(byproduct)
                        + ", which would block the line without sorting the player has to build");
            for (Integer from : sources(step)) {
                Integer known = consumers.get(from);
                consumers.put(from, known == null ? 1 : known + 1);
            }
        }
        for (Map.Entry<Integer, Integer> entry : consumers.entrySet()) if (entry.getValue() > 1) throw new Refusal(
            name(steps.get(entry.getKey())) + " feeds several steps, which needs a split the player has to build;"
                + " stock it first and plan again");
        if (tiers.size() > 1) {
            StringBuilder mixed = new StringBuilder();
            for (Integer tier : tiers) mixed.append(mixed.length() == 0 ? "" : " and ")
                .append(PowerTiers.name(tier));
            throw new Refusal(
                "the line mixes " + mixed
                    + " machines, which must not share a cable; plan it at a lower voltage, or plan the steps of each"
                    + " tier as lines of their own");
        }
        if (total > MAX_MACHINES) throw new Refusal(
            "the line needs " + total
                + " machines and at most "
                + MAX_MACHINES
                + " can be planned; ask for less a minute");
    }

    /** The numbers of the steps that feed the step. */
    private static Set<Integer> sources(LineDesign.Step step) {
        Set<Integer> from = new LinkedHashSet<Integer>();
        for (LineDesign.Flow flow : step.inputs) if (flow.fromStep > 0) from.add(flow.fromStep);
        return from;
    }

    private static boolean feedsItself(LineDesign.Step step) {
        for (IngredientRequirement ingredient : step.recipe.getCombinedIngredients()) if (ingredient.isConsumed())
            for (StackKey item : ingredient.getAlternatives()) if (item.matches(step.key)) return true;
        MachineRecipe recipe = step.recipe.getMachine();
        String fluid = Fluids.fluidOf(step.key);
        if (recipe != null && fluid != null)
            for (MachineRecipe.Fluid input : recipe.getFluidInputs()) if (fluid.equals(input.getName())) return true;
        return false;
    }

    /** Places the step's machines east of the steps that feed it. The step it feeds decides which way they output. */
    private Group place(LineDesign.Step step) throws Refusal {
        Set<StackKey> rawItems = new LinkedHashSet<StackKey>();
        Set<StackKey> rawFluids = new LinkedHashSet<StackKey>();
        boolean items = false, fluids = false;
        for (LineDesign.Flow flow : step.inputs) {
            boolean fluid = Fluids.isFluid(flow.key);
            items |= !fluid;
            fluids |= fluid;
            if (flow.fromStep == 0) (fluid ? rawFluids : rawItems).add(flow.key);
        }
        List<LineDesign.Step> feeding = new ArrayList<LineDesign.Step>();
        int mustBeFirst = 0;
        for (Integer from : sources(step)) {
            LineDesign.Step source = steps.get(from);
            // The pipe of the feeding steps runs past all but the first, so only that one may have a feed or a tank
            // of its own in the pipe's way.
            boolean first = !sources(source).isEmpty() || hasRaw(source, true) && hasRaw(source, false);
            if (first) mustBeFirst++;
            feeding.add(first ? 0 : feeding.size(), source);
        }
        if (mustBeFirst > 1) throw new Refusal(
            name(step) + " joins several branches of several steps each; stock what one of them makes and plan again");
        List<Group> sources = new ArrayList<Group>();
        for (LineDesign.Step source : feeding) sources.add(place(source));
        int count = 0;
        for (LineDesign.Group group : step.groups) count += group.count;
        Group source = sources.size() == 1 ? sources.get(0) : null;
        boolean north = !rawItems.isEmpty() || source != null && !rawFluids.isEmpty();
        boolean direct = count == 1 && (sources.isEmpty() || source != null && source.count == 1
        // What stands north of this machine would touch the pipe north of the one before it.
            && !(source.piped && north)
            && (rawItems.isEmpty() || rawFluids.isEmpty()));
        Group group = direct ? placeDirect(step, source, rawItems, rawFluids)
            : placePiped(step, count, sources, rawItems, rawFluids, items && fluids);
        cursor = group.lastX() + 2;
        describe(group);
        return group;
    }

    private static boolean hasRaw(LineDesign.Step step, boolean fluid) {
        for (LineDesign.Flow flow : step.inputs)
            if (flow.fromStep == 0 && Fluids.isFluid(flow.key) == fluid) return true;
        return false;
    }

    /** One machine against the one that feeds it, if any, with its raw inputs against its other sides. */
    private Group placeDirect(LineDesign.Step step, Group source, Set<StackKey> rawItems, Set<StackKey> rawFluids)
        throws Refusal {
        boolean tankWest = source == null && !rawItems.isEmpty() && !rawFluids.isEmpty();
        int x = source != null ? source.lastX() + 1 : cursor + (tankWest ? 1 : 0);
        if (source != null) stand(source, EAST);
        if (!rawItems.isEmpty()) buffer(rawItems, x, INPUTS, step);
        // A single-block machine has one tank for fluid it takes (MachineCatalog), so there is one at most.
        for (StackKey fluid : rawFluids) {
            if (tankWest) tank(fluid, x - 1, MACHINES, EAST, name(step));
            else tank(fluid, x, INPUTS, SOUTH, name(step));
        }
        return new Group(step, x, 1, false, source != null || tankWest);
    }

    /** Machines side by side along a pipe that carries all they take. */
    private Group placePiped(LineDesign.Step step, int count, List<Group> sources, Set<StackKey> rawItems,
        Set<StackKey> rawFluids, boolean mixed) throws Refusal {
        if (mixed) throw new Refusal(
            name(step) + " takes both items and a fluid in "
                + (count > 1 ? count + " machines" : "a machine other machines feed by pipe")
                + ", and one pipe cannot carry both; ask for less a minute, or stock what feeds it and plan again");
        // Some machines, such as a rock breaker, may take nothing that is used up.
        if (step.inputs.isEmpty()) return new Group(step, cursor, count, false, false);
        StackKey carried = step.inputs.get(0).key;
        int start = cursor;
        if (!sources.isEmpty()) {
            int turn = sources.get(sources.size() - 1)
                .lastX() + 2;
            for (Group source : sources) stand(source, SOUTH);
            for (int x = sources.get(0).firstX; x <= turn; x++) pipe(carried, x, OUTPUTS);
            pipe(carried, turn, MACHINES);
            pipe(carried, turn, INPUTS);
            pipe(carried, turn + 1, INPUTS);
            start = turn + 2;
        }
        // Each raw item enters by a pipe of its own, so more of them than machines lengthen the pipe.
        int first = start + Math.max(0, rawItems.size() - count);
        for (int x = start; x < first + count; x++) pipe(carried, x, INPUTS);
        int x = start;
        for (StackKey item : rawItems) buffer(Collections.singleton(item), x++, BUFFERS, step);
        for (StackKey fluid : rawFluids) tank(fluid, x++, BUFFERS, SOUTH, name(step));
        return new Group(step, first, count, true, false);
    }

    /** Places the group's machines, outputting to the side. */
    private void stand(Group group, int output) {
        // The main face takes nothing in, so it goes where nothing comes from.
        int main = output == EAST ? SOUTH : group.fedFromWest ? EAST : WEST;
        Map<String, Boolean> settings = Collections
            .singletonMap(Fluids.isFluid(group.step.key) ? "fluidAutoOutput" : "itemAutoOutput", Boolean.TRUE);
        int x = group.firstX, number = 1;
        for (LineDesign.Group kind : group.step.groups) for (int i = 0; i < kind.count; i++) machines.add(
            new Placement(
                Kind.MACHINE,
                kind.kind.item,
                x++,
                0,
                MACHINES,
                main,
                output,
                -1,
                settings,
                "step #" + group.step.number + " " + kind.name + " " + number++ + " of " + group.count));
    }

    /** What the player has to put into the group's machines by hand. */
    private void describe(Group group) {
        String machines = (group.count == 1 ? "the machine" : "each of the " + group.count + " machines") + " of step #"
            + group.step.number;
        MachineRecipe recipe = group.step.recipe.getMachine();
        if (recipe != null && recipe.getCircuit() > 0) notes
            .add(new Note("set programmed circuit " + recipe.getCircuit() + " in " + machines, group.firstX, MACHINES));
        for (StackKey kept : group.step.kept) notes.add(
            new Note("put one " + label(kept) + " in " + machines + "; it is not used up", group.firstX, MACHINES));
    }

    /** A Chest Buffer of the line's own tier, so the line's cable is safe for it wherever the player extends that. */
    private void buffer(Set<StackKey> items, int x, int z, LineDesign.Step step) throws Refusal {
        int tier = design.dominantTier();
        double rate = 0.0D;
        Map<StackKey, Double> taken = new LinkedHashMap<StackKey, Double>();
        for (LineDesign.Flow flow : step.inputs) {
            if (flow.fromStep != 0 || !items.contains(flow.key)) continue;
            rate += flow.perMinute;
            Double known = taken.get(flow.key);
            taken.put(flow.key, flow.perMinute + (known == null ? 0.0D : known));
        }
        int most = Parts.bufferItemsPerMinute(tier, items.size());
        StringBuilder load = new StringBuilder();
        for (StackKey item : items) load.append(load.length() == 0 ? "" : ", ")
            .append(label(item));
        String buffer = PowerTiers.name(tier) + " Chest Buffer";
        if (rate > most) throw new Refusal(
            name(step) + " takes "
                + String.format(Locale.ROOT, "%.0f", rate)
                + " a minute of "
                + load
                + " and an "
                + buffer
                + " moves at most "
                + most
                + "; ask for less a minute");
        storage.add(
            new Placement(
                Kind.STORAGE,
                need(parts.buffer(tier), buffer),
                x,
                0,
                z,
                NORTH,
                SOUTH,
                -1,
                null,
                "input of step #" + step.number + ": " + load));
        stations.add(new Station(Station.Role.INPUT, x, 0, z, taken));
        notes.add(new Note("load " + load + " into the " + buffer, x, z));
    }

    /** A tank with a pump that pushes its fluid out of the side. */
    private void tank(StackKey fluid, int x, int z, int side, String what) throws Refusal {
        double rate = 0.0D;
        for (LineDesign.Raw raw : design.raws) if (raw.key.equals(fluid)) rate = raw.perMinute / 1200.0D;
        if (rate > Parts.PUMP_LITRES_PER_TICK) throw new Refusal(
            what + " takes more "
                + label(fluid)
                + " than the "
                + Parts.PUMP_LITRES_PER_TICK
                + " L/t of an LV pump; ask for less a minute");
        storage.add(block(Kind.STORAGE, need(parts.tank, "Super Tank"), x, z, -1, "input of " + what));
        covers.add(pump(x, z, side, label(fluid)));
        stations.add(new Station(Station.Role.INPUT, x, 0, z, Collections.singletonMap(fluid, rate * 1200.0D)));
        notes.add(new Note("fill the Super Tank with " + label(fluid) + " by hand or by a pipe", x, z));
    }

    private Placement pump(int x, int z, int side, String fluid) throws Refusal {
        return new Placement(
            Kind.COVER,
            need(parts.pump, "LV Electric Pump"),
            x,
            0,
            z,
            -1,
            -1,
            side,
            null,
            "pump " + fluid + " out of its tank");
    }

    private static Placement block(Kind kind, StackKey item, int x, int z, int facing, String purpose) {
        return new Placement(kind, item, x, 0, z, facing, -1, -1, null, purpose);
    }

    private void pipe(StackKey carried, int x, int z) {
        String fluid = Fluids.fluidOf(carried);
        List<int[]> cells = itemPipes;
        if (fluid != null) {
            cells = fluidPipes.get(fluid);
            if (cells == null) fluidPipes.put(fluid, cells = new ArrayList<int[]>());
        }
        cells.add(new int[] { x, z });
    }

    private List<Placement> pipes() throws Refusal {
        List<Placement> out = new ArrayList<Placement>();
        if (!itemPipes.isEmpty()) {
            StackKey pipe = need(parts.itemPipe(itemPipes.size()), "item pipe");
            for (int[] at : itemPipes) out.add(block(Kind.ITEM_PIPE, pipe, at[0], at[1], -1, "item pipe"));
        }
        for (Map.Entry<String, List<int[]>> run : fluidPipes.entrySet()) {
            double rate = 0.0D;
            for (LineDesign.Step step : design.steps) for (LineDesign.Flow flow : step.inputs) if (run.getKey()
                .equals(Fluids.fluidOf(flow.key))) rate = Math.max(rate, flow.perMinute / 1200.0D);
            if (run.getKey()
                .equals(Fluids.fluidOf(design.target))) rate = Math.max(rate, design.perMinute / 1200.0D);
            fluidRun(out, run.getKey(), rate, run.getValue());
        }
        return out;
    }

    private void fluidRun(List<Placement> out, String fluid, double litresPerTick, List<int[]> cells) throws Refusal {
        StackKey pipe = need(parts.fluidPipe(fluid, litresPerTick, cells.size()), "fluid pipe that holds " + fluid);
        for (int[] at : cells) out.add(block(Kind.FLUID_PIPE, pipe, at[0], at[1], -1, fluid + " pipe"));
    }

    /**
     * Adds the generators at the strip's west end, their fuel, and the cable, whose piece between the generators and
     * the line goes in last so nothing is powered before all of it stands. Returns the fuel.
     */
    private String power(List<PowerPlanner.Option> options, List<Placement> placements) throws Refusal {
        int west = Integer.MAX_VALUE;
        for (Placement placement : placements) west = Math.min(west, placement.x);
        int east = machines.get(0).x;
        int tier = design.dominantTier();
        long voltage = PowerTiers.voltage(tier), peak = design.peak();
        PowerPlanner.Option option = null;
        StackKey generator = null;
        Parts.Cable cable = null;
        int count = 0;
        double litresPerTick = 0.0D;
        String problem = "no single-block fuel generator puts out " + PowerTiers.describe(tier)
            + "; the player has to power such a line with a multiblock or a transformer";
        for (PowerPlanner.Option candidate : options) {
            if (candidate.tier != tier || candidate.type == GeneratorType.LARGE_COMBUSTION_ENGINE) continue;
            generator = parts.generator(candidate.type, tier);
            if (generator == null) continue;
            for (count = candidate.count; count <= MAX_GENERATORS; count++) {
                int length = east - west + 1 + 1 + count;
                cable = parts.cable(voltage, count, length);
                // Each generator's amp reaches the far machine weakened by every cable on the way.
                if (cable != null && count * (voltage - cable.loss * length) >= peak) break;
            }
            if (count > MAX_GENERATORS) {
                problem = "powering " + peak
                    + " EU/t takes more than "
                    + MAX_GENERATORS
                    + " generators, or no insulated "
                    + PowerTiers.name(tier)
                    + " cable carries it; ask for less a minute";
                continue;
            }
            litresPerTick = voltage * count / candidate.euPerLitre;
            if (litresPerTick <= Parts.PUMP_LITRES_PER_TICK) {
                option = candidate;
                break;
            }
            problem = "the generators burn more " + candidate.fuel + " than an LV pump moves; ask for less a minute";
        }
        if (option == null) throw new Refusal(problem);
        int link = west - 1, lastGenerator = link - 1, firstGenerator = link - count;
        String name = PowerTiers.name(tier) + " " + option.type.label();
        for (int x = firstGenerator; x <= lastGenerator; x++) placements.add(
            new Placement(
                Kind.GENERATOR,
                generator,
                x,
                0,
                MACHINES,
                UP,
                UP,
                -1,
                null,
                name + " " + (x - firstGenerator + 1) + " of " + count));
        int tankZ = count == 1 ? INPUTS : BUFFERS;
        placements.add(
            block(Kind.STORAGE, need(parts.tank, "Super Tank"), firstGenerator, tankZ, -1, "fuel: " + option.fuel));
        if (count > 1) {
            List<int[]> cells = new ArrayList<int[]>();
            for (int x = firstGenerator; x <= lastGenerator; x++) cells.add(new int[] { x, INPUTS });
            fluidRun(placements, option.fuel, litresPerTick, cells);
        }
        placements.add(pump(firstGenerator, tankZ, SOUTH, option.fuel));
        stations.add(
            new Station(
                Station.Role.FUEL,
                firstGenerator,
                0,
                tankZ,
                Collections.singletonMap(Fluids.bulk(option.fuel), litresPerTick * 1200.0D)));
        for (int x = east; x >= west; x--) placements.add(cable(cable, x, "power cable"));
        for (int x = firstGenerator; x <= lastGenerator; x++)
            placements.add(cable(cable, x, "power cable of the generators"));
        placements.add(cable(cable, link, "connects the generators to the line"));
        notes
            .add(
                0,
                new Note(
                    "fuel: fill the Super Tank with " + option.fuel
                        + " by hand, or connect the base's supply to it by a pipe; at full load it burns "
                        + String.format(Locale.ROOT, "%.1f", litresPerTick * 20.0D)
                        + " L/s"
                        + (option.hasSource() ? "" : "; the base has no known source of it")
                        + (option.processingSteps() > 0 ? "; it has to be made from " + option.rootFluid() + " first"
                            : ""),
                    firstGenerator,
                    tankZ));
        return option.fuel;
    }

    private static Placement cable(Parts.Cable cable, int x, String purpose) {
        return new Placement(Kind.CABLE, cable.item, x, 1, MACHINES, -1, -1, -1, null, purpose);
    }

    /** Moves the strip into a box with the margin around it. */
    private Layout finish(List<Placement> placements, String fuel) throws Refusal {
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (Placement placement : placements) {
            minX = Math.min(minX, placement.x);
            maxX = Math.max(maxX, placement.x);
            minZ = Math.min(minZ, placement.z);
            maxZ = Math.max(maxZ, placement.z);
        }
        int width = maxX - minX + 1 + 2 * MARGIN;
        if (width > MAX_WIDTH) throw new Refusal(
            "the line would be " + width
                + " blocks long and at most "
                + MAX_WIDTH
                + " can be planned; ask for less a"
                + " minute, or stock an intermediate and plan again");
        List<Placement> moved = new ArrayList<Placement>();
        for (Placement placement : placements) moved.add(
            at(
                placement,
                placement.x - minX + MARGIN,
                placement.y,
                placement.z - minZ + MARGIN,
                placement.facing,
                placement.outputSide,
                placement.side));
        List<Note> movedNotes = new ArrayList<Note>();
        for (Note note : notes) movedNotes.add(new Note(note.text, note.x - minX + MARGIN, note.z - minZ + MARGIN));
        List<Station> movedStations = new ArrayList<Station>();
        for (Station station : stations)
            movedStations.add(station.at(station.x - minX + MARGIN, station.y, station.z - minZ + MARGIN));
        for (LineDesign.Raw raw : design.raws)
            if (raw.source == LineDesign.Source.MISSING || raw.source == LineDesign.Source.SHORT) movedNotes
                .add(new Note("the base " + (raw.stock > 0L ? "is short of " : "has no ") + label(raw.key), -1, -1));
        movedNotes.add(
            new Note(
                "to go on with a stopped build, switch its machines and generators off first; the bot then sets every"
                    + " planned block back as planned, undoing changes made to them by hand",
                -1,
                -1));
        return new Layout(width, maxZ - minZ + 1 + 2 * MARGIN, moved, movedNotes, movedStations, fuel);
    }

    private static Placement at(Placement placement, int x, int y, int z, int facing, int outputSide, int side) {
        return new Placement(
            placement.kind,
            placement.item,
            x,
            y,
            z,
            facing,
            outputSide,
            side,
            placement.settings,
            placement.purpose);
    }

    /** The layout as a plan at the site. */
    public static BuildPlan plan(String id, LineDesign design, Layout layout, SiteFinder.Site site, int dimension,
        Parts parts, LineDesign.Names names) {
        List<Placement> placements = new ArrayList<Placement>();
        Map<StackKey, Integer> materials = new LinkedHashMap<StackKey, Integer>();
        Map<Kind, Integer> kinds = new LinkedHashMap<Kind, Integer>();
        for (Placement local : layout.placements) {
            int[] at = world(layout, site, local.x, local.z);
            placements.add(
                at(
                    local,
                    at[0],
                    site.y + local.y,
                    at[1],
                    turn(site, local.facing),
                    turn(site, local.outputSide),
                    turn(site, local.side)));
            add(materials, local.item);
            add(kinds, local.kind);
        }
        List<String> notes = new ArrayList<String>();
        for (Note note : layout.notes) {
            int[] at = note.x < 0 ? null : world(layout, site, note.x, note.z);
            notes.add(at == null ? note.text : note.text + " (" + at[0] + "," + site.y + "," + at[1] + ")");
        }
        List<Station> stations = new ArrayList<Station>();
        for (Station station : layout.stations) {
            int[] at = world(layout, site, station.x, station.z);
            stations.add(station.at(at[0], site.y + station.y, at[1]));
        }
        int maxX = site.x + (site.turned ? layout.depth : layout.width) - 1;
        int maxY = site.y + HEIGHT - 1;
        int maxZ = site.z + (site.turned ? layout.width : layout.depth) - 1;
        String area = site.x + "," + site.y + "," + site.z + " to " + maxX + "," + maxY + "," + maxZ;
        StringBuilder out = new StringBuilder("BUILD PLAN ").append(id)
            .append(": nothing is built yet; the player must approve it with /gtnhbot approve ")
            .append(id)
            .append(" in the game's chat before buildLine")
            .append(BuildPlan.PART)
            .append(name(design.target, names))
            .append(' ')
            .append(String.format(Locale.ROOT, "%.0f", design.perMinute))
            .append("/min at ")
            .append(PowerTiers.describe(design.dominantTier()))
            .append(", up to ")
            .append(design.peak())
            .append(" EU/t | area ")
            .append(area)
            .append(" in dimension ")
            .append(dimension)
            .append("; blocks go only into air inside it | places:");
        String separator = " ";
        for (Map.Entry<Kind, Integer> kind : kinds.entrySet()) {
            out.append(separator)
                .append(kind.getValue())
                .append(' ')
                .append(
                    kind.getKey()
                        .name()
                        .toLowerCase(Locale.ROOT)
                        .replace('_', ' '));
            separator = ", ";
        }
        List<String> details = new ArrayList<String>();
        for (Map.Entry<StackKey, Integer> material : materials.entrySet()) {
            int stored = parts.stored(material.getKey());
            details.add(
                "needs " + material.getValue()
                    + "x "
                    + name(material.getKey(), names)
                    + " ["
                    + material.getKey()
                        .canonical()
                    + "]"
                    + (stored >= material.getValue() ? " (in stock)" : " (" + stored + " in stock)"));
        }
        details.add("tools: a wrench for output sides and pipes, a wire cutter to join the cables");
        details.addAll(notes);
        for (String detail : details) out.append(BuildPlan.PART)
            .append(detail);
        return new BuildPlan(
            id,
            dimension,
            site.x,
            site.y,
            site.z,
            maxX,
            maxY,
            maxZ,
            placements,
            materials,
            notes,
            stations,
            out.toString());
    }

    /** The world x and z of a layout's column; a turned layout runs south instead of east. */
    private static int[] world(Layout layout, SiteFinder.Site site, int x, int z) {
        return site.turned ? new int[] { site.x + layout.depth - 1 - z, site.z + x }
            : new int[] { site.x + x, site.z + z };
    }

    /** The side after the layout's quarter turn clockwise: north to east to south to west. */
    private static int turn(SiteFinder.Site site, int side) {
        if (!site.turned) return side;
        switch (side) {
            case NORTH:
                return EAST;
            case EAST:
                return SOUTH;
            case SOUTH:
                return WEST;
            case WEST:
                return NORTH;
            default:
                return side;
        }
    }

    private static <T> void add(Map<T, Integer> counts, T key) {
        Integer known = counts.get(key);
        counts.put(key, known == null ? 1 : known + 1);
    }

    private static StackKey need(StackKey item, String what) throws Refusal {
        if (item == null) throw new Refusal("no " + what + " was found in this pack");
        return item;
    }

    private String name(LineDesign.Step step) {
        return "step #" + step.number + " (" + label(step.key) + ")";
    }

    private String label(StackKey key) {
        return name(key, names);
    }

    private static String name(StackKey key, LineDesign.Names names) {
        String fluid = Fluids.fluidOf(key);
        if (fluid != null) return fluid;
        String name = names == null ? null : names.of(key);
        return name == null ? key.canonical() : name;
    }
}
