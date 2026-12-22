package dev.nottambok.gtnhaibot.client.line;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import dev.nottambok.gtnhaibot.client.crafting.StackKey;

/**
 * Every GregTech processing machine the loaded pack registers, read through reflection from GT's own registry,
 * {@code GregTechAPI.METATILEENTITIES}: the prototype metatileentity of each machine id. One kind per machine and
 * recipe map it runs, so a multiblock with several modes appears once per mode.
 * <p>
 * Electric single blocks are the {@code MTEBasicMachine}s; multiblocks the {@code MTEMultiBlockBase} controllers. Left
 * out: steam machines (lines are electric), generators (whose maps hold fuels), and everything that runs no recipe map,
 * such as hatches, buses, pipes, cables, tanks, pumps and miners.
 */
public final class MachineCatalog {

    private static final String IMPLEMENTATIONS = "gregtech.api.metatileentity.implementations.";
    /** Recipe map backends of generator fuels, whose maps list what a generator burns, not what a machine makes. */
    private static final String[] FUEL_BACKENDS = { "gregtech.api.recipe.maps.FuelBackend",
        "gregtech.api.recipe.maps.LargeBoilerFuelBackend" };
    /** GT++ steam multiblocks, which run electric machines' recipe maps on steam. */
    private static final String STEAM_MULTIBLOCK = "gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.MTESteamMultiBase";

    private static List<MachineKind> cached;

    private MachineCatalog() {}

    /** Every machine kind, read once GregTech has loaded; empty until it can be read. */
    public static synchronized List<MachineKind> all() {
        if (cached != null) return cached;
        List<MachineKind> kinds = read();
        // An empty read is not kept: GregTech may not have registered its machines yet.
        if (!kinds.isEmpty()) cached = Collections.unmodifiableList(kinds);
        return kinds.isEmpty() ? Collections.<MachineKind>emptyList() : cached;
    }

    private static List<MachineKind> read() {
        Object[] registry;
        long[] voltages;
        Class<?> basicMachine, multiblock;
        List<Class<?>> fuelBackends = new ArrayList<Class<?>>();
        Class<?> steamMultiblock = null;
        try {
            registry = (Object[]) Class.forName("gregtech.api.GregTechAPI")
                .getField("METATILEENTITIES")
                .get(null);
            voltages = (long[]) Class.forName("gregtech.api.enums.GTValues")
                .getField("V")
                .get(null);
            basicMachine = Class.forName(IMPLEMENTATIONS + "MTEBasicMachine");
            multiblock = Class.forName(IMPLEMENTATIONS + "MTEMultiBlockBase");
        } catch (Exception | LinkageError notGregTech) {
            return Collections.emptyList();
        }
        for (String name : FUEL_BACKENDS) {
            try {
                fuelBackends.add(Class.forName(name));
            } catch (Exception | LinkageError ignored) {}
        }
        try {
            steamMultiblock = Class.forName(STEAM_MULTIBLOCK);
        } catch (Exception | LinkageError ignored) {}
        List<MachineKind> kinds = new ArrayList<MachineKind>();
        for (Object meta : registry) {
            if (meta == null) continue;
            List<MachineKind> machine = new ArrayList<MachineKind>();
            try {
                if (basicMachine.isInstance(meta)) addBasicMachine(machine, meta, voltages, fuelBackends);
                else if (multiblock.isInstance(meta) && (steamMultiblock == null || !steamMultiblock.isInstance(meta)))
                    addMultiblock(machine, meta, voltages, fuelBackends);
                kinds.addAll(machine);
            } catch (Exception | LinkageError ex) {
                // A prototype whose maps, name or item cannot be read without a world (some read their tile entity),
                // or that needs a class an absent mod provides, is left out rather than guessed at.
            }
        }
        return kinds;
    }

    /**
     * A single block: its tier is MTETieredMachineBlock.mTier, its voltage GTValues.V of that tier (what its recipe
     * lookup and overclocks use, whatever maxEUInput a subclass reports), its slots mInputSlotCount and mOutputItems,
     * and its tanks one each when it has a tank (getCapacity) and the map's GUI shows fluids, as
     * MTEBasicMachine.getUIProperties caps them at one.
     */
    private static void addBasicMachine(List<MachineKind> kinds, Object meta, long[] voltages,
        List<Class<?>> fuelBackends) throws Exception {
        // Steam machines report themselves so, and take no EU.
        if (Boolean.TRUE.equals(invoke(meta, "isSteampowered"))) return;
        Object maxInput = invoke(meta, "maxEUInput");
        if (!(maxInput instanceof Number) || ((Number) maxInput).longValue() <= 0L) return;
        int tier = ((Number) field(meta, "mTier")).intValue();
        // A tier outside GT's voltage table has no voltage to plan with; none is known, but it is not guessed at.
        if (tier < 0 || tier >= voltages.length) return;
        int inputs = ((Number) field(meta, "mInputSlotCount")).intValue();
        Object outputItems = field(meta, "mOutputItems");
        int outputs = outputItems instanceof Object[] ? ((Object[]) outputItems).length : 0;
        Object capacity = invoke(meta, "getCapacity");
        boolean tank = capacity instanceof Number && ((Number) capacity).intValue() > 0;
        String name = displayName(meta);
        StackKey item = item(meta);
        for (Object map : recipeMaps(meta, fuelBackends)) {
            Object ui = invoke(invoke(map, "getFrontend"), "getUIProperties");
            int fluidInputs = tank ? Math.min(1, intField(ui, "maxFluidInputs")) : 0;
            int fluidOutputs = tank ? Math.min(1, intField(ui, "maxFluidOutputs")) : 0;
            kinds.add(
                new MachineKind(
                    name,
                    item,
                    mapName(map),
                    tier,
                    voltages[tier],
                    Math.max(1, ((Number) invoke(map, "getAmperage")).intValue()),
                    false,
                    inputs,
                    outputs,
                    fluidInputs,
                    fluidOutputs,
                    Overclock.Rules.STANDARD));
        }
    }

    /**
     * A multiblock controller. Few have a tier of their own: the fusion computers' tier() is the one used; any other
     * runs at whatever its energy hatches bring, so it is listed at LV, GTValues.V[1], with one amp, the least a hatch
     * gives, and the planner chooses the hatches.
     */
    private static void addMultiblock(List<MachineKind> kinds, Object meta, long[] voltages,
        List<Class<?>> fuelBackends) throws Exception {
        List<Object> maps = recipeMaps(meta, fuelBackends);
        if (maps.isEmpty()) return;
        int tier = 1;
        try {
            Object own = meta.getClass()
                .getMethod("tier")
                .invoke(meta);
            if (own instanceof Integer && ((Integer) own).intValue() >= 0
                && ((Integer) own).intValue() < voltages.length) tier = ((Integer) own).intValue();
        } catch (Exception noTier) {
            // No tier() of its own: listed at LV.
        }
        String name = displayName(meta);
        StackKey item = item(meta);
        Object logic = processingLogic(meta);
        for (Object map : maps) kinds.add(
            new MachineKind(name, item, mapName(map), tier, voltages[tier], 1, true, 0, 0, 0, 0, rules(logic, map)));
    }

    /**
     * The overclock rules the controller's ProcessingLogic sets: perfect overclocks, speed bonus and EU discount are
     * fields of the logic its createProcessingLogic builds, and the heat bonus is set on the OverclockCalculator its
     * createOverclockCalculator makes, so that is asked for one recipe of the map. Rules a controller changes only once
     * formed, in setProcessingLogicPower or with its tier or coils, are not seen. A controller without a
     * ProcessingLogic runs its own checkProcessing, which the standard rules approximate.
     */
    private static Overclock.Rules rules(Object logic, Object map) {
        if (logic == null) return Overclock.Rules.STANDARD;
        double divisor = doubleField(logic, "overClockTimeReduction", 2d);
        double euMultiplier = doubleField(logic, "overClockPowerIncrease", 4d);
        double speed = doubleField(logic, "speedBoost", 1d);
        double euModifier = doubleField(logic, "euModifier", 1d);
        boolean heatOverclock = false;
        boolean heatDiscount = false;
        Object recipe = firstRecipe(map);
        Method create = recipe == null ? null : method(logic.getClass(), "createOverclockCalculator", 1);
        if (create != null) {
            try {
                Object calculator = create.invoke(logic, recipe);
                divisor = doubleField(calculator, "durationDecreasePerOC", divisor);
                euMultiplier = doubleField(calculator, "eutIncreasePerOC", euMultiplier);
                speed = doubleField(calculator, "durationModifier", speed);
                euModifier = doubleField(calculator, "eutModifier", euModifier);
                heatOverclock = Boolean.TRUE.equals(field(calculator, "heatOC"));
                heatDiscount = Boolean.TRUE.equals(field(calculator, "heatDiscount"));
            } catch (Exception | LinkageError ex) {
                // An override that needs the formed machine keeps the logic's own values.
            }
        }
        return new Overclock.Rules(divisor, euMultiplier, heatOverclock, heatDiscount, speed, euModifier).canonical();
    }

    /** A new ProcessingLogic from the controller, or null when it has none or needs a world to build one. */
    private static Object processingLogic(Object meta) {
        Method create = method(meta.getClass(), "createProcessingLogic", 0);
        if (create == null) return null;
        try {
            return create.invoke(meta);
        } catch (Exception | LinkageError ex) {
            return null;
        }
    }

    private static Object firstRecipe(Object map) {
        try {
            Object recipes = invoke(map, "getAllRecipes");
            if (recipes instanceof Collection) {
                Iterator<?> it = ((Collection<?>) recipes).iterator();
                if (it.hasNext()) return it.next();
            }
        } catch (Exception ignored) {}
        return null;
    }

    /**
     * The recipe maps it can run: getAvailableRecipeMaps, which a machine with modes lists in full and which otherwise
     * holds getRecipeMap. Fuel maps are left out. A machine without one (getRecipeMap null on its prototype, as for a
     * pump, a miner, or a controller that picks its map once formed) gives none and is not listed.
     */
    private static List<Object> recipeMaps(Object meta, List<Class<?>> fuelBackends) throws Exception {
        List<Object> maps = new ArrayList<Object>();
        List<String> names = new ArrayList<String>();
        Object available = invoke(meta, "getAvailableRecipeMaps");
        if (available instanceof Collection) for (Object map : (Collection<?>) available) {
            if (map == null || isFuelMap(map, fuelBackends)) continue;
            String name = mapName(map);
            if (name == null || names.contains(name)) continue;
            names.add(name);
            maps.add(map);
        }
        return maps;
    }

    private static boolean isFuelMap(Object map, List<Class<?>> fuelBackends) throws Exception {
        Object backend = invoke(map, "getBackend");
        for (Class<?> fuel : fuelBackends) if (fuel.isInstance(backend)) return true;
        return false;
    }

    /** RecipeMap.unlocalizedName, the key of RecipeMap.ALL_RECIPE_MAPS that LiveRecipeIndex names its maps by. */
    private static String mapName(Object map) throws Exception {
        Object name = map.getClass()
            .getField("unlocalizedName")
            .get(map);
        return name == null ? null : String.valueOf(name);
    }

    /** MetaTileEntity.getLocalName: the translated gt.blockmachines.(mName).name, or mName untranslated. */
    private static String displayName(Object meta) throws Exception {
        Object local = invoke(meta, "getLocalName");
        if (local != null && String.valueOf(local)
            .trim()
            .length() > 0) return String.valueOf(local);
        Object name = field(meta, "mName");
        return name == null ? "machine" : String.valueOf(name);
    }

    /**
     * getStackForm(1): the gt.blockmachines block item with the machine id as its damage. The prototype has a base tile
     * entity that holds its id from registration, so this needs no world.
     */
    private static StackKey item(Object meta) throws Exception {
        ItemStack stack = (ItemStack) meta.getClass()
            .getMethod("getStackForm", long.class)
            .invoke(meta, Long.valueOf(1L));
        Object id = Item.itemRegistry.getNameForObject(stack.getItem());
        return new StackKey(id == null ? "gregtech:gt.blockmachines" : String.valueOf(id), stack.getItemDamage(), "");
    }

    /** A public method, made callable even when the class that declares the override is not public. */
    private static Object invoke(Object target, String name) throws Exception {
        Method method = target.getClass()
            .getMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }

    /** A method of the class or a superclass, protected ones included, made callable; null when there is none. */
    private static Method method(Class<?> type, String name, int parameters) {
        for (Class<?> at = type; at != null; at = at.getSuperclass()) {
            for (Method method : at.getDeclaredMethods()) {
                if (!method.getName()
                    .equals(name) || method.getParameterTypes().length != parameters) continue;
                try {
                    method.setAccessible(true);
                    return method;
                } catch (RuntimeException ex) {
                    return null;
                }
            }
        }
        return null;
    }

    private static Object field(Object target, String name) throws Exception {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException(name);
    }

    private static double doubleField(Object target, String name, double fallback) {
        try {
            Object value = field(target, name);
            return value instanceof Number ? ((Number) value).doubleValue() : fallback;
        } catch (Exception ex) {
            return fallback;
        }
    }

    private static int intField(Object target, String name) throws Exception {
        return ((Number) target.getClass()
            .getField(name)
            .get(target)).intValue();
    }
}
