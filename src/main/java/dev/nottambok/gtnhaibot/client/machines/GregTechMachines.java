package dev.nottambok.gtnhaibot.client.machines;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketBuffer;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

/**
 * Reads GregTech machines through reflection, so the mod needs no GregTech dependency and degrades to nothing on a
 * pack without it. Only single-block basic machines are operable: they share one GUI and inventory layout.
 */
public final class GregTechMachines {

    /** A machine found in the world. */
    public static final class Machine {

        public final int x, y, z;
        public final String name;
        public final List<String> recipeMaps;
        /** The highest EU/t a recipe may draw on this machine. */
        public final long voltage;
        /**
         * True for single-block basic machines the bot may load and empty: switched on and without covers, since a
         * cover (conveyor, robot arm) moves items on its own and marks a machine that belongs to an automated line.
         */
        public final boolean operable;
        public final boolean active;
        /** False for steam machines, which are slower and stop when their boiler runs dry. */
        public final boolean electric;

        Machine(int x, int y, int z, String name, List<String> recipeMaps, long voltage, boolean operable,
            boolean active, boolean electric) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.name = name;
            this.recipeMaps = recipeMaps;
            this.voltage = voltage;
            this.operable = operable;
            this.active = active;
            this.electric = electric;
        }
    }

    /** Where a basic machine keeps each kind of slot, as indices into its inventory. */
    public static final class Layout {

        public final int firstInput, inputCount, firstOutput, outputCount, circuitSlot;

        Layout(int firstInput, int inputCount, int firstOutput, int outputCount, int circuitSlot) {
            this.firstInput = firstInput;
            this.inputCount = inputCount;
            this.firstOutput = firstOutput;
            this.outputCount = outputCount;
            this.circuitSlot = circuitSlot;
        }

        public boolean isInput(int index) {
            return index >= firstInput && index < firstInput + inputCount;
        }

        public boolean isOutput(int index) {
            return index >= firstOutput && index < firstOutput + outputCount;
        }
    }

    static Class<?> gregTechTile;
    private static Class<?> basicMachine;
    private static Class<?> recipeMapWorkable;
    private static Class<?> slotItemHandler;
    /** MTECleanroom's own test of a block in its structure, which reads the world the client sees. */
    private static Method cleanroomBlockType;
    private static long[] voltages;
    private static boolean loaded;

    private GregTechMachines() {}

    static synchronized boolean available() {
        if (!loaded) {
            loaded = true;
            try {
                gregTechTile = Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity");
                basicMachine = Class.forName("gregtech.api.metatileentity.implementations.MTEBasicMachine");
                recipeMapWorkable = Class.forName("gregtech.api.interfaces.tileentity.RecipeMapWorkable");
                voltages = (long[]) Class.forName("gregtech.api.enums.GTValues")
                    .getField("V")
                    .get(null);
            } catch (Exception ex) {
                gregTechTile = null;
            }
            try {
                slotItemHandler = Class.forName("com.gtnewhorizons.modularui.api.forge.SlotItemHandler");
            } catch (Exception ignored) {}
            if (gregTechTile != null) try {
                cleanroomBlockType = Class.forName("gregtech.common.tileentities.machines.multi.MTECleanroom")
                    .getDeclaredMethod("getBlockType", gregTechTile, int.class, int.class, int.class, int.class);
                cleanroomBlockType.setAccessible(true);
            } catch (Exception ignored) {}
        }
        return gregTechTile != null;
    }

    /** The machine at a tile entity, or null when it is not a GregTech machine with recipes. */
    public static Machine read(TileEntity tile) {
        if (tile == null || !available() || !gregTechTile.isInstance(tile)) return null;
        try {
            Object meta = invoke(tile, "getMetaTileEntity");
            if (meta == null || !recipeMapWorkable.isInstance(meta)) return null;
            List<String> maps = new ArrayList<String>();
            Object available = invoke(meta, "getAvailableRecipeMaps");
            if (available instanceof Collection) {
                for (Object map : (Collection<?>) available) addMap(maps, map);
            }
            if (maps.isEmpty()) addMap(maps, invoke(meta, "getRecipeMap"));
            if (maps.isEmpty()) return null;
            boolean operable = basicMachine.isInstance(meta) && !Boolean.FALSE.equals(invoke(tile, "isAllowedToWork"))
                && !hasCover(tile);
            long voltage = 0L;
            Object maxInput = invoke(meta, "maxEUInput");
            if (maxInput instanceof Number) voltage = ((Number) maxInput).longValue();
            boolean electric = voltage > 0;
            if (operable) {
                Object tier = field(meta, "mTier");
                // Steam machines report no electrical input; they run the low-voltage recipes of their tier.
                if (voltage <= 0 && tier instanceof Number)
                    voltage = voltages[Math.max(0, Math.min(voltages.length - 1, ((Number) tier).intValue()))];
            }
            Object name = invoke(meta, "getLocalName");
            Object active = invoke(tile, "isActive");
            return new Machine(
                tile.xCoord,
                tile.yCoord,
                tile.zCoord,
                name == null ? "machine" : String.valueOf(name),
                Collections.unmodifiableList(maps),
                voltage,
                operable,
                Boolean.TRUE.equals(active),
                electric);
        } catch (Exception ex) {
            return null;
        }
    }

    /** The slot layout of the basic machine at a tile entity, or null. */
    public static Layout layout(TileEntity tile) {
        Object meta = basicMeta(tile);
        if (meta == null) return null;
        try {
            Object outputs = field(meta, "mOutputItems");
            return new Layout(
                ((Number) invoke(meta, "getInputSlot")).intValue(),
                ((Number) field(meta, "mInputSlotCount")).intValue(),
                ((Number) invoke(meta, "getOutputSlot")).intValue(),
                outputs instanceof ItemStack[] ? ((ItemStack[]) outputs).length : 0,
                ((Number) invoke(meta, "getCircuitSlot")).intValue());
        } catch (Exception ex) {
            return null;
        }
    }

    /** The machine's own inventory, which the client mirrors while its GUI is open. */
    public static ItemStack stackInSlot(TileEntity tile, int index) {
        Object meta = basicMeta(tile);
        if (meta == null) return null;
        try {
            ItemStack[] inventory = (ItemStack[]) field(meta, "mInventory");
            return index >= 0 && index < inventory.length ? inventory[index] : null;
        } catch (Exception ex) {
            return null;
        }
    }

    public static boolean isActive(TileEntity tile) {
        try {
            return tile != null && Boolean.TRUE.equals(invoke(tile, "isActive"));
        } catch (Exception ex) {
            return false;
        }
    }

    /**
     * True when the machine would push finished items out of its output face, where the bot cannot collect them: GT
     * does so when item auto-output is on, the output face differs from the main face, and something is attached
     * there. The client learns the auto-output setting only once the machine's GUI has synced it. Unknown counts as
     * true, so a machine is never trusted blindly.
     */
    public static boolean outputsAutomatically(TileEntity tile) {
        return pushesOut(tile, Setting.ITEM_AUTO_OUTPUT, "getTileEntityAtSide");
    }

    /**
     * As {@link #outputsAutomatically} for the output tank: with fluid auto-output on, GT pours it into a tank or pipe
     * at the output face.
     */
    public static boolean outputsFluidsAutomatically(TileEntity tile) {
        return pushesOut(tile, Setting.FLUID_AUTO_OUTPUT, "getITankContainerAtSide");
    }

    private static boolean pushesOut(TileEntity tile, Setting setting, String neighbourAtSide) {
        Object meta = basicMeta(tile);
        if (meta == null) return true;
        try {
            if (!Boolean.TRUE.equals(field(meta, setting.field))) return false;
            Object front = invoke(tile, "getFrontFacing");
            if (front == null || front.equals(field(meta, "mMainFacing"))) return false;
            return tile.getClass()
                .getMethod(neighbourAtSide, ForgeDirection.class)
                .invoke(tile, front) != null;
        } catch (Exception ex) {
            return true;
        }
    }

    /** A machine setting the bot may change, the way a player does: with a click on its button in the machine's GUI. */
    public enum Setting {

        /** A basic machine's item auto-output, the field its GUI button toggles, and that button's icon. */
        ITEM_AUTO_OUTPUT("itemAutoOutput", "item auto-output", "mItemTransfer", "OVERLAY_BUTTON_AUTOOUTPUT_ITEM"),
        FLUID_AUTO_OUTPUT("fluidAutoOutput", "fluid auto-output", "mFluidTransfer", "OVERLAY_BUTTON_AUTOOUTPUT_FLUID"),
        /** A multiblock controller's power button. */
        POWER("power", "power", null, null);

        /** The name the companion uses. */
        public final String id;
        public final String label;
        private final String field;
        private final String icon;

        Setting(String id, String label, String field, String icon) {
            this.id = id;
            this.label = label;
            this.field = field;
            this.icon = icon;
        }

        /** The setting with the companion's name, or null for any other. */
        public static Setting byId(String id) {
            for (Setting setting : values()) if (setting.id.equals(id)) return setting;
            return null;
        }
    }

    /**
     * The setting's value as the client last learned it, or null when the machine has no button for it. Auto-output
     * is known only once the machine's GUI has synced it; steam machines show no auto-output buttons.
     */
    public static Boolean setting(TileEntity tile, Setting setting) {
        if (setting == Setting.POWER)
            return GregTechMultiblocks.isController(tile) ? Boolean.valueOf(GregTechMultiblocks.isAllowedToWork(tile))
                : null;
        Object meta = basicMeta(tile);
        if (meta == null) return null;
        try {
            if (Boolean.TRUE.equals(invoke(meta, "isSteampowered"))) return null;
            Object value = field(meta, setting.field);
            return value instanceof Boolean ? (Boolean) value : null;
        } catch (Exception ex) {
            return null;
        }
    }

    /**
     * Clicks the setting's button in the machine GUI that is open, as a player does. An auto-output button is found by
     * its icon, wherever a machine places it. The click changes the setting on the client at once, as a guess, and
     * asks the server for the same. Returns false when the GUI shows no such button.
     */
    public static boolean clickSetting(Container container, TileEntity tile, Setting setting) {
        if (setting == Setting.POWER) return GregTechMultiblocks.clickPowerSwitch(container, tile);
        try {
            Object icon = Class.forName("gregtech.api.gui.modularui.GTUITextures")
                .getField(setting.icon)
                .get(null);
            for (Object widget : syncedWidgets(container)) {
                if (!"com.gtnewhorizons.modularui.common.widget.CycleButtonWidget".equals(
                    widget.getClass()
                        .getName())
                    || field(widget, "texture") != icon) continue;
                widget.getClass()
                    .getMethod("onClick", int.class, boolean.class)
                    .invoke(widget, Integer.valueOf(0), Boolean.FALSE);
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    /** The inside of a cleanroom that is running, where a basic machine may run cleanroom recipes. */
    public static final class Cleanroom {

        private final int minX, minY, minZ, maxX, maxY, maxZ;

        Cleanroom(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
        }

        public boolean contains(int x, int y, int z) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }
    }

    /** MTECleanroom's block masks: its ceiling's filter casings, and what its floor may be built of. */
    private static final int CEILING_FILTER = 2;
    private static final int FLOOR_BLOCKS = 45;
    /** How far a cleanroom's walls may stand from its controller, and its floor lie below it. */
    private static final int MAX_CLEANROOM_HALF_WIDTH = 7;
    private static final int MAX_CLEANROOM_DEPTH = 14;

    /**
     * The inside of the cleanroom whose controller is at the tile, or null when it is no cleanroom controller or is not
     * running. Which machines a cleanroom serves, and how clean it is, are known only on the server; a controller runs
     * only while its structure is formed, and one that stops loses its cleanness. Its walls are found as the server
     * finds them, with the controller's own block test on the blocks the client sees: the filter ceiling around the
     * controller gives the width, the first layer below it made wholly of floor blocks the depth.
     */
    public static Cleanroom cleanroom(TileEntity tile) {
        if (tile == null || !available() || cleanroomBlockType == null || !gregTechTile.isInstance(tile)) return null;
        try {
            Object meta = invoke(tile, "getMetaTileEntity");
            if (!cleanroomBlockType.getDeclaringClass()
                .isInstance(meta) || !Boolean.TRUE.equals(invoke(tile, "isActive"))) return null;
            int dxMin = ceilingEdge(meta, tile, -1, 0);
            int dxMax = ceilingEdge(meta, tile, 1, 0);
            int dzMin = ceilingEdge(meta, tile, 0, -1);
            int dzMax = ceilingEdge(meta, tile, 0, 1);
            if (dxMin == 0 || dxMax == 0 || dzMin == 0 || dzMax == 0) return null;
            // A floor of blocks the client cannot tell apart (some are allowed by the server's config) is taken as
            // deep as a cleanroom may be; a machine below it then fails to start and is left out.
            int dyMin = -MAX_CLEANROOM_DEPTH - 1;
            for (int dy = -3; dy >= -MAX_CLEANROOM_DEPTH; dy--) {
                if (isFloor(meta, tile, dy, dxMin, dxMax, dzMin, dzMax)) {
                    dyMin = dy;
                    break;
                }
            }
            return new Cleanroom(
                tile.xCoord + dxMin + 1,
                tile.yCoord + dyMin + 1,
                tile.zCoord + dzMin + 1,
                tile.xCoord + dxMax - 1,
                tile.yCoord - 1,
                tile.zCoord + dzMax - 1);
        } catch (Exception ex) {
            return null;
        }
    }

    /** The offset of the first ceiling block from the controller that is no filter casing, or 0 past the size limit. */
    private static int ceilingEdge(Object meta, TileEntity tile, int stepX, int stepZ) throws Exception {
        for (int i = 1; i <= MAX_CLEANROOM_HALF_WIDTH; i++)
            if (!isCleanroomBlock(meta, tile, stepX * i, 0, stepZ * i, CEILING_FILTER)) return i * (stepX + stepZ);
        return 0;
    }

    private static boolean isFloor(Object meta, TileEntity tile, int dy, int dxMin, int dxMax, int dzMin, int dzMax)
        throws Exception {
        for (int dx = dxMin; dx <= dxMax; dx++) for (int dz = dzMin; dz <= dzMax; dz++)
            if (!isCleanroomBlock(meta, tile, dx, dy, dz, FLOOR_BLOCKS)) return false;
        return true;
    }

    /**
     * Asks the controller whether the block at the offset is one of the kinds in the mask, as its structure check does.
     */
    private static boolean isCleanroomBlock(Object meta, TileEntity tile, int dx, int dy, int dz, int mask)
        throws Exception {
        Object type = cleanroomBlockType
            .invoke(meta, tile, Integer.valueOf(dx), Integer.valueOf(dy), Integer.valueOf(dz), Integer.valueOf(mask));
        return type instanceof Enum && !"INVALID".equals(((Enum<?>) type).name());
    }

    /** GTNH storage tanks: super and quantum tanks, and GT++ portable tanks. */
    private static final String[] STORAGE_TANKS = { "gregtech.common.tileentities.storage.MTEDigitalTankBase",
        "gtPlusPlus.xmod.gregtech.common.tileentities.storage.MTETieredTank" };

    /**
     * Whether the tile is a GregTech storage tank. Its GUI has one fluid slot that a click with empty containers on the
     * cursor drains into them, as a machine's does.
     */
    public static boolean isStorageTank(TileEntity tile) {
        if (tile == null || !available() || !gregTechTile.isInstance(tile)) return false;
        try {
            Object meta = invoke(tile, "getMetaTileEntity");
            for (Class<?> type = meta == null ? null : meta.getClass(); type != null; type = type.getSuperclass())
                for (String name : STORAGE_TANKS) if (name.equals(type.getName())) return true;
        } catch (Exception ignored) {}
        return false;
    }

    /**
     * A side of the GregTech block without a cover, top first, to right-click for its GUI: a covered side may act on
     * the cover instead. Returns -1 when every side has one.
     */
    public static int uncoveredSide(TileEntity tile) {
        try {
            Method hasCover = tile.getClass()
                .getMethod("hasCoverAtSide", ForgeDirection.class);
            int[] order = { 1, 2, 3, 4, 5, 0 };
            for (int side : order)
                if (!Boolean.TRUE.equals(hasCover.invoke(tile, ForgeDirection.getOrientation(side)))) return side;
            return -1;
        } catch (Exception ex) {
            return 1;
        }
    }

    private static boolean hasCover(TileEntity tile) throws Exception {
        Method hasCover = tile.getClass()
            .getMethod("hasCoverAtSide", ForgeDirection.class);
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS)
            if (Boolean.TRUE.equals(hasCover.invoke(tile, side))) return true;
        return false;
    }

    /** Whether a GregTech block has a cover on any side; unknown counts as covered, so a line is never disturbed. */
    static boolean hasCoverQuietly(TileEntity tile) {
        try {
            return hasCover(tile);
        } catch (Exception ex) {
            return true;
        }
    }

    /**
     * Empties the programmed-circuit slot of the machine GUI that is open, as a shift-right-click on its ghost slot
     * does. A circuit left from someone else's work could otherwise select a different recipe for the same inputs.
     * Returns false when the GUI offers no such slot.
     */
    public static boolean clearCircuit(Container container, int circuitSlot) {
        try {
            List<Object> widgets = syncedWidgets(container);
            Class<?> clickData = Class.forName("com.gtnewhorizons.modularui.api.widget.Widget$ClickData");
            final Object shiftRightClick = clickData
                .getConstructor(int.class, boolean.class, boolean.class, boolean.class)
                .newInstance(Integer.valueOf(1), Boolean.FALSE, Boolean.TRUE, Boolean.FALSE);
            final Method write = clickData.getMethod("writeToPacket", PacketBuffer.class);
            for (Object widget : widgets) {
                Method isPhantom;
                try {
                    isPhantom = widget.getClass()
                        .getMethod("isPhantom");
                } catch (NoSuchMethodException notASlot) {
                    continue;
                }
                if (!Boolean.TRUE.equals(isPhantom.invoke(widget))) continue;
                Object slot = invoke(widget, "getMcSlot");
                if (!(slot instanceof Slot) || ((Slot) slot).getSlotIndex() != circuitSlot) continue;
                widget.getClass()
                    .getMethod("syncToServer", int.class, Consumer.class)
                    .invoke(widget, Integer.valueOf(2), new Consumer<PacketBuffer>() {

                        @Override
                        public void accept(PacketBuffer buffer) {
                            try {
                                write.invoke(shiftRightClick, buffer);
                            } catch (Exception ex) {
                                throw new IllegalStateException(ex);
                            }
                        }
                    });
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    /** The open ModularUI GUI's widgets that sync with the server; empty for any other container. */
    static List<Object> syncedWidgets(Container container) {
        final List<Object> widgets = new ArrayList<Object>();
        try {
            Object context = container.getClass()
                .getMethod("getContext")
                .invoke(container);
            context.getClass()
                .getMethod("forEachWindowBottomToTop", Consumer.class)
                .invoke(context, new Consumer<Object>() {

                    @Override
                    public void accept(Object window) {
                        try {
                            Object synced = window.getClass()
                                .getField("syncedWidgets")
                                .get(window);
                            if (synced instanceof java.util.Map)
                                widgets.addAll(((java.util.Map<?, ?>) synced).values());
                        } catch (Exception ignored) {}
                    }
                });
        } catch (Exception ignored) {}
        return widgets;
    }

    /**
     * A basic machine's input or output tank as its open GUI shows it. The GUI is the only way a player reaches the
     * tanks: a click pours the containers on the cursor in, or fills empty ones.
     */
    public static final class FluidSlot {

        private final Object widget;

        private FluidSlot(Object widget) {
            this.widget = widget;
        }

        /** What the tank holds, as last synced to the open GUI, or null when it is empty. */
        public FluidStack getContent() {
            try {
                Object content = invoke(widget, "getContent");
                return content instanceof FluidStack && ((FluidStack) content).amount > 0 ? (FluidStack) content : null;
            } catch (Exception ex) {
                return null;
            }
        }

        /**
         * Clicks the slot with whatever is on the cursor, as a player would. Button 0 pours or fills the whole held
         * stack, any other button one container; filled containers that do not replace the held stack go into the
         * inventory. The client predicts the result and the server repeats it.
         */
        public boolean click(int button) {
            try {
                widget.getClass()
                    .getMethod("onClick", int.class, boolean.class)
                    .invoke(widget, Integer.valueOf(button), Boolean.FALSE);
                return true;
            } catch (Exception ex) {
                return false;
            }
        }
    }

    /** The input tank's slot in an open basic machine GUI, or null when the machine has none. */
    public static FluidSlot fluidInput(Container container) {
        return fluidSlots(container)[0];
    }

    /** The machine's output tank: a real slot that can only be drained. */
    public static FluidSlot fluidOutput(Container container) {
        return fluidSlots(container)[1];
    }

    /** The one tank a bus or hatch GUI shows, which a click pours into or draws from, or null. */
    public static FluidSlot tank(Container container) {
        FluidSlot[] tanks = fluidSlots(container);
        return tanks[0] != null ? tanks[0] : tanks[1];
    }

    /** The input and output tank slots of the open GUI, either null when it shows none, found in one pass. */
    public static FluidSlot[] fluidSlots(Container container) {
        FluidSlot[] tanks = new FluidSlot[2];
        for (Object widget : syncedWidgets(container)) {
            try {
                if (!"com.gtnewhorizons.modularui.common.widget.FluidSlotWidget".equals(
                    widget.getClass()
                        .getName())
                    || Boolean.TRUE.equals(invoke(widget, "isPhantom"))) continue;
                if (Boolean.TRUE.equals(invoke(widget, "canFillSlot"))) {
                    if (tanks[0] == null) tanks[0] = new FluidSlot(widget);
                } else if (tanks[1] == null && Boolean.TRUE.equals(invoke(widget, "canDrainSlot")))
                    tanks[1] = new FluidSlot(widget);
            } catch (Exception ignored) {}
        }
        return tanks;
    }

    /** True when the machine reports it cannot draw enough power or steam. */
    public static boolean isStuttering(TileEntity tile) {
        Object meta = basicMeta(tile);
        try {
            return meta != null && Boolean.TRUE.equals(field(meta, "mStuttering"));
        } catch (Exception ex) {
            return false;
        }
    }

    /**
     * Sets the machine's programmed circuit with GregTech's own packet, the one its circuit selector sends. Returns
     * false when GregTech is missing or the packet could not be built.
     */
    public static boolean setCircuit(TileEntity tile, int configuration) {
        if (tile == null || !available() || !gregTechTile.isInstance(tile)) return false;
        try {
            ItemStack circuit = (ItemStack) Class.forName("gregtech.api.util.GTUtility")
                .getMethod("getIntegratedCircuit", int.class)
                .invoke(null, Integer.valueOf(configuration));
            Object packet = Class.forName("gregtech.api.net.GTPacketSetConfigurationCircuit")
                .getConstructor(gregTechTile, ItemStack.class)
                .newInstance(tile, circuit);
            Object network = Class.forName("gregtech.api.enums.GTValues")
                .getField("NW")
                .get(null);
            for (Method method : network.getClass()
                .getMethods()) {
                if (method.getName()
                    .equals("sendToServer") && method.getParameterTypes().length == 1) {
                    method.invoke(network, packet);
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    /**
     * The machine inventory index behind a GUI slot, or -1 for a slot that is not the machine's: the player's own
     * slots in a ModularUI window are wrapped item handlers too.
     */
    public static int machineIndex(Slot slot) {
        if (slotItemHandler == null || !slotItemHandler.isInstance(slot)) return -1;
        try {
            Object handler = invoke(slot, "getItemHandler");
            if (handler == null || handler.getClass()
                .getSimpleName()
                .startsWith("Player")) return -1;
            return slot.getSlotIndex();
        } catch (Exception ex) {
            return -1;
        }
    }

    /** True when a GUI slot holds part of the player's own inventory. */
    public static boolean isPlayerSlot(Slot slot, Object playerInventory) {
        if (slot.inventory == playerInventory) return true;
        if (slotItemHandler == null || !slotItemHandler.isInstance(slot)) return false;
        try {
            Object handler = invoke(slot, "getItemHandler");
            return handler != null && handler.getClass()
                .getSimpleName()
                .startsWith("Player");
        } catch (Exception ex) {
            return false;
        }
    }

    private static Object basicMeta(TileEntity tile) {
        if (tile == null || !available() || !gregTechTile.isInstance(tile)) return null;
        try {
            Object meta = invoke(tile, "getMetaTileEntity");
            return basicMachine.isInstance(meta) ? meta : null;
        } catch (Exception ex) {
            return null;
        }
    }

    private static void addMap(List<String> maps, Object map) throws Exception {
        if (map == null) return;
        Object name = map.getClass()
            .getField("unlocalizedName")
            .get(map);
        if (name != null && !maps.contains(String.valueOf(name))) maps.add(String.valueOf(name));
    }

    static Object invoke(Object target, String name) throws Exception {
        Method method = target.getClass()
            .getMethod(name);
        return method.invoke(target);
    }

    static Object field(Object target, String name) throws Exception {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(name);
    }
}
