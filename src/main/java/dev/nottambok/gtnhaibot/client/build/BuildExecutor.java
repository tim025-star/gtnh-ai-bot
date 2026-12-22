package dev.nottambok.gtnhaibot.client.build;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C0BPacketEntityAction;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.Vec3;

import dev.nottambok.gtnhaibot.client.ContainerSync;
import dev.nottambok.gtnhaibot.client.build.BuildRules.State;
import dev.nottambok.gtnhaibot.client.build.BuildRules.Step;
import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.machines.GregTechBlocks;
import dev.nottambok.gtnhaibot.client.machines.GregTechMachines;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Goal;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;
import dev.nottambok.gtnhaibot.client.navigation.PlayerNavigator;

/**
 * Builds a plan in the world, one placement at a time, as a player would: it places blocks into air inside the plan's
 * area, turns them and connects pipes with tools, and goes on only once the server shows each as planned. It never
 * breaks a block; anything it cannot put right stops the build. What is built is read from the world every time, so a
 * build that was stopped goes on where it was. It stops when the plan's area is no longer as it was laid out.
 */
public final class BuildExecutor {

    public enum Outcome {
        WORKING,
        DONE,
        FAILED
    }

    /** What the bot around the executor does for it. */
    public interface Host {

        PlayerNavigator.Step walk(Goal goal, String key);

        String walkFailure();

        StackKey keyOf(ItemStack stack);

        /** How many of the item the remembered chests the bot can use hold. */
        int stored(StackKey key);

        /** Starts taking the items out of the remembered chests; the executor is next ticked once that is over. */
        void fetch(Map<StackKey, Integer> items);

        /**
         * Sets a machine setting through its GUI, confirmed by the server. Null while it works, empty once it is set,
         * else why it could not be.
         */
        String set(Pos machine, GregTechMachines.Setting setting, boolean value);

        void blockChanged(Pos at);

        void progress(String phase, String message);

        /** Tells what a build stopped now would leave behind, or null for nothing. */
        void unfinished(String planId, String what);
    }

    /** Ticks after the server has answered a click before the world is judged by it. */
    private static final int SETTLE_TICKS = 20;
    /** GregTech sends a block's facing and connections with its own updates, which can take this much longer. */
    private static final int UPDATE_TICKS = 60;
    private static final int ANSWER_TICKS = 400;
    private static final int DESCRIBE_TICKS = 100;
    private static final int CENTRE_TICKS = 40;
    private static final int MAX_TRIES = 3;
    private static final int MAX_LISTED = 12;
    /** A slot number outside the window: a click there with an empty cursor does nothing but get an answer. */
    private static final int OUTSIDE_WINDOW = -999;

    private final BuildPlan plan;
    private final Host host;
    private final ContainerSync sync;
    private final List<Step> steps;
    private final Set<Step> done = new HashSet<Step>();
    /** Every planned position, where the bot never stands. */
    private final Set<Pos> planned = new HashSet<Pos>();
    private final Set<Placement> placedNow = new HashSet<Placement>();
    /** Where the bot has put blocks of the plan, in this build and earlier ones. */
    private final Set<Pos> placed;
    /** Generators whose connection was clicked and has not been seen yet. */
    private final Set<Placement> connecting = new HashSet<Placement>();
    private final Map<String, Integer> tries = new HashMap<String, Integer>();
    /** Blocks beside the current placement that the bot could not get within reach of. */
    private final Set<Pos> unreachable = new HashSet<Pos>();
    private final List<String> remarks = new ArrayList<String>();
    private Minecraft mc;
    private EntityClientPlayerMP player;
    private BuildWorld world;
    private SiteFinder.BlockGrid grid;
    private boolean building;
    private Step current;
    /** The settings of the current placement that are set. */
    private final Set<String> settingsDone = new HashSet<String>();
    private boolean settingGui;
    private int answerTicks, settleTicks, describeTicks, centreTicks;
    /** The last turn or connection clicked, and how long ago the server answered it. */
    private String clicked;
    private int sinceClicked;
    private String message = "";

    /** The plan must have the player's approval; placed is where the bot has already put blocks of it. */
    public BuildExecutor(BuildPlan plan, Set<Pos> placed, Host host, ContainerSync sync) {
        this.plan = plan;
        this.placed = placed;
        this.host = host;
        this.sync = sync;
        this.steps = BuildRules.steps(plan.placements, BuildWorld::isGenerator);
        for (Placement placement : plan.placements) planned.add(BuildRules.at(placement));
    }

    /** The result once done, or why the build stopped. */
    public String getMessage() {
        return message;
    }

    /** Whether the build is between clicks, so the bot may eat. */
    public boolean canPause() {
        return !settingGui && settleTicks == 0 && answerTicks == 0;
    }

    /** Runs one client tick of the build. */
    public Outcome tick(Minecraft minecraft, EntityClientPlayerMP bot) {
        mc = minecraft;
        player = bot;
        if (world == null || world.world != mc.theWorld) {
            world = new BuildWorld(mc.theWorld, plan);
            grid = new WorldBlockGrid(mc.theWorld);
        }
        if (mc.theWorld.provider.dimensionId != plan.dimension) {
            message = "plan " + plan.id
                + " is in dimension "
                + plan.dimension
                + ", but the bot is in dimension "
                + mc.theWorld.provider.dimensionId;
            return Outcome.FAILED;
        }
        if (!sync.isSettled())
            return ++answerTicks > ANSWER_TICKS ? fail("the server did not answer the bot's clicks") : Outcome.WORKING;
        answerTicks = 0;
        if (settleTicks > 0) {
            settleTicks--;
            return Outcome.WORKING;
        }
        sinceClicked++;
        return building ? build() : prepare();
    }

    // ---- before anything is placed ----

    /** Checks everything the build needs. Nothing is placed until all of it is there. */
    private Outcome prepare() {
        String problem = BuildRules.contradiction(plan);
        for (Placement placement : plan.placements) if (problem == null) problem = unbuildable(placement);
        if (problem != null) return fail("plan " + plan.id + " cannot be built: " + problem);
        for (int x = plan.minX; x <= plan.maxX; x++) for (int z = plan.minZ; z <= plan.maxZ; z++) {
            Pos at = new Pos(x, plan.minY, z);
            if (world.isLoaded(at)) continue;
            host.progress("walking", "Walking to the area of plan " + plan.id);
            PlayerNavigator.Step step = host.walk(Goal.interactOutside(at, planned), "build area " + at);
            return step == PlayerNavigator.Step.FAILED ? fail("cannot reach the plan's area: " + host.walkFailure())
                : Outcome.WORKING;
        }
        for (Placement placement : plan.placements) if (world.isUndescribed(placement)) {
            if (++describeTicks > DESCRIBE_TICKS)
                return fail("the server did not say what the block at " + BuildRules.at(placement) + " is");
            return Outcome.WORKING;
        }
        // What the player has taken away again is no longer the bot's, whatever goes there next.
        placed.removeIf(world::isAir);
        report();
        List<Placement> blocked = BuildRules.blocked(plan, world);
        if (!blocked.isEmpty()) {
            List<String> what = new ArrayList<String>();
            for (Placement placement : blocked) {
                Pos at = BuildRules.at(placement);
                what.add(
                    placement.kind == Placement.Kind.COVER ? "another cover on side " + placement.side + " of " + at
                        : world.describe(at) + " at " + at);
            }
            return fail(
                "the plan no longer fits, since its place holds " + listed(what)
                    + "; the bot removes nothing, so clear it by hand or lay out a new plan");
        }
        problem = areaChanged();
        if (problem != null) return fail(problem);
        for (Placement placement : plan.placements) if (isRunning(placement)) return fail(
            BuildWorld.name(placement.item) + " at "
                + BuildRules.at(placement)
                + " is running; switch off the plan's machines and generators, for example with a soft mallet, before"
                + " the build goes on, since it sets every planned block back as planned and may disconnect generators");
        List<Placement> remaining = BuildRules.remaining(plan, world);
        for (Placement placement : remaining) if (problem == null) problem = foreignDanger(placement);
        if (problem != null) return fail(problem);
        problem = missingTools();
        if (problem != null) return fail(problem);
        Map<StackKey, Integer> missing = BuildRules.missing(remaining, this::carried);
        if (missing.isEmpty()) {
            building = true;
            return Outcome.WORKING;
        }
        List<String> lacking = new ArrayList<String>();
        int slots = 0;
        for (Map.Entry<StackKey, Integer> item : missing.entrySet()) {
            int count = item.getValue()
                .intValue();
            int stored = host.stored(item.getKey());
            if (stored < count) lacking.add((count - stored) + " more " + BuildWorld.name(item.getKey()));
            int stack = BuildWorld.stack(item.getKey())
                .getMaxStackSize();
            slots += (count + stack - 1) / stack;
        }
        if (!lacking.isEmpty()) return fail(
            "materials are missing from the inventory and the remembered chests: " + listed(lacking)
                + "; nothing was placed");
        int free = 0;
        for (ItemStack stack : player.inventory.mainInventory) if (stack == null) free++;
        if (free < slots) return fail(
            "the materials still in chests need " + slots
                + " free inventory slots and the bot has "
                + free
                + "; nothing was placed");
        host.fetch(missing);
        return Outcome.WORKING;
    }

    private String areaChanged() {
        String changed = BuildRules.changed(plan, grid, placed);
        return changed == null ? null
            : "the area of plan " + plan.id
                + " is not as it was planned: "
                + changed
                + "; put that right by hand or lay out a new plan";
    }

    private boolean isRunning(Placement placement) {
        return placement.kind != Placement.Kind.COVER && world.stateOf(placement) == State.BUILT
            && GregTechMachines.isActive(world.tile(BuildRules.at(placement)));
    }

    /** Why the placement could never be built as planned, or null. */
    private String unbuildable(Placement placement) {
        ItemStack stack = BuildWorld.stack(placement.item);
        String what = placement.item + " at " + BuildRules.at(placement);
        if (stack == null) return "there is no item " + what;
        for (String setting : placement.settings.keySet())
            if (GregTechMachines.Setting.byId(setting) == null) return "unknown setting " + setting + " for " + what;
        if (placement.kind == Placement.Kind.COVER) {
            Placement base = world.blocks()
                .get(BuildRules.at(placement));
            if (!GregTechBlocks.isCoverItem(stack)) return what + " is no GregTech cover";
            return BuildWorld.prototype(base) == null ? what + " would go on a block that takes no covers" : null;
        }
        if (Block.getBlockFromItem(stack.getItem()) == Blocks.air) return what + " is no block";
        if (!GregTechBlocks.isMachineItem(stack.getItem()))
            return placement.settings.isEmpty() ? null : what + " is no GregTech machine, so it has no settings";
        Object prototype = BuildWorld.prototype(placement);
        if (prototype == null) return "GregTech knows no " + what;
        Placement.Kind carrier = BuildWorld.carrier(prototype);
        if (carrier != (BuildWorld.isCarrier(placement) ? placement.kind : null))
            return what + " is planned as " + placement.kind + " but is " + (carrier == null ? "no pipe" : carrier);
        if (GregTechBlocks.isBasicMachine(prototype)) {
            if (placement.facing == 0 || placement.facing == 1) return what + " cannot face up or down";
            if (placement.facing >= 0 && placement.facing == placement.outputSide)
                return what + " cannot output through its face";
        }
        return null;
    }

    /**
     * What already stands beside a place to be built, outside the plan, that would join in by itself: a pipe or cable
     * left open toward it, or a power source. Also a generator of the plan that would overpower a machine put in late.
     */
    private String foreignDanger(Placement placement) {
        if (placement.kind == Placement.Kind.COVER) return null;
        Object prototype = BuildWorld.prototype(placement);
        if (prototype == null) return null;
        for (int side = 0; side < 6; side++) {
            Pos beside = BuildRules.beside(BuildRules.at(placement), side);
            TileEntity tile = world.tile(beside);
            boolean ours = world.blocks()
                .containsKey(beside);
            if (!ours && world.isLinked(beside, side ^ 1)) return "the pipe or cable at " + beside
                + " outside the plan is open toward "
                + BuildRules.at(placement)
                + " and would connect to it";
            if (BuildWorld.carrier(GregTechBlocks.meta(tile)) != null
                || (GregTechBlocks.outputSides(tile) & 1 << (side ^ 1)) == 0) continue;
            boolean powered = placement.kind == Placement.Kind.CABLE || BuildWorld.isGenerator(placement)
                || GregTechBlocks.takesPower(prototype);
            if (!ours && powered) return "the " + GregTechBlocks
                .name(tile) + " at " + beside + " outside the plan puts out power toward " + BuildRules.at(placement);
            if (GregTechBlocks.isBasicMachine(prototype)
                && GregTechBlocks.outputVoltage(tile) > GregTechBlocks.tierVoltage(prototype))
                return "the " + GregTechBlocks.name(tile)
                    + " at "
                    + beside
                    + " would explode the "
                    + BuildWorld.name(placement.item)
                    + " planned at "
                    + BuildRules.at(placement);
        }
        return null;
    }

    /** What tools the build lacks, counting the most uses it could take, or null. */
    private String missingTools() {
        long[] needed = new long[2];
        for (Placement placement : plan.placements) {
            Object prototype = BuildWorld.prototype(placement);
            if (prototype == null) continue;
            boolean built = world.stateOf(placement) == State.BUILT;
            if (built && fixFor(placement) == null) continue;
            if (!BuildWorld.isCarrier(placement)) {
                needed[GregTechBlocks.WRENCH] += (placement.facing >= 0 ? 1 : 0) + (placement.outputSide >= 0 ? 1 : 0);
                for (int side = 0; side < 6; side++) {
                    Placement beside = world.builtBeside(placement, side);
                    if (beside != null && BuildWorld.isCarrier(beside)) needed[toolFor(beside)]++;
                }
                continue;
            }
            for (int side = 0; side < 6; side++) if (world.blocks()
                .containsKey(BuildRules.beside(BuildRules.at(placement), side))) needed[toolFor(placement)]++;
        }
        // A generator already connected is taken off an incomplete network first, and connected again at the end.
        int linkedUses = networkComplete() ? 0 : 2;
        for (Step step : steps) if (step.connectsGenerator)
            for (int side = 0; side < 6; side++) if (cableBeside(step.placement, side) != null)
                needed[GregTechBlocks.WIRE_CUTTER] += isPowered(step.placement, side) ? linkedUses : 1;
        List<String> lacking = new ArrayList<String>();
        String[] names = { "GregTech wrench in its normal mode", "GregTech wire cutter" };
        for (int tool = 0; tool < 2; tool++) {
            long uses = 0L;
            for (ItemStack stack : player.inventory.mainInventory) uses += GregTechBlocks.toolUses(stack, tool);
            if (needed[tool] > uses) lacking.add(
                "a " + names[tool] + " good for " + needed[tool] + " uses (what the bot carries has " + uses + ")");
        }
        return lacking.isEmpty() ? null : "the bot needs " + listed(lacking) + "; nothing was placed";
    }

    // ---- building ----

    private Outcome build() {
        if (current == null) {
            Outcome isolating = isolateGenerators();
            if (isolating != null) return isolating;
            current = BuildRules.next(steps, done, this::isPossible);
            if (current == null) {
                if (done.size() == steps.size()) return finish();
                for (Step step : steps) if (!done.contains(step)) return fail(
                    describe(step) + " has nothing beside it to place it against: only plain full blocks outside the"
                        + " plan and blocks of the plan serve");
            }
            host.progress("building", done.size() + " of " + steps.size() + " steps done: " + describe(current));
        }
        Placement placement = current.placement;
        if (current.connectsGenerator) return connectGenerator(placement);
        if (world.isUndescribed(placement)) return ++describeTicks > DESCRIBE_TICKS
            ? fail("the server did not say what the block at " + BuildRules.at(placement) + " is")
            : Outcome.WORKING;
        State state = world.stateOf(placement);
        if (state == State.EMPTY)
            return placement.kind == Placement.Kind.COVER ? putCover(placement) : putBlock(placement);
        if (state == State.BLOCKED) return fail(
            describe(current) + " came out as " + world.describe(BuildRules.at(placement)) + "; the bot left it there");
        if (placement.kind != Placement.Kind.COVER) {
            String foreign = foreignLink(placement);
            if (foreign != null) return fail(foreign);
            Fix fix = fixFor(placement);
            if (fix != null) return apply(fix);
            String wrong = misplaced(placement);
            if (wrong != null) return fail(wrong);
            Outcome setting = applySettings(placement);
            if (setting != null) return setting;
        }
        return stepDone();
    }

    private Outcome stepDone() {
        done.add(current);
        if (current.connectsGenerator) connecting.remove(current.placement);
        current = null;
        settingsDone.clear();
        unreachable.clear();
        tries.clear();
        clicked = null;
        centreTicks = 0;
        describeTicks = 0;
        report();
        return Outcome.WORKING;
    }

    private boolean isPossible(Step step) {
        if (step.connectsGenerator || world.stateOf(step.placement) != State.EMPTY) return true;
        if (step.placement.kind == Placement.Kind.COVER) return world.stateOf(
            world.blocks()
                .get(BuildRules.at(step.placement)))
            == State.BUILT;
        return support(step.placement) >= 0;
    }

    /** Walks within reach, then places the block into its position, which must still be air. */
    private Outcome putBlock(Placement placement) {
        Pos at = BuildRules.at(placement);
        if (tried("place") >= MAX_TRIES) {
            placed.remove(at);
            return fail("the server did not let the bot place " + describe(current) + "; it may be protected");
        }
        Object prototype = BuildWorld.prototype(placement);
        if (BuildWorld.isGenerator(placement) && prototype != null) {
            // A generator beside a machine powers it without any cable, so it is checked before it goes in.
            int sides = placement.facing >= 0 ? 1 << placement.facing
                : placement.outputSide >= 0 ? 1 << placement.outputSide : 63;
            String danger = VoltageCheck.danger(world, at, sides, GregTechBlocks.tierVoltage(prototype));
            if (danger != null) return fail(describe(current) + " was not placed: " + danger);
        }
        int side = support(placement);
        if (side < 0) return fail(
            unreachable.isEmpty() ? describe(current) + " has nothing beside it to place it against"
                : "cannot get within reach of " + describe(current) + ": " + host.walkFailure());
        Pos against = BuildRules.beside(at, side);
        PlayerNavigator.Step walk = host.walk(Goal.interactOutside(against, planned), "build " + at + " on " + against);
        if (walk == PlayerNavigator.Step.FAILED) unreachable.add(against);
        if (walk != PlayerNavigator.Step.ARRIVED) return Outcome.WORKING;
        if (!clearOf(at))
            return ++centreTicks > CENTRE_TICKS ? fail("the bot could not step clear of " + describe(current))
                : Outcome.WORKING;
        int slot = slotOf(placement.item);
        if (slot < 0) return fail("the bot no longer has " + BuildWorld.name(placement.item));
        if (!hold(slot)) return Outcome.WORKING;
        ItemStack held = player.getCurrentEquippedItem();
        if (!(held.getItem() instanceof ItemBlock) || held.getItem()
            .doesSneakBypassUse(mc.theWorld, against.x, against.y, against.z, player))
            return fail("the bot cannot place " + BuildWorld.name(placement.item) + " without using what it is put on");
        // The last word on the hard rule: only into air, only inside the area.
        if (!plan.contains(at.x, at.y, at.z) || !world.isAir(at)) return fail(describe(current) + " is no longer air");
        String unsafe = areaChanged();
        if (unsafe == null) unsafe = foreignDanger(placement);
        if (unsafe != null) return fail(unsafe);
        face(facingToPlace(placement, prototype));
        count("place");
        placedNow.add(placement);
        placed.add(at);
        report();
        rightClick(against, side ^ 1, true);
        host.blockChanged(at);
        return Outcome.WORKING;
    }

    private Outcome putCover(Placement placement) {
        Pos at = BuildRules.at(placement);
        if (world.stateOf(
            world.blocks()
                .get(at))
            != State.BUILT) return fail(describe(current) + " has lost the block it goes on");
        // The server's cover update can take longer than its answer to the click.
        if (clicked != null && sinceClicked < UPDATE_TICKS) return Outcome.WORKING;
        if (tried("cover") >= MAX_TRIES)
            return fail("the server did not accept " + describe(current) + " on side " + placement.side + " of " + at);
        Outcome walking = reach(at);
        if (walking != null) return walking;
        int slot = slotOf(placement.item);
        if (slot < 0) return fail("the bot no longer has " + BuildWorld.name(placement.item));
        if (!hold(slot)) return Outcome.WORKING;
        // Without this the click would use the item beside the machine instead of reaching it.
        if (!player.getCurrentEquippedItem()
            .getItem()
            .doesSneakBypassUse(mc.theWorld, at.x, at.y, at.z, player))
            return fail("the bot cannot put on " + BuildWorld.name(placement.item));
        String changed = areaChanged();
        if (changed != null) return fail(changed);
        // Sneaking puts the cover on; the middle of a side means that side.
        count("cover");
        clicked = "cover";
        rightClick(at, placement.side, true);
        return Outcome.WORKING;
    }

    /** Whether everything but the generators is in and as planned. */
    private boolean networkComplete() {
        for (Step step : steps) if (step.stage == 0 && (world.stateOf(step.placement) != State.BUILT
            || step.placement.kind != Placement.Kind.COVER && fixFor(step.placement) != null)) return false;
        return true;
    }

    /** Whether a cable on the generator's side is connected to it. */
    private boolean isPowered(Placement generator, int side) {
        Pos beside = BuildRules.beside(BuildRules.at(generator), side);
        return GregTechBlocks.isCable(GregTechBlocks.meta(world.tile(beside))) && world.isLinked(beside, side ^ 1);
    }

    /** Before the build changes a network, takes the plan's generators off it, so it only ever powers a checked one. */
    private Outcome isolateGenerators() {
        if (networkComplete()) return null;
        for (Step step : steps) {
            if (!step.connectsGenerator || world.stateOf(step.placement) != State.BUILT) continue;
            for (int side = 0; side < 6; side++) {
                if (!isPowered(step.placement, side)) continue;
                if (isRunning(step.placement)) return fail(
                    "the generator at " + BuildRules.at(step.placement)
                        + " was switched on during the build; switch it off before the build goes on");
                Pos beside = BuildRules.beside(BuildRules.at(step.placement), side);
                Placement cable = world.blocks()
                    .get(beside);
                if (cable == null) return fail(
                    "the generator at " + BuildRules.at(step.placement)
                        + " is connected to a cable outside the plan at "
                        + beside
                        + "; disconnect it before the rest is built");
                return apply(
                    new Fix(cable, side ^ 1, GregTechBlocks.WIRE_CUTTER, false, "disconnecting a generator", null));
            }
        }
        return null;
    }

    /** Checks what the generator would power, then connects the planned cables beside it. */
    private Outcome connectGenerator(Placement generator) {
        Pos at = BuildRules.at(generator);
        TileEntity tile = world.tile(at);
        boolean cabled = false;
        for (int side = 0; side < 6; side++) if (cableBeside(generator, side) != null) cabled = true;
        if (BuildWorld.prototype(generator) == null)
            return cabled
                ? fail(
                    "the bot cannot read what power the generator at " + at
                        + " puts out, so it did not connect the cable beside it")
                : stepDone();
        // Boilers make steam only.
        if (!GregTechBlocks.onlyMakesPower(GregTechBlocks.meta(tile))) return stepDone();
        // Off its network the generator must still say where its power goes, or nothing was checked.
        if (cabled && GregTechBlocks.outputSides(tile) == 0)
            return fail("the bot cannot read where the generator at " + at + " puts out power, so it is not connected");
        String danger = VoltageCheck
            .danger(world, at, GregTechBlocks.outputSides(tile), GregTechBlocks.outputVoltage(tile));
        // Also that a roof covers the whole area, and so every machine in it, before any of them holds power.
        if (danger == null) danger = areaChanged();
        if (danger != null) return fail("the generator at " + at + " was not connected: " + danger);
        boolean linked = false;
        for (int side = 0; side < 6; side++) {
            Placement cable = cableBeside(generator, side);
            if (cable == null || !world.wantsLink(cable, side ^ 1)) continue;
            linked = true;
            if (!world.isLinked(BuildRules.at(cable), side ^ 1)) return apply(
                new Fix(cable, side ^ 1, GregTechBlocks.WIRE_CUTTER, false, "connecting a generator", generator));
        }
        return cabled && !linked
            ? fail("the generator at " + at + " puts out no power on the side its cable is on, so it is not connected")
            : stepDone();
    }

    private Placement cableBeside(Placement generator, int side) {
        Placement beside = world.blocks()
            .get(BuildRules.beside(BuildRules.at(generator), side));
        return beside != null && beside.kind == Placement.Kind.CABLE ? beside : null;
    }

    private Outcome applySettings(Placement placement) {
        for (Map.Entry<String, Boolean> setting : placement.settings.entrySet()) {
            if (settingsDone.contains(setting.getKey())) continue;
            if (!settingGui) {
                Outcome walking = reach(BuildRules.at(placement));
                if (walking != null) return walking;
                // A block in the hand would be placed if the machine did not take the click.
                int slot = harmlessSlot();
                if (slot < 0) return fail("the bot needs an empty inventory slot to open the machine it placed");
                if (!hold(slot)) return Outcome.WORKING;
                settingGui = true;
            }
            String result = host.set(
                BuildRules.at(placement),
                GregTechMachines.Setting.byId(setting.getKey()),
                setting.getValue()
                    .booleanValue());
            if (result == null) return Outcome.WORKING;
            settingGui = false;
            if (!result.isEmpty()) return fail(result);
            settingsDone.add(setting.getKey());
            return Outcome.WORKING;
        }
        return null;
    }

    /** Looks once more at everything built, so the result is what the server shows at the end. */
    private Outcome finish() {
        for (Placement placement : plan.placements) {
            Pos at = BuildRules.at(placement);
            if (world.stateOf(placement) != State.BUILT)
                return fail(BuildWorld.name(placement.item) + " at " + at + " is gone again");
            if (placement.kind == Placement.Kind.COVER) continue;
            Fix fix = fixFor(placement);
            // The last connection may show on one of its two ends first.
            if (fix != null && sinceClicked < UPDATE_TICKS) return Outcome.WORKING;
            if (fix != null) return fail(BuildWorld.name(placement.item) + " at " + at + " changed again: " + fix.what);
            if (BuildWorld.isCarrier(placement) && GregTechBlocks.links(world.tile(at)) == 0)
                return fail(BuildWorld.name(placement.item) + " at " + at + " connects to nothing the plan placed");
            if (placement.facing >= 0 && BuildWorld.prototype(placement) == null && world.plainFacing(at) < 0) remarks
                .add("the bot cannot check which way " + BuildWorld.name(placement.item) + " at " + at + " faces");
        }
        host.unfinished(plan.id, null);
        message = "Built plan " + plan.id
            + ": all "
            + plan.placements.size()
            + " placements are in and checked"
            + (remarks.isEmpty() ? "" : ", but " + listed(remarks));
        return Outcome.DONE;
    }

    // ---- turning and connecting ----

    /** One tool click on a side of a planned block. */
    private static final class Fix {

        private final Placement on;
        private final int side, tool;
        private final boolean sneak;
        private final String what;
        /** The generator the click connects, or null. */
        private final Placement connects;

        private Fix(Placement on, int side, int tool, boolean sneak, String what, Placement connects) {
            this.on = on;
            this.side = side;
            this.tool = tool;
            this.sneak = sneak;
            this.what = what;
            this.connects = connects;
        }

        private String key() {
            return BuildRules.at(on) + " " + side + " " + sneak + " " + what;
        }
    }

    private static int toolFor(Placement carrier) {
        return carrier.kind == Placement.Kind.CABLE ? GregTechBlocks.WIRE_CUTTER : GregTechBlocks.WRENCH;
    }

    /**
     * What a tool has to change on the built block or the pipes and cables beside it, or null when all is as planned.
     */
    private Fix fixFor(Placement placement) {
        if (BuildWorld.isCarrier(placement)) {
            for (int side = 0; side < 6; side++) {
                Fix fix = linkFix(placement, side);
                if (fix != null) return fix;
            }
            return null;
        }
        TileEntity tile = world.tile(BuildRules.at(placement));
        if (GregTechBlocks.meta(tile) == null) return null;
        boolean basic = GregTechBlocks.isBasicMachine(GregTechBlocks.meta(tile));
        if (basic && placement.facing >= 0 && GregTechBlocks.mainFacing(tile) != placement.facing)
            return new Fix(placement, placement.facing, GregTechBlocks.WRENCH, true, "turning its face", null);
        int front = basic ? placement.outputSide : frontOf(placement);
        if (front >= 0 && GregTechBlocks.frontFacing(tile) != front) return new Fix(
            placement,
            GregTechBlocks.wrenchSide(GregTechBlocks.meta(tile), front),
            GregTechBlocks.WRENCH,
            false,
            basic ? "setting its output" : "turning it",
            null);
        for (int side = 0; side < 6; side++) {
            Placement beside = world.builtBeside(placement, side);
            if (beside == null || !BuildWorld.isCarrier(beside)) continue;
            Fix fix = linkFix(beside, side ^ 1);
            if (fix != null) return fix;
        }
        return null;
    }

    /** The click that connects or disconnects the pipe's or cable's side as planned; generators' cables wait. */
    private Fix linkFix(Placement carrier, int side) {
        Placement to = world.builtBeside(carrier, side);
        if (to == null || carrier.kind == Placement.Kind.CABLE && BuildWorld.isGenerator(to)) return null;
        boolean wanted = world.wantsLink(carrier, side);
        // GregTech connects both ends at once, but the client may hear of one before the other.
        boolean linked = world.isLinked(BuildRules.at(carrier), side)
            || world.isLinked(BuildRules.beside(BuildRules.at(carrier), side), side ^ 1);
        if (linked == wanted) return null;
        return new Fix(carrier, side, toolFor(carrier), false, wanted ? "connecting it" : "disconnecting it", null);
    }

    /** The side the front of anything but a basic machine goes on: GregTech keeps no separate output side for those. */
    private static int frontOf(Placement placement) {
        return placement.facing >= 0 ? placement.facing : placement.outputSide;
    }

    /** What is still wrong with a block no tool click would change, or null. */
    private String misplaced(Placement placement) {
        Pos at = BuildRules.at(placement);
        TileEntity tile = world.tile(at);
        if (GregTechBlocks.meta(tile) == null) {
            int facing = world.plainFacing(at);
            return placement.facing < 0 || facing < 0 || facing == placement.facing ? null
                : describe(current) + " faces side " + facing + " instead of " + placement.facing;
        }
        if (BuildWorld.isCarrier(placement) || placement.outputSide < 0
            || GregTechBlocks.isBasicMachine(GregTechBlocks.meta(tile))
            || placement.outputSide == GregTechBlocks.frontFacing(tile)
            || (GregTechBlocks.outputSides(tile) & 1 << placement.outputSide) != 0) return null;
        return describe(current) + " does not output on side "
            + placement.outputSide
            + " when it faces side "
            + placement.facing;
    }

    /** A connection the block just placed made to something outside the plan, or null. */
    private String foreignLink(Placement placement) {
        if (!placedNow.contains(placement)) return null;
        Pos at = BuildRules.at(placement);
        for (int side = 0; side < 6; side++) {
            Pos beside = BuildRules.beside(at, side);
            if (world.blocks()
                .containsKey(beside)) continue;
            if (world.isLinked(at, side) || world.isLinked(beside, side ^ 1))
                return describe(current) + " connected to " + world.describe(beside) + " outside the plan at " + beside;
        }
        return null;
    }

    /**
     * Clicks the fix's side with its tool. A second click on a connection undoes the first, and placing a pipe connects
     * it too, so it waits for the last click to show before it clicks a connection.
     */
    private Outcome apply(Fix fix) {
        String key = fix.key();
        if (sinceClicked < UPDATE_TICKS
            && (key.equals(clicked) || clicked == null && tried("place") > 0 && BuildWorld.isCarrier(fix.on)))
            return Outcome.WORKING;
        Pos at = BuildRules.at(fix.on);
        if (tried(key) >= MAX_TRIES) return fail(
            fix.what + " did not work: " + BuildWorld.name(fix.on.item) + " at " + at + ", side " + fix.side);
        Outcome walking = reach(at);
        if (walking != null) return walking;
        int slot = -1;
        for (int i = 0; i < player.inventory.mainInventory.length && slot < 0; i++)
            if (GregTechBlocks.toolUses(player.inventory.mainInventory[i], fix.tool) > 0L) slot = i;
        if (slot < 0) return fail(
            "the bot has no working " + (fix.tool == GregTechBlocks.WRENCH ? "wrench" : "wire cutter")
                + " left for "
                + fix.what
                + " at "
                + at);
        if (!hold(slot)) return Outcome.WORKING;
        if (!planned.contains(at) || world.stateOf(fix.on) != State.BUILT)
            return fail(BuildWorld.name(fix.on.item) + " at " + at + " is gone");
        count(key);
        clicked = key;
        if (fix.connects != null) {
            // Noted before the click, so a stop right after it still tells of a generator that may be live.
            connecting.add(fix.connects);
            report();
        }
        rightClick(at, fix.side, fix.sneak);
        return Outcome.WORKING;
    }

    // ---- the player ----

    /**
     * The side of the position whose neighbour to place the block against, or -1. A pipe connects to what it is placed
     * against, and to what is placed against it, so a neighbour it must not connect to does not serve.
     */
    private int support(Placement placement) {
        Pos at = BuildRules.at(placement);
        int best = -1, bestRank = Integer.MAX_VALUE;
        for (int side = 0; side < 6; side++) {
            Pos beside = BuildRules.beside(at, side);
            if (unreachable.contains(beside)) continue;
            int rank;
            if (!world.blocks()
                .containsKey(beside)) {
                if (!world.isPlainSupport(beside, side ^ 1)) continue;
                rank = 1;
            } else {
                Placement to = world.builtBeside(placement, side);
                if (to == null) continue;
                boolean carries = BuildWorld.isCarrier(placement), carriesTo = BuildWorld.isCarrier(to);
                if (carries && carriesTo) {
                    if (placement.kind == to.kind && !BuildWorld.sameNetwork(placement, to)) continue;
                    rank = placement.kind == to.kind ? 0 : 1;
                } else if (carries || carriesTo) {
                    if (BuildWorld.isGenerator(carries ? to : placement)) continue;
                    rank = 2;
                } else rank = 1;
            }
            if (rank < bestRank) {
                best = side;
                bestRank = rank;
            }
        }
        return best;
    }

    /** Walks within reach of a planned block; null once there. */
    private Outcome reach(Pos at) {
        PlayerNavigator.Step walk = host.walk(Goal.interactOutside(at, planned), "build reach " + at);
        if (walk == PlayerNavigator.Step.ARRIVED) return null;
        return walk == PlayerNavigator.Step.FAILED
            ? fail("cannot get within reach of " + at + ": " + host.walkFailure())
            : Outcome.WORKING;
    }

    /** Whether the bot's body is out of the cell; if not, it moves to the middle of its own. */
    private boolean clearOf(Pos at) {
        if (!player.boundingBox
            .intersectsWith(AxisAlignedBB.getBoundingBox(at.x, at.y, at.z, at.x + 1, at.y + 1, at.z + 1))) return true;
        Pos stand = PlayerNavigator.standPosition(mc.theWorld, player);
        if (stand != null) {
            player.motionX = Math.max(-0.1D, Math.min(0.1D, stand.x + 0.5D - player.posX));
            player.motionZ = Math.max(-0.1D, Math.min(0.1D, stand.z + 0.5D - player.posZ));
        }
        return false;
    }

    private int carried(StackKey key) {
        int count = 0;
        for (ItemStack stack : player.inventory.mainInventory)
            if (stack != null && key.matches(host.keyOf(stack))) count += stack.stackSize;
        return count;
    }

    /** The slot holding the item, one without stored contents first, or -1. */
    private int slotOf(StackKey key) {
        int found = -1;
        for (int i = 0; i < player.inventory.mainInventory.length; i++) {
            ItemStack stack = player.inventory.mainInventory[i];
            if (stack == null || !key.matches(host.keyOf(stack))) continue;
            if (!stack.hasTagCompound()) return i;
            if (found < 0) found = i;
        }
        return found;
    }

    /** An empty slot, or one whose item does nothing when a machine is right-clicked with it. */
    private int harmlessSlot() {
        int found = -1;
        for (int i = 0; i < player.inventory.mainInventory.length; i++) {
            ItemStack stack = player.inventory.mainInventory[i];
            if (stack == null) return i;
            Item item = stack.getItem();
            if (found < 0 && stack.isStackable() && item.getClass() == Item.class) found = i;
        }
        return found;
    }

    /** Takes the slot into the hand; false while the server has yet to answer the swap. */
    private boolean hold(int slot) {
        if (player.openContainer != player.inventoryContainer) player.closeScreen();
        if (slot < 9) {
            player.inventory.currentItem = slot;
            return true;
        }
        sync.click(mc, player.inventoryContainer.windowId, slot, player.inventory.currentItem, 2);
        return false;
    }

    /** The side a block's front should have from the start, which it takes from where the player looks, or -1. */
    private static int facingToPlace(Placement placement, Object prototype) {
        if (!GregTechBlocks.isBasicMachine(prototype)) return frontOf(placement);
        // A basic machine first outputs opposite its face, so facing away from the output may save the wrench.
        return placement.facing >= 0 ? placement.facing : placement.outputSide >= 2 ? placement.outputSide ^ 1 : -1;
    }

    /** The yaw and pitch to look with for a block placed then to have its front on the side. */
    static float[] lookFor(int facing) {
        // GregTech and vanilla both turn the front toward the player, so the player looks the opposite way.
        if (facing == 1) return new float[] { 0F, 90F };
        if (facing == 0) return new float[] { 0F, -90F };
        return new float[] { facing == 5 ? 90F : facing == 3 ? 180F : facing == 4 ? 270F : 0F, 0F };
    }

    private void face(int facing) {
        if (facing >= 0) {
            float[] look = lookFor(facing);
            player.rotationYaw = look[0];
            player.rotationPitch = look[1];
        } else player.rotationPitch = 0F;
        // The server goes by the last look it was sent, and the click must not overtake it.
        mc.getNetHandler()
            .addToSendQueue(
                new C03PacketPlayer.C05PacketPlayerLook(player.rotationYaw, player.rotationPitch, player.onGround));
    }

    /**
     * Right-clicks the middle of a block's side with the held item, then sends a click that does nothing in the
     * inventory: the server answers in order, so once it has answered that one the client has seen what this one did.
     */
    private void rightClick(Pos at, int side, boolean sneak) {
        boolean sneaking = player.movementInput.sneak;
        if (sneaking != sneak) sneak(sneak);
        mc.playerController.onPlayerRightClick(
            player,
            mc.theWorld,
            player.getCurrentEquippedItem(),
            at.x,
            at.y,
            at.z,
            side,
            Vec3.createVectorHelper(
                at.x + (side == 5 ? 1D : side == 4 ? 0D : 0.5D),
                at.y + (side == 1 ? 1D : side == 0 ? 0D : 0.5D),
                at.z + (side == 3 ? 1D : side == 2 ? 0D : 0.5D)));
        player.swingItem();
        if (sneaking != sneak) sneak(sneaking);
        host.blockChanged(at);
        if (player.openContainer == player.inventoryContainer && player.inventory.getItemStack() == null)
            sync.click(mc, player.inventoryContainer.windowId, OUTSIDE_WINDOW, 0, 0);
        settleTicks = SETTLE_TICKS;
        sinceClicked = 0;
    }

    private void sneak(boolean sneak) {
        player.movementInput.sneak = sneak;
        mc.getNetHandler()
            .addToSendQueue(new C0BPacketEntityAction(player, sneak ? 1 : 2));
    }

    // ---- reporting ----

    private int tried(String key) {
        Integer count = tries.get(key);
        return count == null ? 0 : count.intValue();
    }

    private void count(String key) {
        tries.put(key, Integer.valueOf(tried(key) + 1));
    }

    private Outcome fail(String why) {
        if (building) report();
        message = why;
        return Outcome.FAILED;
    }

    private static String describe(Step step) {
        Placement placement = step.placement;
        return (step.connectsGenerator ? "connecting " : "") + BuildWorld.name(placement.item)
            + " at "
            + BuildRules.at(placement)
            + (placement.purpose.isEmpty() ? "" : " (" + placement.purpose + ")");
    }

    /** Keeps the bot's word on a part-built plan up to date, for when the build stops here. */
    private void report() {
        int built = 0, unseen = 0, generators = 0, connected = 0, unsure = 0;
        for (Step step : steps) {
            if (!step.connectsGenerator) {
                State state = world.stateOf(step.placement);
                if (state == State.BUILT) built++;
                else if (state == State.EMPTY && step.placement.kind != Placement.Kind.COVER
                    && placed.contains(BuildRules.at(step.placement))) unseen++;
                continue;
            }
            generators++;
            boolean powered = false;
            for (int side = 0; side < 6; side++) powered |= isPowered(step.placement, side);
            if (powered) connected++;
            else if (connecting.contains(step.placement)) unsure++;
        }
        host.unfinished(
            plan.id,
            built + unseen == 0 ? null
                : "built " + built
                    + " of "
                    + plan.placements.size()
                    + " placements of plan "
                    + plan.id
                    + (unseen == 0 ? "" : " and may have placed " + unseen + " more")
                    + (generators == 0 ? ""
                        : connected + unsure == 0 ? "; the generators are not yet connected"
                            : "; " + connected + " of " + generators + " generators are connected")
                    + (unsure == 0 ? "" : " and " + unsure + " more may be")
                    + "; buildLine "
                    + plan.id
                    + " goes on with it until the game restarts or joins another server, which loses the plan: then clear"
                    + " the blocks by hand and lay out a new one");
    }

    private static String listed(List<String> what) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < Math.min(what.size(), MAX_LISTED); i++) text.append(i == 0 ? "" : ", ")
            .append(what.get(i));
        if (what.size() > MAX_LISTED) text.append(" and ")
            .append(what.size() - MAX_LISTED)
            .append(" more");
        return text.toString();
    }
}
