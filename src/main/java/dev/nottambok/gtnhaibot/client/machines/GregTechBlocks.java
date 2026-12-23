package dev.nottambok.gtnhaibot.client.machines;

import java.lang.reflect.Method;
import java.util.Collection;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * What building needs to know of GregTech's blocks, items and tools, read through reflection as
 * {@link GregTechMachines} does. Sides are ForgeDirection ordinals and side masks have bit {@code 1 << side} set, as
 * GregTech's own do.
 */
public final class GregTechBlocks {

    private static final String MTE = "gregtech.api.metatileentity.implementations.";
    public static final int WRENCH = 0, WIRE_CUTTER = 1;
    private static final String[] TOOL_LISTS = { "sWrenchList", "sWireCutterList" };
    /** One use of a tool on a machine or pipe costs this much durability, or EU for an electric tool. */
    private static final long TOOL_USE_COST = 100L;

    /** IC2 and RF blocks, which GregTech cables power too. */
    private static final String[] OTHER_POWER = { "ic2.api.energy.tile.IEnergySink",
        "cofh.api.energy.IEnergyReceiver" };

    private GregTechBlocks() {}

    // ---- items ----

    /** Whether the item places a GregTech machine, cable or pipe, which its damage value names. */
    public static boolean isMachineItem(Item item) {
        return item != null && isA(item.getClass(), "gregtech.common.blocks.ItemMachines");
    }

    /** GregTech's own template of the machine, cable or pipe with the ID, or null. */
    public static Object prototype(int id) {
        try {
            Object[] all = (Object[]) Class.forName("gregtech.api.GregTechAPI")
                .getField("METATILEENTITIES")
                .get(null);
            return id > 0 && id < all.length ? all[id] : null;
        } catch (Exception ex) {
            return null;
        }
    }

    public static boolean isCoverItem(ItemStack stack) {
        try {
            return Boolean.TRUE.equals(
                Class.forName("gregtech.api.covers.CoverRegistry")
                    .getMethod("isCover", ItemStack.class)
                    .invoke(null, stack));
        } catch (Exception ex) {
            return false;
        }
    }

    /**
     * How many machines or pipes the tool can still be used on, or 0 when the stack is no such tool. Only GregTech's
     * own
     * tools count: an IC2 wrench takes a machine off instead of turning it. A wrench in line mode does not count
     * either, since it changes every pipe in a row, even those outside a plan.
     */
    public static long toolUses(ItemStack stack, int tool) {
        if (stack == null || !isA(
            stack.getItem()
                .getClass(),
            "gregtech.api.items.MetaGeneratedTool")) return 0L;
        try {
            Object list = Class.forName("gregtech.api.GregTechAPI")
                .getField(TOOL_LISTS[tool])
                .get(null);
            if (!Boolean.TRUE.equals(
                Class.forName("gregtech.api.util.GTUtility")
                    .getMethod("isStackInList", ItemStack.class, Collection.class)
                    .invoke(null, stack, list)))
                return 0L;
            Class<?> tools = Class.forName("gregtech.api.items.MetaGeneratedTool");
            if (tool == WRENCH && toolStat(tools, "getToolMode", stack) != 0L) return 0L;
            long uses = (toolStat(tools, "getToolMaxDamage", stack) - toolStat(tools, "getToolDamage", stack))
                / TOOL_USE_COST;
            if (tools.getMethod("getElectricStats", ItemStack.class)
                .invoke(stack.getItem(), stack) != null) {
                Object charge = tools.getMethod("getRealCharge", ItemStack.class)
                    .invoke(stack.getItem(), stack);
                uses = Math.min(uses, ((Number) charge).longValue() / TOOL_USE_COST);
            }
            return Math.max(0L, uses);
        } catch (Exception ex) {
            return 0L;
        }
    }

    private static long toolStat(Class<?> tools, String name, ItemStack stack) throws Exception {
        return ((Number) tools.getMethod(name, ItemStack.class)
            .invoke(null, stack)).longValue();
    }

    // ---- kinds, asked of a template or of a placed block's meta tile entity ----

    public static boolean isBasicMachine(Object meta) {
        return is(meta, MTE + "MTEBasicMachine");
    }

    public static boolean isCable(Object meta) {
        return is(meta, MTE + "MTECable");
    }

    public static boolean isItemPipe(Object meta) {
        return is(meta, MTE + "MTEItemPipe");
    }

    public static boolean isFluidPipe(Object meta) {
        return is(meta, MTE + "MTEFluidPipe");
    }

    /** Whether it puts power out and takes none in, as generators and dynamo hatches do. */
    public static boolean onlyMakesPower(Object meta) {
        return flag(meta, "isEnetOutput") && !flag(meta, "isEnetInput");
    }

    /** Whether cables and power sources beside it can power it. */
    public static boolean takesPower(Object meta) {
        return flag(meta, "isEnetInput");
    }

    /**
     * The side to click with a wrench for the front to turn to a side. MTEBuffer.onWrenchRightClick turns the front
     * away from the click, so that the output comes out at it; every other block turns its front to it.
     */
    public static int wrenchSide(Object meta, int front) {
        return is(meta, MTE + "MTEBuffer") ? front ^ 1 : front;
    }

    /** The voltage a cable is rated for; a higher one burns it. -1 when unknown. */
    public static long cableVoltage(Object meta) {
        return number(meta, "mVoltage");
    }

    /** The voltage of its tier, which for a generator is what it puts out, or -1 when it has none. */
    public static long tierVoltage(Object meta) {
        long tier = number(meta, "mTier");
        try {
            long[] voltages = (long[]) Class.forName("gregtech.api.enums.GTValues")
                .getField("V")
                .get(null);
            return tier < 0 || tier >= voltages.length ? -1L : voltages[(int) tier];
        } catch (Exception ex) {
            return -1L;
        }
    }

    // ---- placed blocks, as the server last described them to the client ----

    public static boolean isGregTech(TileEntity tile) {
        return tile != null && GregTechMachines.available() && GregTechMachines.gregTechTile.isInstance(tile);
    }

    /** What the block is; null until the server's description of it has arrived. */
    public static Object meta(TileEntity tile) {
        if (!isGregTech(tile)) return null;
        try {
            return GregTechMachines.invoke(tile, "getMetaTileEntity");
        } catch (Exception ex) {
            return null;
        }
    }

    /** The ID of the placed block, which is the damage value of its item, or -1. */
    public static int id(TileEntity tile) {
        try {
            return ((Number) GregTechMachines.invoke(tile, "getMetaTileID")).intValue();
        } catch (Exception ex) {
            return -1;
        }
    }

    public static String name(TileEntity tile) {
        Object meta = meta(tile);
        try {
            return String.valueOf(GregTechMachines.invoke(meta, "getLocalName"));
        } catch (Exception ex) {
            return "GregTech block";
        }
    }

    /** The side its front is on. A basic machine outputs there; its face is {@link #mainFacing}. */
    public static int frontFacing(TileEntity tile) {
        try {
            return side(GregTechMachines.invoke(tile, "getFrontFacing"));
        } catch (Exception ex) {
            return -1;
        }
    }

    public static int mainFacing(TileEntity tile) {
        try {
            return side(GregTechMachines.field(meta(tile), "mMainFacing"));
        } catch (Exception ex) {
            return -1;
        }
    }

    /** The sides a pipe or cable is connected on; 0 for anything else. */
    public static int links(TileEntity tile) {
        Object meta = meta(tile);
        if (!isCable(meta) && !isItemPipe(meta) && !isFluidPipe(meta)) return 0;
        try {
            return ((Number) GregTechMachines.invoke(tile, "getConnections")).intValue() & 63;
        } catch (Exception ex) {
            return 0;
        }
    }

    /**
     * Whether the pipe or cable could connect on the side to the block there, by GregTech's own test; also true when
     * the test cannot be run here, so the connection is then tried and checked.
     */
    public static boolean canConnect(TileEntity carrier, int side, TileEntity to) {
        Object meta = meta(carrier);
        try {
            return Boolean.TRUE.equals(
                meta.getClass()
                    .getMethod("canConnect", ForgeDirection.class, TileEntity.class)
                    .invoke(meta, ForgeDirection.getOrientation(side), to));
        } catch (Exception ex) {
            return true;
        }
    }

    public static boolean hasCover(TileEntity tile, int side) {
        try {
            return Boolean.TRUE.equals(askSide(tile, "hasCoverAtSide", side));
        } catch (Exception ex) {
            return true;
        }
    }

    /** The cover's item, or null for none or an unknown one. */
    public static ItemStack cover(TileEntity tile, int side) {
        try {
            Object item = askSide(tile, "getCoverItemAtSide", side);
            return item instanceof ItemStack ? (ItemStack) item : null;
        } catch (Exception ex) {
            return null;
        }
    }

    /** The sides the block takes power in on. */
    public static int inputSides(TileEntity tile) {
        return energySides(tile, "inputEnergyFrom");
    }

    /** The sides the block puts power out on. */
    public static int outputSides(TileEntity tile) {
        return energySides(tile, "outputsEnergyTo");
    }

    /** The most voltage it takes; more makes it explode. */
    public static long inputVoltage(TileEntity tile) {
        return voltage(tile, "getInputVoltage");
    }

    public static long outputVoltage(TileEntity tile) {
        // A generator switched off reports none, and may be switched on later.
        long now = voltage(tile, "getOutputVoltage");
        return now > 0L || !onlyMakesPower(meta(tile)) ? now : tierVoltage(meta(tile));
    }

    /** Whether another mod's block takes power from GregTech cables, at a voltage the bot cannot read. */
    public static boolean takesOtherPower(TileEntity tile) {
        for (String name : OTHER_POWER) try {
            if (Class.forName(name)
                .isInstance(tile)) return true;
        } catch (Exception absent) {}
        return false;
    }

    private static long voltage(TileEntity tile, String name) {
        try {
            return ((Number) GregTechMachines.invoke(tile, name)).longValue();
        } catch (Exception ex) {
            return -1L;
        }
    }

    private static int energySides(TileEntity tile, String name) {
        if (!isGregTech(tile)) return 0;
        int sides = 0;
        try {
            Method ask = tile.getClass()
                .getMethod(name, ForgeDirection.class, boolean.class);
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS)
                if (Boolean.TRUE.equals(ask.invoke(tile, side, Boolean.FALSE))) sides |= 1 << side.ordinal();
        } catch (Exception ex) {
            // What cannot be read counts as open on every side, so the voltage check never passes over it.
            return 63;
        }
        return sides;
    }

    private static Object askSide(TileEntity tile, String name, int side) throws Exception {
        return tile.getClass()
            .getMethod(name, ForgeDirection.class)
            .invoke(tile, ForgeDirection.getOrientation(side));
    }

    private static int side(Object direction) {
        int side = direction instanceof ForgeDirection ? ((ForgeDirection) direction).ordinal() : 6;
        return side < 6 ? side : -1;
    }

    private static boolean flag(Object meta, String name) {
        try {
            return meta != null && Boolean.TRUE.equals(GregTechMachines.invoke(meta, name));
        } catch (Exception ex) {
            return false;
        }
    }

    private static long number(Object meta, String field) {
        try {
            return ((Number) GregTechMachines.field(meta, field)).longValue();
        } catch (Exception ex) {
            return -1L;
        }
    }

    private static boolean is(Object meta, String className) {
        return meta != null && isA(meta.getClass(), className);
    }

    /** By name, so a class the pack lacks is no error. */
    private static boolean isA(Class<?> type, String className) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) if (className.equals(c.getName())) return true;
        return false;
    }
}
