package dev.nottambok.gtnhaibot.client.build;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.fluids.FluidStack;

import dev.nottambok.gtnhaibot.client.ContainerSync;
import dev.nottambok.gtnhaibot.client.build.BuildExecutor.Outcome;
import dev.nottambok.gtnhaibot.client.build.BuildRules.State;
import dev.nottambok.gtnhaibot.client.crafting.Fluids;
import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.machines.GregTechMachines;
import dev.nottambok.gtnhaibot.client.machines.GregTechMultiblocks;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Goal;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;
import dev.nottambok.gtnhaibot.client.navigation.PlayerNavigator;

/**
 * Looks after a line the bot built, once: checks that it still stands as built, moves what it made into storage, fills
 * its buffers and tanks from storage, and tells what keeps it from running. It opens only the line's own buffers, chest
 * and tanks and the remembered chests, takes only what the line makes out of the line, and changes no block or setting.
 */
public final class LineTender {

    /** What the bot around the tender does for it. */
    public interface Host extends WorkHost {

        enum Opening {
            WORKING,
            OPEN,
            FAILED
        }

        /**
         * Walks to the block, standing on none of those to avoid, and right-clicks it until its GUI is open and filled
         * in; another open GUI is closed.
         */
        Opening open(Pos at, Set<Pos> avoid);

        void close();

        /** The slots of the open GUI's block. */
        List<Slot> slots();

        /** Whether the open chest is one half of a double chest. */
        boolean isDoubleChest();

        /** The fluid in the open tank, or null when it is empty. */
        FluidStack tank();

        /** Puts down what the cursor holds; false when it holds nothing. */
        boolean clearCursor();

        /** Whether carrying the item would burn or irradiate the bot as it is dressed now. */
        boolean harms(StackKey item);

        /** Moves the slot's stack into the inventory. */
        void take(Slot slot);

        /** Moves up to count of the item from the inventory into the open block: how many moved, 0 for no room. */
        int put(StackKey item, int count);

        /** Remembers what the open chest holds now. */
        void remember(Pos chest);

        /** The remembered chest to store the item in, other than those tried and those of lines, or null. */
        Pos stash(StackKey item, Set<Pos> tried);

        /**
         * Starts opening nearby chests nobody has looked into, for the item or for containers of the fluid. False when
         * there are none left to try.
         */
        boolean search(StackKey item);

        /** Containers of the fluid in the inventory and the usable chests, with the litres each holds. */
        Map<StackKey, Integer> containers(String fluid);

        /** Gets ready for the next {@link #pour}. */
        void startPour();

        /**
         * Pours containers of the fluid into the open tank. Null once done, false when the host has failed the task.
         */
        Boolean pour(String fluid, int containers);

        /** Drops a line of which nothing stands any more. */
        void forget(String lineId);
    }

    private enum Stage {
        CHECK,
        COLLECT,
        STOCK,
        STOW,
        WATCH
    }

    /** How long a restocked line runs, and so the longest wait between two passes. */
    public static final int STOCK_MINUTES = TendRules.STOCK_MINUTES;

    private static final int ANSWER_TICKS = 400;
    private static final int DESCRIBE_TICKS = 100;
    private static final int MAX_TRIES = 3;
    private static final int MAX_LISTED = 8;
    /** Trips to storage for one buffer or tank, and with the output of one chest. */
    private static final int MAX_TRIPS = 6;
    /**
     * How long to watch for machines to start. A Chest Buffer may take 400 ticks to move the first stack
     * (MTEBuffer.onPostTick looks every 200, an LV one moves every 200).
     */
    private static final int WATCH_TICKS = 600;
    private static final int WATCH_INTERVAL = 10;
    /** After a pour, until the GUI shows the tank's new level. */
    private static final int LEVEL_TICKS = 10;

    private final BuiltLine line;
    private final Host host;
    private final ContainerSync sync;
    /** The blocks of the line, where the bot never stands. */
    private final Set<Pos> blocks = new HashSet<Pos>();
    private final List<Placement> machines = new ArrayList<Placement>();
    /** The machines and generators seen running in this pass. */
    private final Set<Placement> ran = new HashSet<Placement>();
    private Minecraft mc;
    private EntityClientPlayerMP player;
    private BuildWorld world;
    private Stage stage = Stage.CHECK;
    /** Where to go on once everything is stowed. */
    private Stage afterStow;
    private int answerTicks, describeTicks, watchTicks, waitTicks, age;

    /** What the bot took out of the line and storage, in this pass or an earlier one, and has not put anywhere yet. */
    private Map<StackKey, Integer> taken;
    /** The inventory before the bot's move that is not in {@link #taken} yet, or null, and which items it moves. */
    private Map<StackKey, Integer> beforeMove;
    private Predicate<StackKey> moving;
    private int station;
    /** Whether the current station has been looked into. */
    private boolean looked;
    private int trips;
    /** What the current station is short of enough to be worth a trip. */
    private final Set<StackKey> loading = new LinkedHashSet<StackKey>();
    /** What the current station takes no more of. */
    private final Set<StackKey> full = new HashSet<StackKey>();
    private int pouring, pouredFrom;
    private int lastLeft, stalls;

    private StackKey stowing;
    private Pos sink;
    /** The open chest whose contents the bot changed since it last remembered them, or null. */
    private Pos unremembered;
    private final Set<Pos> tried = new HashSet<Pos>();
    private final Set<StackKey> unstowable = new HashSet<StackKey>();

    private final Map<StackKey, Integer> stowed = new LinkedHashMap<StackKey, Integer>();
    private final Map<StackKey, Integer> restocked = new LinkedHashMap<StackKey, Integer>();
    private final List<String> levels = new ArrayList<String>();
    /** What stops the line, or soon will. */
    private final List<String> stoppers = new ArrayList<String>();
    private final List<String> warnings = new ArrayList<String>();
    private boolean stopped;
    private String message = "";

    /** What an earlier pass could not store is owed: it is still to go to storage. */
    public LineTender(BuiltLine line, Map<StackKey, Integer> owed, Host host, ContainerSync sync) {
        this.line = line;
        this.taken = new LinkedHashMap<StackKey, Integer>(owed);
        this.host = host;
        this.sync = sync;
        for (Placement placement : line.placements) {
            blocks.add(BuildRules.at(placement));
            if (placement.kind == Placement.Kind.MACHINE || placement.kind == Placement.Kind.GENERATOR)
                machines.add(placement);
        }
    }

    /** What the pass did and found once done, or why it failed. */
    public String getMessage() {
        return message;
    }

    /** Whether something keeps the line from running that the bot could not put right. */
    public boolean isStopped() {
        return stopped;
    }

    /** Whether the bot may eat now. */
    public boolean canPause() {
        return pouring == 0 && player != null && player.openContainer == player.inventoryContainer;
    }

    /** What the bot has taken for the line and still carries. */
    public Map<StackKey, Integer> carrying() {
        if (player == null) return taken;
        Map<StackKey, Integer> inventory = inventory();
        return TendRules
            .held(beforeMove == null ? taken : TendRules.account(taken, beforeMove, inventory, moving), inventory);
    }

    /** Notes that the bot is about to move the items, so that what the move changes in the inventory is its own. */
    private void move(Predicate<StackKey> items) {
        beforeMove = inventory();
        moving = items;
    }

    /** What a pass stopped now leaves in the inventory, or null. */
    public String leftBehind() {
        Map<StackKey, Integer> carrying = carrying();
        return carrying.isEmpty() ? null : "the bot still carries " + listed(carrying) + " of line " + line.id;
    }

    /** Runs one client tick of the pass. */
    public Outcome tick(Minecraft minecraft, EntityClientPlayerMP bot) {
        mc = minecraft;
        player = bot;
        if (world == null || world.world != mc.theWorld) world = new BuildWorld(mc.theWorld, line.placements);
        if (mc.theWorld.provider.dimensionId != line.dimension) return fail(
            "line " + line.id
                + " is in dimension "
                + line.dimension
                + ", but the bot is in dimension "
                + mc.theWorld.provider.dimensionId);
        if (age++ % WATCH_INTERVAL == 0) for (Placement machine : machines)
            if (GregTechMachines.isActive(world.tile(BuildRules.at(machine)))) ran.add(machine);
        if (!sync.isSettled())
            return ++answerTicks > ANSWER_TICKS ? fail("the server did not answer the bot's clicks") : Outcome.WORKING;
        answerTicks = 0;
        if (waitTicks > 0) {
            waitTicks--;
            return Outcome.WORKING;
        }
        if (pouring > 0) return pour();
        if (host.clearCursor()) return Outcome.WORKING;
        if (beforeMove != null) {
            taken = TendRules.account(taken, beforeMove, inventory(), moving);
            beforeMove = null;
        }
        switch (stage) {
            case CHECK:
                return check();
            case COLLECT:
                return collect();
            case STOCK:
                return stock();
            case STOW:
                return stow();
            default:
                return watch();
        }
    }

    // ---- the line itself ----

    /** Walks until all of the line is loaded; null once it is. */
    private Outcome approach() {
        for (Pos at : blocks) {
            if (world.isLoaded(at)) continue;
            host.progress("walking", "Walking to line " + line.id);
            PlayerNavigator.Step step = host.walk(Goal.interactOutside(at, blocks), "line " + at);
            return step == PlayerNavigator.Step.FAILED
                ? fail("cannot reach line " + line.id + ": " + host.walkFailure())
                : Outcome.WORKING;
        }
        return null;
    }

    /** Touches nothing unless every block of the line is there as the bot built it. */
    private Outcome check() {
        Outcome walking = approach();
        if (walking != null) return walking;
        for (Placement placement : line.placements) if (world.isUndescribed(placement)) {
            if (++describeTicks > DESCRIBE_TICKS)
                return fail("the server did not say what the block at " + BuildRules.at(placement) + " is");
            return Outcome.WORKING;
        }
        describeTicks = 0;
        List<String> changed = new ArrayList<String>();
        boolean standing = false;
        for (Placement placement : line.placements) {
            boolean built = world.stateOf(placement) == State.BUILT;
            standing |= built;
            if (!built) changed.add(name(placement) + " is gone or replaced");
            else if (placement.kind != Placement.Kind.COVER
                && (world.isFaceTurned(placement) || world.isFrontTurned(placement)))
                changed.add(name(placement) + " was turned");
        }
        if (!standing) {
            host.forget(line.id);
            return fail("nothing of line " + line.id + " stands any more, so the bot has forgotten it");
        }
        if (!changed.isEmpty()) return fail(
            "line " + line.id
                + " is not as the bot built it, so it left the line alone: "
                + listed(changed)
                + "; put that back by hand to have it tended");
        station = -1;
        stage = Stage.COLLECT;
        nextStation();
        return Outcome.WORKING;
    }

    /** The machines are given time to start on what they were given; the bot opens none of them. */
    private Outcome watch() {
        Outcome walking = approach();
        if (walking != null) return walking;
        if (ran.size() < machines.size() && ++watchTicks <= WATCH_TICKS) {
            if (watchTicks == 1) host.progress("watching", "Watching the machines of line " + line.id);
            return Outcome.WORKING;
        }
        List<String> off = new ArrayList<String>(), idle = new ArrayList<String>();
        boolean working = false;
        for (Placement machine : machines) {
            if (ran.contains(machine)) {
                working |= machine.kind == Placement.Kind.MACHINE;
                continue;
            }
            TileEntity tile = world.tile(BuildRules.at(machine));
            (GregTechMultiblocks.isAllowedToWork(tile) ? idle : off).add(name(machine));
        }
        if (!off.isEmpty()) stoppers.add("switched off: " + listed(off));
        if (!idle.isEmpty()) warnings.add(
            "not seen running in " + WATCH_TICKS / 20
                + " seconds: "
                + listed(idle)
                + " (a generator without fuel; a machine without power, its programmed circuit or a tool it keeps, or"
                + " still waiting for the step before)");
        stopped = !stoppers.isEmpty() && !working;
        StringBuilder text = new StringBuilder("Tended line ").append(line.id)
            .append(": stored ")
            .append(stowed.isEmpty() ? "nothing" : listed(stowed))
            .append("; loaded ")
            .append(restocked.isEmpty() ? "nothing" : listed(restocked));
        for (String level : levels) text.append("; ")
            .append(level);
        List<String> problems = new ArrayList<String>(stoppers);
        problems.addAll(warnings);
        if (!problems.isEmpty()) text.append(stopped ? " | THE LINE IS STOPPED: " : " | NEEDS ATTENTION: ")
            .append(String.join("; ", problems));
        message = text.toString();
        return Outcome.DONE;
    }

    // ---- its stations ----

    /** Goes to the stage's next station, or to the next stage after the last. */
    private void nextStation() {
        looked = false;
        trips = 0;
        loading.clear();
        full.clear();
        resetStall();
        while (++station < line.stations.size())
            if ((line.stations.get(station).role == Station.Role.OUTPUT) == (stage == Stage.COLLECT)) return;
        station = -1;
        if (stage == Stage.COLLECT) {
            stowThen(Stage.STOCK);
            return;
        }
        stowThen(Stage.WATCH);
    }

    /** Opens the station; null when it is open, after checking that it is still the line's. */
    private Outcome open(Station at, String what) {
        Pos pos = new Pos(at.x, at.y, at.z);
        Placement block = line.blockOf(at);
        // Storage may be so far away that the line was unloaded meanwhile.
        Outcome walking = approach();
        if (walking != null) return walking;
        if (world.isUndescribed(block) && ++describeTicks <= DESCRIBE_TICKS) return Outcome.WORKING;
        describeTicks = 0;
        host.progress("tending", "Checking the " + what + " of line " + line.id + " at " + pos);
        Host.Opening opening = world.stateOf(block) == State.BUILT ? host.open(pos, blocks) : Host.Opening.FAILED;
        if (opening == Host.Opening.OPEN) return null;
        if (opening == Host.Opening.FAILED) {
            stoppers.add("the bot could not get to or open the " + what + " at " + pos);
            leaveStation();
        }
        return Outcome.WORKING;
    }

    private void leaveStation() {
        host.close();
        nextStation();
    }

    /** Takes what the line made out of its output chest, as much at a time as the inventory holds. */
    private Outcome collect() {
        if (station < 0) nextStation();
        if (stage != Stage.COLLECT) return Outcome.WORKING;
        Station output = line.stations.get(station);
        Outcome opening = open(output, "output");
        if (opening != null) return opening;
        Pos at = new Pos(output.x, output.y, output.z);
        if (output.fluid() != null) {
            FluidStack held = host.tank();
            levels.add(
                "the output tank holds " + (held == null ? 0 : held.amount)
                    + " L of "
                    + output.fluid()
                    + ", which the bot leaves to the player");
            leaveStation();
            return Outcome.WORKING;
        }
        if (host.isDoubleChest()) {
            stoppers
                .add("the output chest at " + at + " now shares a double chest, so the bot takes nothing out of it");
            leaveStation();
            return Outcome.WORKING;
        }
        List<Slot> slots = host.slots();
        List<StackKey> items = new ArrayList<StackKey>();
        List<Integer> counts = new ArrayList<Integer>();
        Set<String> foreign = new LinkedHashSet<String>();
        for (Slot slot : slots) {
            ItemStack stack = slot.getStack();
            StackKey item = stack == null ? null : host.keyOf(stack);
            items.add(item);
            counts.add(stack == null ? 0 : stack.stackSize);
            if (item != null && !output.carries(item)) foreign.add(stack.getDisplayName());
        }
        TendRules.Output chest = TendRules.output(items, counts, output::carries, host::harms);
        if (!looked) {
            looked = true;
            if (!foreign.isEmpty()) warnings.add(
                "the output chest at " + at
                    + " also holds "
                    + listed(new ArrayList<String>(foreign))
                    + ", which the line does not make and the bot leaves there");
        }
        host.remember(at);
        if (chest.next < 0) {
            if (chest.isFull() && chest.harmful == 0)
                stoppers.add("the output chest at " + at + " is full of other items");
            return leaveOutput(at, chest, null);
        }
        StackKey item = items.get(chest.next);
        if (unstowable.contains(item) || host.stash(item, new HashSet<Pos>()) == null) return leaveOutput(
            at,
            chest,
            "no remembered chest takes the " + chest.takable + " items in the output chest at " + at);
        if (freeSlots() > 1 && !stalled(chest.takable)) {
            move(item::matches);
            host.take(slots.get(chest.next));
            return Outcome.WORKING;
        }
        // The inventory is as full as it may get: store what there is and come back for the rest.
        resetStall();
        if (carrying().isEmpty() || ++trips > MAX_TRIPS) return leaveOutput(
            at,
            chest,
            "the bot's inventory is too full for the " + chest.takable + " items left in the output chest at " + at);
        host.close();
        stowThen(Stage.COLLECT);
        return Outcome.WORKING;
    }

    /** Moves on from an output chest, telling what stays in it: that stops the line once the chest is full. */
    private Outcome leaveOutput(Pos at, TendRules.Output chest, String problem) {
        List<String> report = chest.isFull() ? stoppers : warnings;
        String full = chest.isFull() ? ", which is full" : "";
        if (problem != null) report.add(problem + full);
        if (chest.harmful > 0) report.add(
            "the bot leaves " + chest.harmful
                + " items that burn or irradiate whoever carries them without a full hazmat suit in the output chest at "
                + at
                + full);
        leaveStation();
        return Outcome.WORKING;
    }

    /** Fills the line's buffers and tanks. */
    private Outcome stock() {
        if (station < 0) nextStation();
        if (stage != Stage.STOCK) return Outcome.WORKING;
        Station input = line.stations.get(station);
        Outcome opening = open(input, input.role == Station.Role.FUEL ? "fuel tank" : "input");
        if (opening != null) return opening;
        return input.fluid() == null ? stockItems(input) : stockFluid(input);
    }

    private Outcome stockItems(Station input) {
        Pos at = new Pos(input.x, input.y, input.z);
        Map<StackKey, Integer> held = new LinkedHashMap<StackKey, Integer>(),
            missing = new LinkedHashMap<StackKey, Integer>();
        Set<String> foreign = new LinkedHashSet<String>();
        for (StackKey item : input.perMinute.keySet()) held.put(item, 0);
        for (Slot slot : host.slots()) {
            ItemStack stack = slot.getStack();
            if (stack == null) continue;
            boolean known = false;
            for (Map.Entry<StackKey, Integer> item : held.entrySet()) {
                if (known || !item.getKey()
                    .matches(host.keyOf(stack))) continue;
                known = true;
                item.setValue(item.getValue() + stack.stackSize);
            }
            if (!known) foreign.add(stack.getDisplayName());
        }
        for (Map.Entry<StackKey, Integer> item : held.entrySet()) {
            int wanted = TendRules.wanted(input.perMinute.get(item.getKey()), held.size(), maxStack(item.getKey()));
            if (!looked && isWorthLoading(item.getValue(), wanted)) loading.add(item.getKey());
            if (item.getValue() < wanted) missing.put(item.getKey(), wanted - item.getValue());
        }
        if (!looked && !foreign.isEmpty()) warnings.add(
            "the buffer at " + at
                + " also holds "
                + listed(new ArrayList<String>(foreign))
                + ", which the line does not use and the bot leaves there");
        looked = true;
        missing.keySet()
            .retainAll(loading);
        missing.keySet()
            .removeAll(full);
        for (Map.Entry<StackKey, Integer> item : missing.entrySet()) {
            int carried = carried(item.getKey());
            if (carried == 0) continue;
            move(item.getKey()::matches);
            int moved = stalled(carried) ? 0 : host.put(item.getKey(), Math.min(carried, item.getValue()));
            if (moved > 0) add(restocked, item.getKey(), moved);
            else {
                full.add(item.getKey());
                resetStall();
            }
            return Outcome.WORKING;
        }
        resetStall();
        for (Map.Entry<StackKey, Integer> item : held.entrySet())
            if (!isWorthLoading(item.getValue(), item.getValue() + value(missing, item.getKey())))
                missing.remove(item.getKey());
        if (fetch(missing)) return Outcome.WORKING;
        for (StackKey item : missing.keySet())
            if (TendRules.isLow(held.get(item), input.perMinute.get(item)) && host.stored(item) == 0 && search(item))
                return Outcome.WORKING;
        for (Map.Entry<StackKey, Integer> item : held.entrySet()) tell(
            "input buffer",
            at,
            item.getValue(),
            " x ",
            BuildWorld.name(item.getKey()),
            input.perMinute.get(item.getKey()));
        leaveStation();
        return Outcome.WORKING;
    }

    private Outcome stockFluid(Station input) {
        Pos at = new Pos(input.x, input.y, input.z);
        String fluid = input.fluid();
        String what = input.role == Station.Role.FUEL ? "fuel tank" : "input tank";
        FluidStack tank = host.tank();
        if (tank != null && !fluid.equals(
            tank.getFluid()
                .getName())) {
            stoppers.add(
                "the " + what
                    + " at "
                    + at
                    + " holds "
                    + tank.getFluid()
                        .getName()
                    + " instead of "
                    + fluid);
            leaveStation();
            return Outcome.WORKING;
        }
        StackKey key = input.perMinute.keySet()
            .iterator()
            .next();
        double perMinute = input.perMinute.get(key);
        int level = tank == null ? 0 : tank.amount, wanted = TendRules.wantedLitres(perMinute);
        if (!looked && isWorthLoading(level, wanted)) loading.add(key);
        looked = true;
        if (loading.contains(key) && !full.contains(key) && level < wanted) {
            Map<StackKey, Integer> containers = host.containers(fluid);
            Map<StackKey, Integer> missing = new LinkedHashMap<StackKey, Integer>();
            for (Map.Entry<StackKey, Integer> container : containers.entrySet()) {
                int count = (wanted - level + container.getValue() - 1) / container.getValue();
                int carried = carried(container.getKey());
                if (carried > 0) {
                    pouring = Math.min(count, carried);
                    pouredFrom = litresCarried(containers);
                    // The emptied containers are items of their own.
                    move(any -> true);
                    host.startPour();
                    return Outcome.WORKING;
                }
                // One kind of container a trip.
                if (missing.isEmpty() && host.stored(container.getKey()) > 0) missing.put(container.getKey(), count);
            }
            if (isWorthLoading(level, wanted) && fetch(missing)) return Outcome.WORKING;
            if (missing.isEmpty() && TendRules.isLow(level, perMinute) && search(key)) return Outcome.WORKING;
        }
        tell(what, at, level, " L of ", fluid, perMinute);
        leaveStation();
        return Outcome.WORKING;
    }

    private Outcome pour() {
        Station input = line.stations.get(station);
        if (player.openContainer != player.inventoryContainer) {
            Boolean going = host.pour(input.fluid(), pouring);
            if (going != null) return going ? Outcome.WORKING : Outcome.FAILED;
        }
        pouring = 0;
        waitTicks = LEVEL_TICKS;
        Map<StackKey, Integer> containers = host.containers(input.fluid());
        int poured = pouredFrom - litresCarried(containers);
        StackKey key = input.perMinute.keySet()
            .iterator()
            .next();
        if (poured > 0) add(restocked, key, poured);
        else {
            full.add(key);
            warnings.add("the tank at " + new Pos(input.x, input.y, input.z) + " did not take the " + input.fluid());
        }
        return Outcome.WORKING;
    }

    /** Reports how long what a station holds lasts. */
    private void tell(String what, Pos at, int held, String unit, String content, double perMinute) {
        levels.add(
            what + " holds "
                + held
                + unit
                + content
                + (perMinute <= 0.0D ? "" : " (about " + (int) Math.min(100000.0D, held / perMinute) + " min)"));
        if (held == 0) stoppers.add(
            "the " + what
                + " at "
                + at
                + " is out of "
                + content
                + (!full.isEmpty() ? ""
                    : freeSlots() < 2 ? " and the bot's inventory is too full to bring any"
                        : " and the bot found none in storage that it may use"));
        else if (TendRules.isLow(held, perMinute)) warnings.add("the " + what + " at " + at + " is low on " + content);
    }

    /** Goes to storage for what is missing; false when nothing of it is there, fits, or is worth another trip. */
    private boolean fetch(Map<StackKey, Integer> missing) {
        if (trips >= MAX_TRIPS) return false;
        Map<StackKey, Integer> trip = TendRules.trip(missing, host::stored, LineTender::maxStack, freeSlots());
        if (trip.isEmpty()) return false;
        trips++;
        host.close();
        move(
            item -> trip.keySet()
                .stream()
                .anyMatch(key -> key.matches(item)));
        host.fetch(trip);
        return true;
    }

    private boolean search(StackKey item) {
        if (!host.search(item)) return false;
        host.close();
        return true;
    }

    /** A buffer three quarters full waits for a later pass, so the bot does not walk for a few items. */
    private static boolean isWorthLoading(int held, int wanted) {
        return held < wanted - wanted / 4;
    }

    // ---- storage ----

    private void stowThen(Stage next) {
        afterStow = next;
        stage = Stage.STOW;
        stowing = null;
    }

    /** Stores what the bot has taken and not loaded: outputs, leftover inputs, and emptied containers. */
    private Outcome stow() {
        if (unremembered != null) {
            if (player.openContainer != player.inventoryContainer) host.remember(unremembered);
            unremembered = null;
        }
        Map<StackKey, Integer> carrying = carrying();
        carrying.keySet()
            .removeAll(unstowable);
        if (carrying.isEmpty()) {
            host.close();
            stage = afterStow;
            resetStall();
            return Outcome.WORKING;
        }
        Map.Entry<StackKey, Integer> item = carrying.entrySet()
            .iterator()
            .next();
        if (!item.getKey()
            .equals(stowing)) {
            stowing = item.getKey();
            sink = null;
            tried.clear();
            resetStall();
        }
        if (sink == null) {
            sink = host.stash(stowing, tried);
            if (sink == null) {
                unstowable.add(stowing);
                warnings.add(
                    "no remembered chest has room for " + item.getValue()
                        + " x "
                        + BuildWorld.name(stowing)
                        + ", so the bot keeps them");
                return Outcome.WORKING;
            }
        }
        host.progress("storing", "Storing " + BuildWorld.name(stowing) + " at " + sink);
        Host.Opening opening = host.open(sink, blocks);
        if (opening == Host.Opening.WORKING) return Outcome.WORKING;
        int moved = 0;
        if (opening == Host.Opening.OPEN && !stalled(item.getValue())) {
            move(stowing::matches);
            moved = host.put(stowing, item.getValue());
        }
        if (moved > 0) {
            add(stowed, stowing, moved);
            unremembered = sink;
        } else {
            if (opening == Host.Opening.OPEN) host.remember(sink);
            tried.add(sink);
            sink = null;
            resetStall();
        }
        return Outcome.WORKING;
    }

    // ---- the inventory ----

    /**
     * The inventory by item, without tools and other items whose wear or charge would make them look like new ones,
     * unless they are what the line works with.
     */
    private Map<StackKey, Integer> inventory() {
        Map<StackKey, Integer> items = new LinkedHashMap<StackKey, Integer>();
        for (ItemStack stack : player.inventory.mainInventory) {
            if (stack == null) continue;
            StackKey key = host.keyOf(stack);
            boolean plain = !stack.hasTagCompound() && !stack.isItemStackDamageable();
            for (Station at : line.stations) plain |= at.carries(key);
            if (plain) add(items, key, stack.stackSize);
        }
        return items;
    }

    /** How many of the item the bot holds, counting what the cursor holds. */
    private int carried(StackKey key) {
        ItemStack held = player.inventory.getItemStack();
        int count = held != null && key.matches(host.keyOf(held)) ? held.stackSize : 0;
        for (ItemStack stack : player.inventory.mainInventory)
            if (stack != null && key.matches(host.keyOf(stack))) count += stack.stackSize;
        return count;
    }

    private int litresCarried(Map<StackKey, Integer> containers) {
        int litres = 0;
        for (Map.Entry<StackKey, Integer> container : containers.entrySet())
            litres += carried(container.getKey()) * container.getValue();
        return litres;
    }

    private int freeSlots() {
        int free = 0;
        for (ItemStack stack : player.inventory.mainInventory) if (stack == null) free++;
        return free;
    }

    private static int maxStack(StackKey key) {
        ItemStack stack = BuildWorld.stack(key);
        return stack == null ? 1 : stack.getMaxStackSize();
    }

    /** Whether clicks have left as many items behind several times in a row. */
    private boolean stalled(int left) {
        if (left < lastLeft) stalls = 0;
        lastLeft = left;
        return ++stalls > MAX_TRIES;
    }

    private void resetStall() {
        lastLeft = Integer.MAX_VALUE;
        stalls = 0;
    }

    // ---- reporting ----

    private Outcome fail(String why) {
        message = why;
        return Outcome.FAILED;
    }

    private static int value(Map<StackKey, Integer> counts, StackKey key) {
        Integer count = counts.get(key);
        return count == null ? 0 : count;
    }

    private static void add(Map<StackKey, Integer> counts, StackKey key, int more) {
        counts.put(key, value(counts, key) + more);
    }

    private static String name(Placement placement) {
        return (placement.purpose.isEmpty() ? BuildWorld.name(placement.item) : placement.purpose) + " at "
            + BuildRules.at(placement);
    }

    private static String listed(Map<StackKey, Integer> items) {
        List<String> what = new ArrayList<String>();
        for (Map.Entry<StackKey, Integer> item : items.entrySet()) what.add(
            item.getValue() + (Fluids.isFluid(item.getKey()) ? " L of " + Fluids.fluidOf(item.getKey())
                : " x " + BuildWorld.name(item.getKey())));
        return listed(what);
    }

    private static String listed(List<String> what) {
        return BuildExecutor.listed(what, MAX_LISTED);
    }
}
