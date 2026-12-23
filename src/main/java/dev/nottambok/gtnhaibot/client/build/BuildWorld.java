package dev.nottambok.gtnhaibot.client.build;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.block.BlockDispenser;
import net.minecraft.block.BlockFurnace;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import dev.nottambok.gtnhaibot.client.build.BuildRules.State;
import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.machines.GregTechBlocks;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;

/** A plan against the world as the client sees it: what is built, and how its pipes and cables should connect. */
final class BuildWorld implements BuildRules.Site, VoltageCheck.Grid {

    final World world;
    private final Map<Pos, Placement> blocks = new HashMap<Pos, Placement>();

    BuildWorld(World world, List<Placement> placements) {
        this.world = world;
        for (Placement placement : placements)
            if (placement.kind != Placement.Kind.COVER) blocks.put(BuildRules.at(placement), placement);
    }

    Map<Pos, Placement> blocks() {
        return blocks;
    }

    TileEntity tile(Pos at) {
        return world.getTileEntity(at.x, at.y, at.z);
    }

    boolean isLoaded(Pos at) {
        return !world.getChunkFromBlockCoords(at.x, at.z)
            .isEmpty();
    }

    boolean isAir(Pos at) {
        return world.getBlock(at.x, at.y, at.z)
            .isAir(world, at.x, at.y, at.z);
    }

    // ---- items ----

    static ItemStack stack(StackKey key) {
        Object item = Item.itemRegistry.getObject(key.getItemId());
        return item instanceof Item ? new ItemStack((Item) item, 1, key.getDamage()) : null;
    }

    /** The item's name and the ID crafting it takes. */
    static String name(StackKey key) {
        try {
            return stack(key).getDisplayName() + " (" + key.getItemId() + "@" + key.getDamage() + ")";
        } catch (RuntimeException ex) {
            return key.canonical();
        }
    }

    /** GregTech's template of the block a placement puts in, or null for any other block. */
    static Object prototype(Placement placement) {
        ItemStack stack = placement.kind == Placement.Kind.COVER ? null : stack(placement.item);
        return stack != null && GregTechBlocks.isMachineItem(stack.getItem())
            ? GregTechBlocks.prototype(placement.item.getDamage())
            : null;
    }

    static boolean isGenerator(Placement placement) {
        return placement.kind == Placement.Kind.GENERATOR || GregTechBlocks.onlyMakesPower(prototype(placement));
    }

    /** The kind of pipe or cable the block is, or null. */
    static Placement.Kind carrier(Object meta) {
        return GregTechBlocks.isCable(meta) ? Placement.Kind.CABLE
            : GregTechBlocks.isItemPipe(meta) ? Placement.Kind.ITEM_PIPE
                : GregTechBlocks.isFluidPipe(meta) ? Placement.Kind.FLUID_PIPE : null;
    }

    // ---- what is built ----

    /** Whether a GregTech block stands there that the server has not described to the client yet. */
    boolean isUndescribed(Placement placement) {
        ItemStack stack = stack(placement.item);
        Pos at = BuildRules.at(placement);
        return placement.kind != Placement.Kind.COVER && stack != null
            && GregTechBlocks.isMachineItem(stack.getItem())
            && world.getBlock(at.x, at.y, at.z) == Block.getBlockFromItem(stack.getItem())
            && GregTechBlocks.meta(tile(at)) == null;
    }

    @Override
    public State stateOf(Placement placement) {
        Pos at = BuildRules.at(placement);
        ItemStack stack = stack(placement.item);
        if (placement.kind == Placement.Kind.COVER) {
            Placement base = blocks.get(at);
            if (base == null || stateOf(base) != State.BUILT || !GregTechBlocks.hasCover(tile(at), placement.side))
                return State.EMPTY;
            ItemStack cover = GregTechBlocks.cover(tile(at), placement.side);
            return stack != null && cover != null
                && cover.getItem() == stack.getItem()
                && cover.getItemDamage() == stack.getItemDamage() ? State.BUILT : State.BLOCKED;
        }
        if (isAir(at)) return State.EMPTY;
        Block block = world.getBlock(at.x, at.y, at.z);
        if (stack == null || block != Block.getBlockFromItem(stack.getItem())) return State.BLOCKED;
        int damage = placement.item.getDamage();
        if (GregTechBlocks.isMachineItem(stack.getItem()))
            return GregTechBlocks.id(tile(at)) == damage ? State.BUILT : State.BLOCKED;
        int meta = world.getBlockMetadata(at.x, at.y, at.z);
        return block.damageDropped(meta) == damage || block.getDamageValue(world, at.x, at.y, at.z) == damage
            ? State.BUILT
            : State.BLOCKED;
    }

    /** What stands at the position, for reports. */
    String describe(Pos at) {
        TileEntity tile = tile(at);
        if (GregTechBlocks.meta(tile) != null) return GregTechBlocks.name(tile);
        return Block.blockRegistry.getNameForObject(world.getBlock(at.x, at.y, at.z)) + "@"
            + world.getBlockMetadata(at.x, at.y, at.z);
    }

    /** The side a block that is not GregTech's faces, or -1 when the bot cannot tell. */
    int plainFacing(Pos at) {
        Block block = world.getBlock(at.x, at.y, at.z);
        return block instanceof BlockChest || block instanceof BlockFurnace || block instanceof BlockDispenser
            ? world.getBlockMetadata(at.x, at.y, at.z) & 7
            : -1;
    }

    // ---- turning ----

    /** Whether a built basic machine's face is on another side than planned. */
    boolean isFaceTurned(Placement placement) {
        TileEntity tile = tile(BuildRules.at(placement));
        return placement.facing >= 0 && GregTechBlocks.isBasicMachine(GregTechBlocks.meta(tile))
            && GregTechBlocks.mainFacing(tile) != placement.facing;
    }

    /** Whether a built GregTech block's front is on another side than planned. */
    boolean isFrontTurned(Placement placement) {
        TileEntity tile = tile(BuildRules.at(placement));
        int front = frontOf(placement);
        return front >= 0 && GregTechBlocks.meta(tile) != null && GregTechBlocks.frontFacing(tile) != front;
    }

    /** The side the front of the built block should be on, or -1 when it does not matter. */
    int frontOf(Placement placement) {
        return GregTechBlocks.isBasicMachine(GregTechBlocks.meta(tile(BuildRules.at(placement)))) ? placement.outputSide
            : plainFrontOf(placement);
    }

    /** The side the front of anything but a basic machine goes on: GregTech keeps no separate output side for those. */
    static int plainFrontOf(Placement placement) {
        return placement.facing >= 0 ? placement.facing : placement.outputSide;
    }

    // ---- connections ----

    /**
     * Whether two planned pipes or cables belong together. Cables of one voltage do whatever their thickness; cables of
     * different voltages are different networks even side by side.
     */
    static boolean sameNetwork(Placement a, Placement b) {
        return a.kind == b.kind && (a.kind != Placement.Kind.CABLE
            || GregTechBlocks.cableVoltage(prototype(a)) == GregTechBlocks.cableVoltage(prototype(b)));
    }

    static boolean isCarrier(Placement placement) {
        return placement.kind == Placement.Kind.CABLE || placement.kind == Placement.Kind.ITEM_PIPE
            || placement.kind == Placement.Kind.FLUID_PIPE;
    }

    /**
     * Whether the built pipe or cable should connect on the side: only to a built block of the plan that can take what
     * it carries. The plan has no list of connections, so everything of it side by side that fits is meant to connect,
     * except a machine's face, and a power source whose voltage would burn the cable.
     */
    boolean wantsLink(Placement carrier, int side) {
        Placement to = builtBeside(carrier, side);
        if (to == null) return false;
        if (isCarrier(to)) return sameNetwork(carrier, to);
        Pos at = BuildRules.at(carrier);
        TileEntity tile = tile(BuildRules.beside(at, side));
        if (GregTechBlocks.isBasicMachine(GregTechBlocks.meta(tile)) && GregTechBlocks.mainFacing(tile) == (side ^ 1))
            return false;
        if (carrier.kind == Placement.Kind.CABLE && (GregTechBlocks.outputSides(tile) & 1 << (side ^ 1)) != 0
            && GregTechBlocks.outputVoltage(tile) > GregTechBlocks.cableVoltage(GregTechBlocks.meta(tile(at))))
            return false;
        return GregTechBlocks.canConnect(tile(at), side, tile);
    }

    boolean isLinked(Pos carrier, int side) {
        return (GregTechBlocks.links(tile(carrier)) & 1 << side) != 0;
    }

    Placement builtBeside(Placement placement, int side) {
        Placement to = blocks.get(BuildRules.beside(BuildRules.at(placement), side));
        return to != null && stateOf(to) == State.BUILT ? to : null;
    }

    // ---- power ----

    @Override
    public VoltageCheck.Cell at(Pos at) {
        if (!isLoaded(at)) return VoltageCheck.Cell.unknown("part of the network that is not loaded");
        TileEntity tile = tile(at);
        if (tile == null) return null;
        Object meta = GregTechBlocks.meta(tile);
        if (meta == null) return GregTechBlocks.isGregTech(tile) || GregTechBlocks.takesOtherPower(tile)
            ? VoltageCheck.Cell.unknown(describe(at))
            : null;
        String name = GregTechBlocks.name(tile);
        if (GregTechBlocks.isCable(meta))
            return VoltageCheck.Cell.cable(name, GregTechBlocks.cableVoltage(meta), GregTechBlocks.links(tile));
        if (carrier(meta) != null) return null;
        return VoltageCheck.Cell.block(
            name,
            GregTechBlocks.inputVoltage(tile),
            GregTechBlocks.inputSides(tile),
            GregTechBlocks.outputVoltage(tile),
            GregTechBlocks.outputSides(tile));
    }

    // ---- placing ----

    /**
     * Whether a block can be placed against the side of this one, which is right-clicked while sneaking, so it is not
     * used. Outside the plan only plain full blocks without a tile entity serve, such as the ground: nothing there
     * could react.
     */
    boolean isPlainSupport(Pos at, int side) {
        if (at.y < 0 || at.y > 255) return false;
        Block block = world.getBlock(at.x, at.y, at.z);
        return block != null && block != Blocks.air
            && !block.getMaterial()
                .isLiquid()
            && !block.isReplaceable(world, at.x, at.y, at.z)
            && !block.hasTileEntity(world.getBlockMetadata(at.x, at.y, at.z))
            && tile(at) == null
            && world.isSideSolid(at.x, at.y, at.z, ForgeDirection.getOrientation(side), false);
    }
}
