package dev.nottambok.gtnhaibot.client.machines;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidBlock;

import dev.nottambok.gtnhaibot.client.power.GeneratorType;

/**
 * Reads the GregTech blocks that make, store, or move power and fuel. The client learns little of them: whether each
 * runs (it drives the texture), its tier, how GT pipes connect, and an oil drill's fluid and flow once its GUI has been
 * open. The fluid in pipes, generators, and pumps stays on the server.
 */
public final class GregTechPower {

    public enum Kind {
        GENERATOR,
        MULTIBLOCK_GENERATOR,
        BOILER,
        BATTERY_BUFFER,
        OIL_DRILL,
        PUMP,
        FLUID_PIPE,
        PIPELINE_END
    }

    /** A power or fluid block of the world. */
    public static final class Part {

        public final Kind kind;
        public final int x, y, z;
        public final String name;
        public final int tier;
        /** For a generator of a type the planner knows; null for others. */
        public final GeneratorType type;
        public final boolean active;
        /** The fluid it delivers, or null when the client cannot know it. */
        public final String fluid;
        /** Litres per tick it delivers, 0 when unknown. */
        public final int flowPerTick;
        /** A pipe's connected sides, by ForgeDirection ordinal bit. */
        public final int connections;

        Part(Kind kind, TileEntity tile, String name, int tier, GeneratorType type, boolean active, String fluid,
            int flowPerTick, int connections) {
            this.kind = kind;
            this.x = tile.xCoord;
            this.y = tile.yCoord;
            this.z = tile.zCoord;
            this.name = name;
            this.tier = tier;
            this.type = type;
            this.active = active;
            this.fluid = fluid;
            this.flowPerTick = flowPerTick;
            this.connections = connections;
        }
    }

    private static final String MULTI = "gregtech.common.tileentities.machines.multi.";
    private static final String GT_PLUS_PLUS = "gtPlusPlus.xmod.gregtech.common.tileentities.";
    /** Most specific first: a class matches the first of these its hierarchy contains. */
    private static final Object[][] CLASSES = {
        { "gregtech.common.tileentities.generators.MTEDieselGenerator", Kind.GENERATOR, GeneratorType.COMBUSTION },
        { "gregtech.common.tileentities.generators.MTEGasTurbine", Kind.GENERATOR, GeneratorType.GAS_TURBINE },
        { "gregtech.common.tileentities.generators.MTESteamTurbine", Kind.GENERATOR, GeneratorType.STEAM_TURBINE },
        { GT_PLUS_PLUS + "generators.MTESemiFluidGenerator", Kind.GENERATOR, GeneratorType.SEMIFLUID },
        { "gregtech.api.metatileentity.implementations.MTEBasicGenerator", Kind.GENERATOR, null },
        { MULTI + "MTEExtremeDieselEngine", Kind.MULTIBLOCK_GENERATOR, null },
        { MULTI + "MTEDieselEngine", Kind.MULTIBLOCK_GENERATOR, GeneratorType.LARGE_COMBUSTION_ENGINE },
        { MULTI + "MTELargeTurbine", Kind.MULTIBLOCK_GENERATOR, null },
        { GT_PLUS_PLUS + "machines.multi.production.turbines.MTELargerTurbineBase", Kind.MULTIBLOCK_GENERATOR, null },
        { GT_PLUS_PLUS + "machines.multi.production.MTELargeSemifluidGenerator", Kind.MULTIBLOCK_GENERATOR, null },
        { "goodgenerator.blocks.tileEntity.base.MTELargeTurbineBase", Kind.MULTIBLOCK_GENERATOR, null },
        { "goodgenerator.blocks.tileEntity.MTEUniversalChemicalFuelEngine", Kind.MULTIBLOCK_GENERATOR, null },
        { "gregtech.common.tileentities.boilers.MTEBoiler", Kind.BOILER, null },
        { MULTI + "MTELargeBoiler", Kind.BOILER, null },
        { "gregtech.api.metatileentity.implementations.MTEBasicBatteryBuffer", Kind.BATTERY_BUFFER, null },
        { MULTI + "MTEOilDrillBase", Kind.OIL_DRILL, null },
        { "gregtech.common.tileentities.machines.basic.MTEPump", Kind.PUMP, null },
        { "gregtech.api.metatileentity.implementations.MTEFluidPipe", Kind.FLUID_PIPE, null },
        { "gregtech.common.tileentities.machines.long_distance.MTELongDistancePipelineFluid", Kind.PIPELINE_END,
            null } };
    private static final Object[] NONE = {};
    /** What each metatileentity class is, from {@link #CLASSES}, or {@link #NONE}. */
    private static final Map<Class<?>, Object[]> known = new HashMap<Class<?>, Object[]>();
    /** How far below a pump its mining pipe may reach. */
    private static final int MAX_PUMP_DEPTH = 255;
    /** How far around the tip of a pump's pipe it pumps fluid blocks first. */
    private static final int PUMP_REACH = 2;

    private GregTechPower() {}

    /** The power or fluid part at the tile, or null when it is none. */
    public static Part read(TileEntity tile) {
        if (tile == null || !GregTechMachines.available() || !GregTechMachines.gregTechTile.isInstance(tile))
            return null;
        try {
            Object meta = GregTechMachines.invoke(tile, "getMetaTileEntity");
            if (meta == null) return null;
            Object[] what = classify(meta.getClass());
            if (what == NONE) return null;
            Kind kind = (Kind) what[1];
            GeneratorType type = (GeneratorType) what[2];
            if (kind == Kind.FLUID_PIPE) {
                // A base may hold hundreds of pipes, so the public field is read directly.
                int connections = meta.getClass()
                    .getField("mConnections")
                    .getByte(meta) & 0x3F;
                return new Part(kind, tile, "fluid pipe", -1, null, false, null, 0, connections);
            }
            Object tierField = optionalField(meta, "mTier");
            int tier = tierField instanceof Number ? ((Number) tierField).intValue() : -1;
            boolean active = Boolean.TRUE.equals(GregTechMachines.invoke(tile, "isActive"));
            String fluid = null;
            int flow = 0;
            if (kind == Kind.OIL_DRILL) {
                // Synced only while the drill's GUI is open, as the name the server shows players.
                Object shown = optionalField(meta, "clientFluidType");
                fluid = shown == null ? null : fluidNamed(String.valueOf(shown));
                Object perTick = optionalField(meta, "clientFlowPerTick");
                flow = perTick instanceof Number ? ((Number) perTick).intValue() : 0;
            } else if (kind == Kind.PUMP) fluid = pumpedFluid(tile);
            Object name = GregTechMachines.invoke(meta, "getLocalName");
            return new Part(
                kind,
                tile,
                name == null ? kind.name()
                    .toLowerCase(Locale.ROOT) : String.valueOf(name),
                tier,
                type,
                active,
                fluid,
                flow,
                0);
        } catch (Exception ex) {
            return null;
        }
    }

    public static boolean isGregTech(TileEntity tile) {
        return tile != null && GregTechMachines.available() && GregTechMachines.gregTechTile.isInstance(tile);
    }

    private static synchronized Object[] classify(Class<?> metaClass) {
        Object[] what = known.get(metaClass);
        if (what != null) return what;
        what = NONE;
        for (Object[] candidate : CLASSES) {
            for (Class<?> type = metaClass; type != null && what == NONE; type = type.getSuperclass())
                if (candidate[0].equals(type.getName())) what = candidate;
            if (what != NONE) break;
        }
        known.put(metaClass, what);
        return what;
    }

    /**
     * What a pump pumps, read from the world below it: the first fluid block down its mining pipe, or around the
     * pipe's tip, where it pumps first. Null when none is in sight, such as when the chunk below is not loaded.
     */
    private static String pumpedFluid(TileEntity tile) {
        World world = tile.getWorldObj();
        if (world == null) return null;
        int x = tile.xCoord, z = tile.zCoord;
        for (int y = tile.yCoord - 1; y >= 0 && tile.yCoord - y <= MAX_PUMP_DEPTH; y--) {
            Block block = world.getBlock(x, y, z);
            String fluid = fluidOf(block);
            if (fluid != null) return fluid;
            if (block.isAir(world, x, y, z) || isMiningPipe(block)) continue;
            for (int dy = 0; dy <= 1; dy++)
                for (int dx = -PUMP_REACH; dx <= PUMP_REACH; dx++) for (int dz = -PUMP_REACH; dz <= PUMP_REACH; dz++) {
                    fluid = fluidOf(world.getBlock(x + dx, y + 1 - dy, z + dz));
                    if (fluid != null) return fluid;
                }
            return null;
        }
        return null;
    }

    private static boolean isMiningPipe(Block block) {
        Object id = Block.blockRegistry.getNameForObject(block);
        String name = id == null ? ""
            : String.valueOf(id)
                .toLowerCase(Locale.ROOT);
        return name.contains("miningpipe") || name.contains("miningtip");
    }

    private static String fluidOf(Block block) {
        if (block instanceof IFluidBlock) {
            Fluid fluid = ((IFluidBlock) block).getFluid();
            return fluid == null ? null : fluid.getName();
        }
        if (block.getMaterial() == Material.water) return FluidRegistry.WATER.getName();
        if (block.getMaterial() == Material.lava) return FluidRegistry.LAVA.getName();
        return null;
    }

    /** The registry name of the fluid with the shown name, or the shown name when none matches. */
    private static String fluidNamed(String shown) {
        if (shown.length() == 0 || "None".equals(shown)) return null;
        for (Fluid fluid : FluidRegistry.getRegisteredFluids()
            .values()) {
            try {
                if (shown.equals(fluid.getLocalizedName(new FluidStack(fluid, 0)))) return fluid.getName();
            } catch (RuntimeException ignored) {}
        }
        return shown;
    }

    private static Object optionalField(Object target, String name) {
        try {
            return GregTechMachines.field(target, name);
        } catch (Exception ex) {
            return null;
        }
    }
}
