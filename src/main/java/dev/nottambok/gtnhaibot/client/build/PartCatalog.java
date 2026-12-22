package dev.nottambok.gtnhaibot.client.build;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;

import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.line.MachineCatalog;
import dev.nottambok.gtnhaibot.client.power.GeneratorType;

/**
 * Reads the {@link Parts} the loaded pack offers from GregTech's own registry,
 * {@code GregTechAPI.METATILEENTITIES}, through reflection as {@link MachineCatalog} does.
 */
public final class PartCatalog {

    private static final String IMPLEMENTATIONS = "gregtech.api.metatileentity.implementations.";
    private static final String GENERATORS = "gregtech.common.tileentities.generators.";
    /** Most amps a cable is considered for; a plan has far fewer generators. */
    private static final long MAX_AMPS = 64L;

    private static final Parts.FluidTraits FLUIDS = new Parts.FluidTraits() {

        @Override
        public int kelvin(String fluid) {
            Fluid known = FluidRegistry.getFluid(fluid);
            return known == null ? Integer.MAX_VALUE : known.getTemperature();
        }

        @Override
        public boolean gas(String fluid) {
            Fluid known = FluidRegistry.getFluid(fluid);
            return known == null || known.isGaseous();
        }
    };

    private static Parts cached;

    private PartCatalog() {}

    /** The pack's parts, chosen from by what the base has; null when GregTech cannot be read. */
    public static synchronized Parts parts(Parts.Stock stock) {
        if (cached == null) cached = read();
        return cached == null ? null : cached.with(stock, FLUIDS);
    }

    private static final class Pipe {

        final StackKey item;
        final int capacity;

        Pipe(StackKey item, int capacity) {
            this.item = item;
            this.capacity = capacity;
        }
    }

    private static Parts read() {
        StackKey tank = null, pump;
        Map<Integer, StackKey> buffers = new HashMap<Integer, StackKey>();
        int tankTier = Integer.MAX_VALUE;
        List<Pipe> itemPipes = new ArrayList<Pipe>();
        List<Parts.Cable> cables = new ArrayList<Parts.Cable>();
        List<Parts.FluidPipe> fluidPipes = new ArrayList<Parts.FluidPipe>();
        List<Parts.Generator> generators = new ArrayList<Parts.Generator>();
        try {
            Object[] registry = (Object[]) Class.forName("gregtech.api.GregTechAPI")
                .getField("METATILEENTITIES")
                .get(null);
            Class<?> cable = Class.forName(IMPLEMENTATIONS + "MTECable");
            Class<?> itemPipe = Class.forName(IMPLEMENTATIONS + "MTEItemPipe");
            Class<?> fluidPipe = Class.forName(IMPLEMENTATIONS + "MTEFluidPipe");
            Object pumps = Class.forName("gregtech.api.enums.ItemList")
                .getField("Electric_Pump_LV")
                .get(null);
            ItemStack stack = (ItemStack) pumps.getClass()
                .getMethod("get", long.class, Object[].class)
                .invoke(pumps, Long.valueOf(1L), new Object[0]);
            pump = new StackKey(
                String.valueOf(Item.itemRegistry.getNameForObject(stack.getItem())),
                stack.getItemDamage(),
                "");
            for (Object meta : registry) {
                if (meta == null) continue;
                String type = meta.getClass()
                    .getName();
                if (cable.isInstance(meta)) {
                    // A bare wire shocks whoever touches it, and loses more.
                    if (flag(meta, "mInsulated") && number(meta, "mAmperage") <= MAX_AMPS) cables.add(
                        new Parts.Cable(
                            MachineCatalog.item(meta),
                            number(meta, "mVoltage"),
                            number(meta, "mAmperage"),
                            number(meta, "mCableLossPerMeter")));
                } else if (itemPipe.isInstance(meta)) {
                    // Restrictive pipes and those slower than a stack a second are for steering items, not a line.
                    if (!flag(meta, "mIsRestrictive") && number(meta, "mTickTime") <= 20L) itemPipes.add(
                        new Pipe(
                            MachineCatalog.item(meta),
                            ((Number) meta.getClass()
                                .getMethod("getPipeCapacity")
                                .invoke(meta)).intValue()));
                } else if (fluidPipe.isInstance(meta)) {
                    if (number(meta, "mPipeAmount") == 1L) fluidPipes.add(
                        new Parts.FluidPipe(
                            MachineCatalog.item(meta),
                            (int) number(meta, "mCapacity"),
                            (int) number(meta, "mHeatResistance"),
                            flag(meta, "mGasProof")));
                } else if ("gregtech.common.tileentities.automation.MTEChestBuffer".equals(type)) {
                    buffers.put((int) number(meta, "mTier"), MachineCatalog.item(meta));
                } else if ("gregtech.common.tileentities.storage.MTESuperTank".equals(type)) {
                    int tier = (int) number(meta, "mTier");
                    if (tier < tankTier) {
                        tankTier = tier;
                        tank = MachineCatalog.item(meta);
                    }
                } else {
                    GeneratorType generator = generator(type);
                    if (generator != null) generators
                        .add(new Parts.Generator(generator, (int) number(meta, "mTier"), MachineCatalog.item(meta)));
                }
            }
        } catch (Exception | LinkageError notGregTech) {
            return null;
        }
        // The least that will do comes first; stock and recipes decide before this order does.
        Collections.sort(cables, new Comparator<Parts.Cable>() {

            @Override
            public int compare(Parts.Cable a, Parts.Cable b) {
                return a.amps != b.amps ? Long.compare(a.amps, b.amps) : Long.compare(a.loss, b.loss);
            }
        });
        Collections.sort(itemPipes, new Comparator<Pipe>() {

            @Override
            public int compare(Pipe a, Pipe b) {
                return Integer.compare(a.capacity, b.capacity);
            }
        });
        Collections.sort(fluidPipes, new Comparator<Parts.FluidPipe>() {

            @Override
            public int compare(Parts.FluidPipe a, Parts.FluidPipe b) {
                return Integer.compare(a.litresPerTick, b.litresPerTick);
            }
        });
        List<StackKey> itemPipeItems = new ArrayList<StackKey>();
        for (Pipe pipe : itemPipes) itemPipeItems.add(pipe.item);
        return new Parts(
            new StackKey("minecraft:chest", 0, ""),
            buffers,
            tank,
            pump,
            itemPipeItems,
            cables,
            fluidPipes,
            generators,
            null,
            FLUIDS);
    }

    private static GeneratorType generator(String type) {
        if ((GENERATORS + "MTEDieselGenerator").equals(type)) return GeneratorType.COMBUSTION;
        if ((GENERATORS + "MTEGasTurbine").equals(type)) return GeneratorType.GAS_TURBINE;
        if ((GENERATORS + "MTESteamTurbine").equals(type)) return GeneratorType.STEAM_TURBINE;
        if ("gtPlusPlus.xmod.gregtech.common.tileentities.generators.MTESemiFluidGenerator".equals(type))
            return GeneratorType.SEMIFLUID;
        return null;
    }

    private static long number(Object target, String field) throws Exception {
        return ((Number) target.getClass()
            .getField(field)
            .get(target)).longValue();
    }

    private static boolean flag(Object target, String field) throws Exception {
        return target.getClass()
            .getField(field)
            .getBoolean(target);
    }
}
