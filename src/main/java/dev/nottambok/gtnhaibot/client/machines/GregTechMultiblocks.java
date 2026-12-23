package dev.nottambok.gtnhaibot.client.machines;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

import net.minecraft.inventory.Container;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * Reads GregTech multiblock controllers through reflection. Which buses and hatches belong to a controller is known
 * only to the server, so the client runs the controller's own structure check on a scratch copy of it: the same
 * StructureLib definition, the facing the client asks the server for, and the blocks the client has loaded. Formed
 * state and maintenance come from the controller's GUI, which syncs them while it is open.
 */
public final class GregTechMultiblocks {

    /** A bus or hatch of a controller. */
    public static final class Hatch {

        public final int x, y, z;
        /** Item slots of a bus, or millibuckets an input hatch holds. */
        public final int size;

        Hatch(int x, int y, int z, int size) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.size = size;
        }
    }

    /** A multiblock controller found in the world. */
    public static final class Multiblock {

        public final int x, y, z;
        public final String name;
        /** The one recipe map it runs, or null when it switches between several. */
        public final String recipeMap;
        public final List<String> recipeMaps;
        /** The most EU/t its energy hatches let a recipe draw. */
        public final long euPerTick;
        /** Its coil heat in kelvin, or -1 when it has no coils. */
        public final int heat;
        public final List<Hatch> inputBuses, inputHatches, outputBuses, outputHatches;
        /** How many different fluids its output hatches take at once. */
        public final int fluidOutputs;
        public final boolean active;
        /** Why the bot must leave it alone, worded to follow its name, or null when it may use it. */
        public final String problem;
        /** What its structure check found wrong; kept between checks, unlike its running and switched-on state. */
        private final String structureProblem;
        private final boolean working;

        Multiblock(TileEntity tile, String name, List<String> recipeMaps, long euPerTick, int heat,
            List<Hatch> inputBuses, List<Hatch> inputHatches, List<Hatch> outputBuses, List<Hatch> outputHatches,
            int fluidOutputs, boolean active, boolean working, String structureProblem) {
            this(
                tile.xCoord,
                tile.yCoord,
                tile.zCoord,
                name,
                recipeMaps,
                euPerTick,
                heat,
                inputBuses,
                inputHatches,
                outputBuses,
                outputHatches,
                fluidOutputs,
                active,
                working,
                structureProblem);
        }

        private Multiblock(int x, int y, int z, String name, List<String> recipeMaps, long euPerTick, int heat,
            List<Hatch> inputBuses, List<Hatch> inputHatches, List<Hatch> outputBuses, List<Hatch> outputHatches,
            int fluidOutputs, boolean active, boolean working, String structureProblem) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.name = name;
            this.recipeMaps = recipeMaps;
            this.recipeMap = recipeMaps.size() == 1 ? recipeMaps.get(0) : null;
            this.euPerTick = euPerTick;
            this.heat = heat;
            this.inputBuses = inputBuses;
            this.inputHatches = inputHatches;
            this.outputBuses = outputBuses;
            this.outputHatches = outputHatches;
            this.fluidOutputs = fluidOutputs;
            this.active = active;
            this.structureProblem = structureProblem;
            this.working = working;
            this.problem = structureProblem != null ? structureProblem : working ? null : "is switched off";
        }

        /** Item slots of its largest input bus, 0 without one. */
        public int inputSlots() {
            int slots = 0;
            for (Hatch bus : inputBuses) slots = Math.max(slots, bus.size);
            return slots;
        }
    }

    private static final String IMPLEMENTATIONS = "gregtech.api.metatileentity.implementations.";
    /**
     * The only buses and hatches the bot loads and empties: GregTech's plain ones. ME, stocking and crafting-buffer
     * variants belong to an AE2 network, and others keep their contents in ways the bot does not read.
     */
    private static final String INPUT_BUS = IMPLEMENTATIONS + "MTEHatchInputBus";
    private static final String INPUT_HATCH = IMPLEMENTATIONS + "MTEHatchInput";
    private static final String OUTPUT_BUS = IMPLEMENTATIONS + "MTEHatchOutputBus";
    private static final String OUTPUT_HATCH = IMPLEMENTATIONS + "MTEHatchOutput";
    /** The maintenance problems a controller tracks, by its field, and the tool that fixes each. */
    private static final String[][] MAINTENANCE = { { "mWrench", "wrench" }, { "mScrewdriver", "screwdriver" },
        { "mSoftMallet", "soft mallet" }, { "mHardHammer", "hammer" }, { "mSolderingTool", "soldering iron" },
        { "mCrowbar", "crowbar" } };

    private static Class<?> gregTechTile;
    private static Class<?> multiBlockBase;
    private static boolean loaded;

    private GregTechMultiblocks() {}

    private static synchronized boolean available() {
        if (!loaded) {
            loaded = true;
            try {
                gregTechTile = Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity");
                multiBlockBase = Class.forName(IMPLEMENTATIONS + "MTEMultiBlockBase");
            } catch (Exception ex) {
                gregTechTile = null;
            }
        }
        return gregTechTile != null;
    }

    /** The controller's own metatileentity on the client, or null when the tile is not a multiblock controller. */
    private static Object controller(TileEntity tile) {
        if (tile == null || !available() || !gregTechTile.isInstance(tile)) return null;
        try {
            Object meta = invoke(tile, "getMetaTileEntity");
            return multiBlockBase.isInstance(meta) ? meta : null;
        } catch (Exception ex) {
            return null;
        }
    }

    public static boolean isController(TileEntity tile) {
        return controller(tile) != null;
    }

    /** The multiblock whose controller the tile is, or null when it is not a multiblock controller. */
    public static Multiblock read(TileEntity tile) {
        Object meta = controller(tile);
        if (meta == null) return null;
        List<String> maps = new ArrayList<String>();
        String name = "multiblock";
        boolean active = false;
        boolean working = true;
        try {
            Object available = invoke(meta, "getAvailableRecipeMaps");
            if (available instanceof Collection) for (Object map : (Collection<?>) available) addMap(maps, map);
            if (maps.isEmpty()) addMap(maps, invoke(meta, "getRecipeMap"));
            Object localName = invoke(meta, "getLocalName");
            if (localName != null) name = String.valueOf(localName);
            active = Boolean.TRUE.equals(invoke(tile, "isActive"));
            working = !Boolean.FALSE.equals(invoke(tile, "isAllowedToWork"));
        } catch (Exception ignored) {}
        if (maps.isEmpty()) return null;
        maps = Collections.unmodifiableList(maps);
        List<Hatch> none = Collections.emptyList();
        Object structure;
        try {
            structure = checkStructure(tile, meta);
        } catch (Throwable ex) {
            // Some controllers' checks touch server-only state; the bot cannot tell what belongs to them.
            return new Multiblock(
                tile,
                name,
                maps,
                0L,
                -1,
                none,
                none,
                none,
                none,
                0,
                active,
                working,
                "has a structure the bot cannot check");
        }
        if (structure == null) return new Multiblock(
            tile,
            name,
            maps,
            0L,
            -1,
            none,
            none,
            none,
            none,
            0,
            active,
            working,
            "is not formed");
        List<String> problems = new ArrayList<String>();
        if (maps.size() > 1) problems.add("switches between several recipe maps");
        if (GregTechMachines.hasCoverQuietly(tile)) problems.add("has covers, so it belongs to an automated line");
        try {
            if (!list(structure, "mDualInputHatches").isEmpty() || !list(structure, "mSmartInputHatches").isEmpty())
                problems.add("uses ME or crafting input hatches, so it belongs to an automated line");
            List<Hatch> inputBuses = hatches(structure, "mInputBusses", INPUT_BUS, problems);
            List<Hatch> inputHatches = hatches(structure, "mInputHatches", INPUT_HATCH, problems);
            List<Hatch> outputBuses = hatches(structure, "mOutputBusses", OUTPUT_BUS, problems);
            List<Hatch> outputHatches = hatches(structure, "mOutputHatches", OUTPUT_HATCH, problems);
            int fluidOutputs = outputHatches.size();
            List<?> layers = optionalList(structure, "mOutputHatchesByLayer");
            if (layers != null) {
                // A distillation tower puts its n-th fluid in the n-th layer's hatches.
                fluidOutputs = 0;
                for (Object layer : layers) {
                    List<Hatch> layerHatches = new ArrayList<Hatch>();
                    for (Object hatch : (Collection<?>) layer) addHatch(layerHatches, hatch, OUTPUT_HATCH, problems);
                    if (layerHatches.isEmpty()) break;
                    fluidOutputs++;
                    for (Hatch hatch : layerHatches) if (!contains(outputHatches, hatch)) outputHatches.add(hatch);
                }
            }
            for (Object muffler : list(structure, "mMufflerHatches")) {
                TileEntity at = baseTile(muffler);
                Object front = invoke(at, "getFrontFacing");
                if (front instanceof ForgeDirection && !Boolean.TRUE.equals(
                    at.getClass()
                        .getMethod("getAirAtSide", ForgeDirection.class)
                        .invoke(at, front)))
                    problems.add("has a blocked muffler hatch at " + at.xCoord + "," + at.yCoord + "," + at.zCoord);
            }
            long voltage = ((Number) invoke(structure, "getAverageInputVoltage")).longValue();
            // As MTEMultiBlockBase.setProcessingLogicPower: one plain energy hatch gives a recipe one amp.
            List<?> exotic = optionalList(structure, "mExoticEnergyHatches");
            long amperes = list(structure, "mEnergyHatches").size() == 1 && (exotic == null || exotic.isEmpty()) ? 1L
                : ((Number) invoke(structure, "getMaxInputAmps")).longValue();
            Object heat = optionalField(structure, "mHeatingCapacity");
            return new Multiblock(
                tile,
                name,
                maps,
                voltage * Math.max(1L, amperes),
                heat instanceof Number ? ((Number) heat).intValue() : -1,
                Collections.unmodifiableList(inputBuses),
                Collections.unmodifiableList(inputHatches),
                Collections.unmodifiableList(outputBuses),
                Collections.unmodifiableList(outputHatches),
                fluidOutputs,
                active,
                working,
                problems.isEmpty() ? null : problems.get(0));
        } catch (Exception ex) {
            return new Multiblock(
                tile,
                name,
                maps,
                0L,
                -1,
                none,
                none,
                none,
                none,
                0,
                active,
                working,
                "has a structure the bot cannot check");
        }
    }

    /**
     * The known multiblock with whether it runs and is switched on read again from its tile; the structure check is
     * too costly to repeat every scan, but the bot itself switches controllers off for a while.
     */
    public static Multiblock refresh(Multiblock known, TileEntity tile) {
        boolean active = known.active;
        boolean working = known.working;
        try {
            active = Boolean.TRUE.equals(invoke(tile, "isActive"));
            working = !Boolean.FALSE.equals(invoke(tile, "isAllowedToWork"));
        } catch (Exception ignored) {}
        return new Multiblock(
            known.x,
            known.y,
            known.z,
            known.name,
            known.recipeMaps,
            known.euPerTick,
            known.heat,
            known.inputBuses,
            known.inputHatches,
            known.outputBuses,
            known.outputHatches,
            known.fluidOutputs,
            active,
            working,
            known.structureProblem);
    }

    /**
     * Runs the controller's structure check on a fresh copy, so the real client controller keeps its state, and
     * returns the copy with its hatch lists filled, or null when the structure is not formed. The copy shares the
     * controller's tile only through its own field: attaching it properly would replace the real controller.
     */
    private static Object checkStructure(TileEntity tile, Object meta) throws Exception {
        Object copy = meta.getClass()
            .getMethod("newMetaEntity", gregTechTile)
            .invoke(meta, tile);
        if (copy == null || copy.getClass() != meta.getClass()) throw new IllegalStateException("no copy");
        setField(copy, "mBaseMetaTileEntity", tile);
        // The server sends the controller's rotation and flip to the client controller, not to a copy.
        Object facing = optionalField(meta, "mExtendedFacing");
        if (facing != null) setField(copy, "mExtendedFacing", facing);
        ItemStack[] inventory = (ItemStack[]) field(meta, "mInventory");
        try {
            Object formed = copy.getClass()
                .getMethod("checkMachine", gregTechTile, ItemStack.class)
                .invoke(copy, tile, inventory.length > 1 ? inventory[1] : null);
            return Boolean.TRUE.equals(formed) ? copy : null;
        } finally {
            forgetCopy(copy);
        }
    }

    /**
     * A maintenance drone downlink in the structure registers the controller that checks it, so the copy is taken out
     * again: every check would otherwise leave one behind in the client's downlink.
     */
    private static void forgetCopy(Object copy) {
        try {
            for (Object hatch : list(copy, "mMaintenanceHatches")) {
                Object machines = optionalField(hatch, "machines");
                if (!(machines instanceof Collection)) continue;
                ((Collection<?>) machines).remove(copy);
                Object connections = optionalField(hatch, "connections");
                List<Object> removed = new ArrayList<Object>();
                if (connections instanceof Collection)
                    for (Iterator<?> it = ((Collection<?>) connections).iterator(); it.hasNext();) {
                        Object connection = it.next();
                        if (!refersTo(connection, copy)) continue;
                        removed.add(connection);
                        it.remove();
                    }
                Object center = optionalField(hatch, "center");
                Object centerConnections = center == null || removed.isEmpty() ? null
                    : invoke(center, "getConnectionList");
                if (centerConnections instanceof Collection) ((Collection<?>) centerConnections).removeAll(removed);
            }
        } catch (Exception ignored) {}
    }

    /** Whether one of the object's own fields holds the target. */
    private static boolean refersTo(Object holder, Object target) throws IllegalAccessException {
        for (Class<?> type = holder.getClass(); type != null; type = type.getSuperclass())
            for (Field field : type.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                if (field.get(holder) == target) return true;
            }
        return false;
    }

    private static List<Hatch> hatches(Object structure, String listName, String className, List<String> problems)
        throws Exception {
        List<Hatch> found = new ArrayList<Hatch>();
        for (Object hatch : list(structure, listName)) addHatch(found, hatch, className, problems);
        return found;
    }

    private static void addHatch(List<Hatch> found, Object hatch, String className, List<String> problems)
        throws Exception {
        TileEntity at = baseTile(hatch);
        if (at == null) return;
        if (!className.equals(
            hatch.getClass()
                .getName()))
            problems.add(
                "uses a " + hatch.getClass()
                    .getSimpleName() + " the bot cannot load, such as an ME hatch");
        if (GregTechMachines.hasCoverQuietly(at))
            problems.add("has covers on its buses or hatches, so it belongs to an automated line");
        int size = 0;
        if (INPUT_BUS.equals(className)) size = ((Number) invoke(hatch, "getCircuitSlot")).intValue();
        else if (INPUT_HATCH.equals(className)) size = ((Number) invoke(hatch, "getCapacity")).intValue();
        found.add(new Hatch(at.xCoord, at.yCoord, at.zCoord, size));
    }

    private static boolean contains(List<Hatch> hatches, Hatch hatch) {
        for (Hatch known : hatches) if (known.x == hatch.x && known.y == hatch.y && known.z == hatch.z) return true;
        return false;
    }

    /**
     * Why the controller whose GUI is open cannot run anything, as its GUI shows: not formed, or needing maintenance.
     * Null when it is fine or when the tile is not a controller.
     */
    public static String guiProblem(TileEntity tile) {
        Object meta = controller(tile);
        if (meta == null) return null;
        try {
            if (!Boolean.TRUE.equals(field(meta, "mMachine"))) return "is not formed";
            StringBuilder tools = new StringBuilder();
            for (String[] problem : MAINTENANCE)
                if (Boolean.FALSE.equals(field(meta, problem[0]))) tools.append(tools.length() == 0 ? "" : ", ")
                    .append(problem[1]);
            return tools.length() == 0 ? null : "needs maintenance (" + tools + ")";
        } catch (Exception ex) {
            return null;
        }
    }

    /**
     * The kind of the controller's last recipe search result, as its open GUI shows it, such as no_recipe or
     * insufficient_power, or null.
     */
    public static String recipeResultId(TileEntity tile) {
        Object meta = controller(tile);
        try {
            Object result = meta == null ? null : field(meta, "checkRecipeResult");
            Object id = result == null ? null : invoke(result, "getID");
            return id == null ? null : String.valueOf(id);
        } catch (Exception ex) {
            return null;
        }
    }

    /** What the controller said of its last recipe search, as its open GUI shows it, or null. */
    public static String recipeResult(TileEntity tile) {
        Object meta = controller(tile);
        try {
            Object result = meta == null ? null : field(meta, "checkRecipeResult");
            Object text = result == null ? null : invoke(result, "getDisplayString");
            return text == null ? null
                : EnumChatFormatting.getTextWithoutFormattingCodes(String.valueOf(text))
                    .trim();
        } catch (Exception ex) {
            return null;
        }
    }

    /** Whether the machine is switched on, as the server last told the client. */
    public static boolean isAllowedToWork(TileEntity tile) {
        try {
            return tile != null && !Boolean.FALSE.equals(invoke(tile, "isAllowedToWork"));
        } catch (Exception ex) {
            return false;
        }
    }

    /**
     * Clicks the power button of the controller GUI that is open, which switches the controller on or off as a
     * player's click does. Returns false when the GUI shows no such button.
     */
    public static boolean clickPowerSwitch(Container container, TileEntity tile) {
        Object meta = controller(tile);
        if (meta == null) return false;
        try {
            Object position = invoke(meta, "getPowerSwitchButtonPos");
            for (Object widget : GregTechMachines.syncedWidgets(container)) {
                if (!"com.gtnewhorizons.modularui.common.widget.ButtonWidget".equals(
                    widget.getClass()
                        .getName())
                    || !samePosition(invoke(widget, "getPos"), position)) continue;
                widget.getClass()
                    .getMethod("onClick", int.class, boolean.class)
                    .invoke(widget, Integer.valueOf(0), Boolean.FALSE);
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static boolean samePosition(Object a, Object b) throws Exception {
        return a != null && b != null
            && a.getClass()
                .getField("x")
                .getInt(a)
                == b.getClass()
                    .getField("x")
                    .getInt(b)
            && a.getClass()
                .getField("y")
                .getInt(a)
                == b.getClass()
                    .getField("y")
                    .getInt(b);
    }

    /**
     * Whether an output hatch's mode and lock let it take the fluid, as its open GUI synced them: a hatch locked to
     * another fluid or set to hold only steam or items never does.
     */
    public static boolean outputHatchTakes(TileEntity tile, String fluid) {
        try {
            Object meta = invoke(tile, "getMetaTileEntity");
            if (!Boolean.TRUE.equals(invoke(meta, "outputsLiquids"))) return false;
            if (!Boolean.TRUE.equals(invoke(meta, "isFluidLocked"))) return true;
            Object locked = invoke(meta, "getLockedFluidName");
            return locked == null || fluid.equals(locked);
        } catch (Exception ex) {
            return false;
        }
    }

    /** The machine inventory index of a bus's programmed-circuit slot; its item slots come before it. */
    public static int circuitSlot(TileEntity bus) {
        try {
            return ((Number) invoke(invoke(bus, "getMetaTileEntity"), "getCircuitSlot")).intValue();
        } catch (Exception ex) {
            return -1;
        }
    }

    /** The programmed circuit of the input bus whose GUI is open, as the GUI synced it, or null. */
    public static ItemStack busCircuit(TileEntity bus) {
        try {
            Object meta = invoke(bus, "getMetaTileEntity");
            int slot = ((Number) invoke(meta, "getCircuitSlot")).intValue();
            ItemStack[] inventory = (ItemStack[]) field(meta, "mInventory");
            return slot >= 0 && slot < inventory.length ? inventory[slot] : null;
        } catch (Exception ex) {
            return null;
        }
    }

    private static TileEntity baseTile(Object metaTileEntity) throws Exception {
        Object base = invoke(metaTileEntity, "getBaseMetaTileEntity");
        return base instanceof TileEntity ? (TileEntity) base : null;
    }

    private static List<?> list(Object target, String name) throws Exception {
        Object value = field(target, name);
        return value instanceof List ? (List<?>) value : Collections.emptyList();
    }

    private static List<?> optionalList(Object target, String name) {
        Object value = optionalField(target, name);
        return value instanceof List ? (List<?>) value : null;
    }

    private static void addMap(List<String> maps, Object map) throws Exception {
        if (map == null) return;
        Object name = map.getClass()
            .getField("unlocalizedName")
            .get(map);
        if (name != null && !maps.contains(String.valueOf(name))) maps.add(String.valueOf(name));
    }

    private static Object invoke(Object target, String name) throws Exception {
        Method method = target.getClass()
            .getMethod(name);
        return method.invoke(target);
    }

    private static Object optionalField(Object target, String name) {
        try {
            return field(target, name);
        } catch (Exception ex) {
            return null;
        }
    }

    private static Object field(Object target, String name) throws Exception {
        return declaredField(target, name).get(target);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        declaredField(target, name).set(target, value);
    }

    private static Field declaredField(Object target, String name) throws NoSuchFieldException {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(name);
    }
}
