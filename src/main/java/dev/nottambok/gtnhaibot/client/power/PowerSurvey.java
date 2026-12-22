package dev.nottambok.gtnhaibot.client.power;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidHandler;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.nottambok.gtnhaibot.client.machines.GregTechPower;

/**
 * What powers the base and what fuel it has, gathered from the machine scan: generators, boilers, battery buffers,
 * pumps, oil drills, long-distance pipeline ends, GT fluid pipes, and the tanks whose contents the client sees. GT
 * pipes do not tell the client what flows in them, so a pipeline's fluid is inferred from the tanks it fills: a tank
 * joined by pipes to a pipeline end, pump, or drill counts as fed continuously. The survey is immutable; each scan
 * builds a new one and keeps what was seen outside its area.
 */
public final class PowerSurvey {

    public static final PowerSurvey EMPTY = new PowerSurvey(
        Collections.<GregTechPower.Part>emptyList(),
        Collections.<RawTank>emptyList());

    /** Fluid in a GregTech tank as the bot last read it from the tank's GUI. */
    public static final class Reading {

        final int x, y, z;
        final String fluid;
        final long amount;

        public Reading(int x, int y, int z, String fluid, long amount) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.fluid = fluid;
            this.amount = amount;
        }
    }

    /** What one tank tile shows the client; a stack or structure of tanks shows the same shared tank in each. */
    private static final class RawTank {

        final int x, y, z;
        final Class<?> type;
        final String fluid;
        final long amount;

        RawTank(TileEntity tile, String fluid, long amount) {
            this.x = tile.xCoord;
            this.y = tile.yCoord;
            this.z = tile.zCoord;
            this.type = tile.getClass();
            this.fluid = fluid;
            this.amount = amount;
        }
    }

    private static final int MAX_JSON_GENERATORS = 10;
    private static final int MAX_JSON_SOURCES = 8;
    private static final int MAX_JSON_FLUIDS = 10;
    private static final int[][] SIDES = { { 0, -1, 0 }, { 0, 1, 0 }, { 0, 0, -1 }, { 0, 0, 1 }, { -1, 0, 0 },
        { 1, 0, 0 } };
    /** Whether a tile entity class is a tank, by a class in its hierarchy named so. */
    private static final Map<Class<?>, Boolean> tankClasses = new HashMap<Class<?>, Boolean>();

    private final List<GregTechPower.Part> parts;
    private final List<RawTank> rawTanks;
    /** Tank groups, one entry per shared tank, at its first tile. */
    private final List<RawTank> tanks = new ArrayList<RawTank>();
    /**
     * For each tank tile and GT tank joined to a pipeline end, pump, or drill: which one. Which way a long-distance
     * pipeline runs is known only to the server, so a tank joined to one is taken to be filled by it.
     */
    private final Map<Long, String> fedBy = new HashMap<Long, String>();
    private int fluidPipes;

    private PowerSurvey(List<GregTechPower.Part> parts, List<RawTank> rawTanks) {
        this.parts = parts;
        this.rawTanks = rawTanks;
    }

    /** Starts a scan of the chunks within the radius, keeping what this survey saw outside them. */
    public Scan rescan(int chunkX, int chunkZ, int radiusChunks) {
        Scan scan = new Scan();
        for (GregTechPower.Part part : parts)
            if (outside(part.x, part.z, chunkX, chunkZ, radiusChunks)) scan.parts.add(part);
        for (RawTank tank : rawTanks) if (outside(tank.x, tank.z, chunkX, chunkZ, radiusChunks)) scan.tanks.add(tank);
        return scan;
    }

    private static boolean outside(int x, int z, int chunkX, int chunkZ, int radius) {
        return Math.abs((x >> 4) - chunkX) > radius || Math.abs((z >> 4) - chunkZ) > radius;
    }

    /** One machine scan's findings, added tile by tile. */
    public static final class Scan {

        private final List<GregTechPower.Part> parts = new ArrayList<GregTechPower.Part>();
        private final List<RawTank> tanks = new ArrayList<RawTank>();

        private Scan() {}

        public void visit(TileEntity tile) {
            GregTechPower.Part part = GregTechPower.read(tile);
            if (part != null) parts.add(part);
            else if (tile instanceof IFluidHandler && !GregTechPower.isGregTech(tile) && isTank(tile.getClass())) {
                FluidTankInfo[] infos;
                try {
                    infos = ((IFluidHandler) tile).getTankInfo(ForgeDirection.UNKNOWN);
                } catch (RuntimeException ex) {
                    return;
                }
                if (infos == null) return;
                for (FluidTankInfo info : infos)
                    if (info != null && info.fluid != null && info.fluid.getFluid() != null && info.fluid.amount > 0)
                        tanks.add(
                            new RawTank(
                                tile,
                                info.fluid.getFluid()
                                    .getName(),
                                info.fluid.amount));
            }
        }

        public PowerSurvey finish() {
            PowerSurvey survey = new PowerSurvey(
                Collections.unmodifiableList(new ArrayList<GregTechPower.Part>(parts)),
                Collections.unmodifiableList(new ArrayList<RawTank>(tanks)));
            survey.link();
            return survey;
        }
    }

    private static synchronized boolean isTank(Class<?> tileClass) {
        Boolean known = tankClasses.get(tileClass);
        if (known == null) {
            known = Boolean.FALSE;
            for (Class<?> type = tileClass; type != null && !known.booleanValue(); type = type.getSuperclass())
                if (type.getSimpleName()
                    .contains("Tank")) known = Boolean.TRUE;
            tankClasses.put(tileClass, known);
        }
        return known.booleanValue();
    }

    /** Groups tank tiles that show one shared tank, and finds what pipes and adjacency feed each tank. */
    private void link() {
        Map<Long, RawTank> tankAt = new HashMap<Long, RawTank>();
        for (RawTank tank : rawTanks) tankAt.put(key(tank.x, tank.y, tank.z), tank);
        Set<Long> grouped = new HashSet<Long>();
        Map<Long, RawTank> groupOf = new HashMap<Long, RawTank>();
        for (RawTank tank : rawTanks) {
            Long start = key(tank.x, tank.y, tank.z);
            if (!grouped.add(start)) continue;
            tanks.add(tank);
            Deque<RawTank> open = new ArrayDeque<RawTank>();
            open.add(tank);
            while (!open.isEmpty()) {
                RawTank at = open.poll();
                groupOf.put(key(at.x, at.y, at.z), tank);
                for (int[] side : SIDES) {
                    Long next = key(at.x + side[0], at.y + side[1], at.z + side[2]);
                    RawTank neighbour = tankAt.get(next);
                    if (neighbour != null && neighbour.type == tank.type
                        && neighbour.fluid.equals(tank.fluid)
                        && neighbour.amount == tank.amount
                        && grouped.add(next)) open.add(neighbour);
                }
            }
        }
        Map<Long, GregTechPower.Part> pipes = new HashMap<Long, GregTechPower.Part>();
        Map<Long, GregTechPower.Part> feeders = new HashMap<Long, GregTechPower.Part>();
        for (GregTechPower.Part part : parts) {
            if (part.kind == GregTechPower.Kind.FLUID_PIPE) pipes.put(key(part.x, part.y, part.z), part);
            else if (feeds(part)) feeders.put(key(part.x, part.y, part.z), part);
        }
        fluidPipes = pipes.size();
        // A feeder fills what touches it; through pipes, everything at the ends of the pipe network it touches.
        for (GregTechPower.Part feeder : feeders.values()) {
            String source = describe(feeder);
            for (int[] side : SIDES) markFed(key(feeder.x + side[0], feeder.y + side[1], feeder.z + side[2]), source);
        }
        Set<Long> visited = new HashSet<Long>();
        for (Long start : pipes.keySet()) {
            if (!visited.add(start)) continue;
            List<Long> ends = new ArrayList<Long>();
            Deque<Long> open = new ArrayDeque<Long>();
            open.add(start);
            while (!open.isEmpty()) {
                GregTechPower.Part pipe = pipes.get(open.poll());
                for (int side = 0; side < SIDES.length; side++) {
                    if ((pipe.connections & 1 << side) == 0) continue;
                    Long next = key(pipe.x + SIDES[side][0], pipe.y + SIDES[side][1], pipe.z + SIDES[side][2]);
                    GregTechPower.Part neighbour = pipes.get(next);
                    if (neighbour == null) ends.add(next);
                    else if ((neighbour.connections & 1 << (side ^ 1)) != 0 && visited.add(next)) open.add(next);
                }
            }
            String source = null;
            for (Long end : ends) if (feeders.containsKey(end)) source = describe(feeders.get(end));
            if (source != null) for (Long end : ends) markFed(end, source);
        }
        // Every tile of a shared tank is fed when one is.
        for (Map.Entry<Long, RawTank> member : groupOf.entrySet()) {
            String source = fedBy.get(member.getKey());
            RawTank group = member.getValue();
            if (source != null) fedBy.put(key(group.x, group.y, group.z), source);
        }
    }

    private void markFed(Long at, String source) {
        if (!fedBy.containsKey(at)) fedBy.put(at, source);
    }

    private static boolean feeds(GregTechPower.Part part) {
        return part.kind == GregTechPower.Kind.PIPELINE_END || part.kind == GregTechPower.Kind.PUMP
            || part.kind == GregTechPower.Kind.OIL_DRILL;
    }

    private static String describe(GregTechPower.Part part) {
        String at = " at " + part.x + "," + part.y + "," + part.z;
        // The client cannot see which way a pipeline runs, so an end near the base is taken to deliver there.
        return part.kind == GregTechPower.Kind.PIPELINE_END
            ? "long-distance pipeline end" + at + " (inflow inferred: its direction is not visible)"
            : part.name + at;
    }

    private static Long key(int x, int y, int z) {
        return Long.valueOf(((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | (y & 0xFFFL));
    }

    /**
     * The fluids the base has: seen and read tanks (continuous when fed), pumps and drills whose fluid is known,
     * boilers' steam, and fluid in containers in chests.
     *
     * @param readings       GregTech tanks the bot has read
     * @param containedFluid millibuckets of each fluid in cells and other containers in known chests
     */
    public List<PowerPlanner.Supply> supplies(List<Reading> readings, Map<String, Long> containedFluid) {
        List<PowerPlanner.Supply> supplies = new ArrayList<PowerPlanner.Supply>();
        for (RawTank tank : tanks)
            supplies.add(tankSupply(tank.fluid, tank.amount, tank.type.getSimpleName(), tank.x, tank.y, tank.z));
        for (Reading reading : readings) if (reading.fluid != null && reading.amount > 0)
            supplies.add(tankSupply(reading.fluid, reading.amount, "GT tank", reading.x, reading.y, reading.z));
        int boilers = 0;
        for (GregTechPower.Part part : parts) {
            if (part.kind == GregTechPower.Kind.BOILER) boilers++;
            else if (part.fluid != null
                && (part.kind == GregTechPower.Kind.PUMP || part.kind == GregTechPower.Kind.OIL_DRILL))
                supplies.add(
                    new PowerPlanner.Supply(
                        part.fluid,
                        true,
                        -1L,
                        part.flowPerTick,
                        describe(part) + (part.kind == GregTechPower.Kind.PUMP ? " (a finite deposit)" : "")));
        }
        if (boilers > 0) supplies.add(
            new PowerPlanner.Supply(
                GeneratorType.STEAM,
                false,
                -1L,
                0,
                boilers + " boilers, while fed with fuel and water"));
        for (Map.Entry<String, Long> fluid : containedFluid.entrySet()) supplies.add(
            new PowerPlanner.Supply(
                fluid.getKey(),
                false,
                fluid.getValue()
                    .longValue(),
                0,
                "containers in chests"));
        return supplies;
    }

    private PowerPlanner.Supply tankSupply(String fluid, long amount, String type, int x, int y, int z) {
        String source = fedBy.get(key(x, y, z));
        return new PowerPlanner.Supply(
            fluid,
            source != null,
            amount,
            0,
            type + " " + x + "," + y + "," + z + (source == null ? "" : " linked to " + source));
    }

    /**
     * Where the base's supply of the fluid is, as x, y, z: a tank filled continuously, else another tank, pump or
     * drill, or a boiler for steam; null when none is seen.
     */
    public int[] locate(String fluid) {
        RawTank found = null;
        for (RawTank tank : tanks) {
            if (!tank.fluid.equals(fluid)) continue;
            if (fedBy.containsKey(key(tank.x, tank.y, tank.z))) return new int[] { tank.x, tank.y, tank.z };
            if (found == null) found = tank;
        }
        if (found != null) return new int[] { found.x, found.y, found.z };
        for (GregTechPower.Part part : parts)
            if (fluid.equals(part.fluid) || GeneratorType.STEAM.equals(fluid) && part.kind == GregTechPower.Kind.BOILER)
                return new int[] { part.x, part.y, part.z };
        return null;
    }

    /** The generators the planner knows, with their tier; a Large Combustion Engine runs at EV. */
    public List<PowerPlanner.Generator> generators() {
        List<PowerPlanner.Generator> generators = new ArrayList<PowerPlanner.Generator>();
        for (GregTechPower.Part part : parts) if (part.type != null) generators.add(
            new PowerPlanner.Generator(part.type, part.type == GeneratorType.LARGE_COMBUSTION_ENGINE ? 4 : part.tier));
        return generators;
    }

    /**
     * The snapshot's view: generators by name (nearest first), boilers, battery buffers, fluid sources, and the
     * fluids the base has, bounded in size.
     */
    public JsonObject toJson(final int playerX, final int playerZ, List<PowerPlanner.Supply> supplies) {
        List<GregTechPower.Part> sorted = new ArrayList<GregTechPower.Part>(parts);
        Collections.sort(sorted, new Comparator<GregTechPower.Part>() {

            @Override
            public int compare(GregTechPower.Part a, GregTechPower.Part b) {
                return Long.compare(distSq(a, playerX, playerZ), distSq(b, playerX, playerZ));
            }
        });
        Map<String, JsonObject> generators = new LinkedHashMap<String, JsonObject>();
        JsonArray sources = new JsonArray();
        int boilers = 0, activeBoilers = 0, buffers = 0;
        for (GregTechPower.Part part : sorted) {
            if (part.kind == GregTechPower.Kind.GENERATOR || part.kind == GregTechPower.Kind.MULTIBLOCK_GENERATOR) {
                JsonObject group = generators.get(part.name);
                if (group == null) {
                    if (generators.size() >= MAX_JSON_GENERATORS) continue;
                    group = new JsonObject();
                    group.addProperty("name", part.name);
                    if (part.tier >= 0) group.addProperty("tier", PowerTiers.name(part.tier));
                    group.addProperty("nearest", part.x + "," + part.y + "," + part.z);
                    group.addProperty("count", 0);
                    group.addProperty("active", 0);
                    generators.put(part.name, group);
                }
                group.addProperty(
                    "count",
                    group.get("count")
                        .getAsInt() + 1);
                if (part.active) group.addProperty(
                    "active",
                    group.get("active")
                        .getAsInt() + 1);
            } else if (part.kind == GregTechPower.Kind.BOILER) {
                boilers++;
                if (part.active) activeBoilers++;
            } else if (part.kind == GregTechPower.Kind.BATTERY_BUFFER) buffers++;
            else if (feeds(part) && sources.size() < MAX_JSON_SOURCES) {
                JsonObject source = new JsonObject();
                source.addProperty(
                    "kind",
                    part.kind == GregTechPower.Kind.PIPELINE_END ? "pipelineEnd"
                        : part.kind == GregTechPower.Kind.PUMP ? "pump" : "oilDrill");
                source.addProperty("at", part.x + "," + part.y + "," + part.z);
                source.addProperty("active", part.active);
                if (part.fluid != null) source.addProperty("fluid", part.fluid);
                if (part.flowPerTick > 0) source.addProperty("litresPerSecond", part.flowPerTick * 20);
                sources.add(source);
            }
        }
        JsonObject out = new JsonObject();
        JsonArray generatorArray = new JsonArray();
        for (JsonObject group : generators.values()) generatorArray.add(group);
        out.add("generators", generatorArray);
        JsonObject boilerJson = new JsonObject();
        boilerJson.addProperty("count", boilers);
        boilerJson.addProperty("active", activeBoilers);
        out.add("boilers", boilerJson);
        out.addProperty("batteryBuffers", buffers);
        out.add("sources", sources);
        Map<String, PowerPlanner.Supply> merged = new LinkedHashMap<String, PowerPlanner.Supply>();
        for (PowerPlanner.Supply supply : supplies) {
            PowerPlanner.Supply known = merged.get(supply.fluid);
            merged.put(supply.fluid, known == null ? supply : known.merge(supply));
        }
        List<PowerPlanner.Supply> fluids = new ArrayList<PowerPlanner.Supply>(merged.values());
        Collections.sort(fluids, new Comparator<PowerPlanner.Supply>() {

            @Override
            public int compare(PowerPlanner.Supply a, PowerPlanner.Supply b) {
                if (a.continuous != b.continuous) return a.continuous ? -1 : 1;
                return Long.compare(b.amount, a.amount);
            }
        });
        JsonObject fluidJson = new JsonObject();
        for (PowerPlanner.Supply fluid : fluids.subList(0, Math.min(MAX_JSON_FLUIDS, fluids.size()))) {
            JsonObject entry = new JsonObject();
            if (fluid.amount >= 0) entry.addProperty("mB", fluid.amount);
            entry.addProperty("continuous", fluid.continuous);
            fluidJson.add(fluid.fluid, entry);
        }
        out.add("fluids", fluidJson);
        out.addProperty("gtFluidPipes", fluidPipes);
        return out;
    }

    private static long distSq(GregTechPower.Part part, int x, int z) {
        long dx = part.x - x, dz = part.z - z;
        return dx * dx + dz * dz;
    }
}
