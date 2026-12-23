package dev.nottambok.gtnhaibot.client.build;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.nottambok.gtnhaibot.client.crafting.StackKey;
import dev.nottambok.gtnhaibot.client.power.GeneratorType;

/**
 * The blocks and covers, besides the machines, a line is built from, as the loaded pack defines them, and which of them
 * to use: one the base has enough of first, then one with a known recipe, then the first that will do.
 */
public final class Parts {

    /** What the base has and can make. */
    public interface Stock {

        int count(StackKey item);

        boolean craftable(StackKey item);
    }

    /** What decides whether a pipe holds a fluid. */
    public interface FluidTraits {

        int kelvin(String fluid);

        boolean gas(String fluid);
    }

    /** An insulated cable. */
    public static final class Cable {

        public final StackKey item;
        public final long voltage;
        /** More amps than this burn it. */
        public final long amps;
        /** Volts each cable takes off every packet through it. */
        public final long loss;

        public Cable(StackKey item, long voltage, long amps, long loss) {
            this.item = item;
            this.voltage = voltage;
            this.amps = amps;
            this.loss = loss;
        }
    }

    public static final class FluidPipe {

        final StackKey item;
        final int litresPerTick;
        /** Hotter fluid burns the pipe. */
        final int maxKelvin;
        /** Other pipes leak gases. */
        final boolean gasProof;

        public FluidPipe(StackKey item, int litresPerTick, int maxKelvin, boolean gasProof) {
            this.item = item;
            this.litresPerTick = litresPerTick;
            this.maxKelvin = maxKelvin;
            this.gasProof = gasProof;
        }
    }

    public static final class Generator {

        final GeneratorType type;
        final int tier;
        final StackKey item;

        public Generator(GeneratorType type, int tier, StackKey item) {
            this.type = type;
            this.tier = tier;
            this.item = item;
        }
    }

    /** An LV Electric Pump as a cover moves this many litres a tick (MetaGeneratedItem01 registers it with 32). */
    static final int PUMP_LITRES_PER_TICK = 32;

    final StackKey chest;
    /** Chest Buffers by tier: 27 slots a player fills, which it pushes out of one side without power. */
    private final Map<Integer, StackKey> buffers;
    /** A Super Tank, which keeps its fluid until a pump cover moves it. */
    final StackKey tank;
    /** An LV Electric Pump, which as a cover pushes out of the block it is on. */
    final StackKey pump;
    private final List<StackKey> itemPipes;
    private final List<Cable> cables;
    private final List<FluidPipe> fluidPipes;
    private final List<Generator> generators;
    private final Stock stock;
    private final FluidTraits fluids;

    /** Lists come in order of preference; a null item is one the pack lacks. */
    public Parts(StackKey chest, Map<Integer, StackKey> buffers, StackKey tank, StackKey pump, List<StackKey> itemPipes,
        List<Cable> cables, List<FluidPipe> fluidPipes, List<Generator> generators, Stock stock, FluidTraits fluids) {
        this.chest = chest;
        this.buffers = buffers;
        this.tank = tank;
        this.pump = pump;
        this.itemPipes = itemPipes;
        this.cables = cables;
        this.fluidPipes = fluidPipes;
        this.generators = generators;
        this.stock = stock;
        this.fluids = fluids;
    }

    /** The same parts for what the base has now. */
    Parts with(Stock stock, FluidTraits fluids) {
        return new Parts(chest, buffers, tank, pump, itemPipes, cables, fluidPipes, generators, stock, fluids);
    }

    /** The Chest Buffer of the tier, or null. */
    StackKey buffer(int tier) {
        return buffers.get(tier);
    }

    /**
     * How many items a minute a Chest Buffer of the tier surely moves. MTEChestBuffer moves one stack every 400, 200,
     * 100, 20 and 4 ticks from ULV to EV, but MTEBuffer.onPostTick stops looking 50 ticks after a move and then only
     * looks every 200, so an MV one is no faster than an LV one. An item pipe surely takes a stack a second, so faster
     * buffers count as that. A move is of one kind of item, so several kinds take turns.
     */
    static int bufferItemsPerMinute(int tier, int kinds) {
        int ticks = tier <= 0 ? 400 : tier <= 2 ? 200 : 20;
        return 1200 / ticks * 64 / Math.max(1, kinds);
    }

    /** Whether the planner puts the block in for the station; the bot opens no other as one. */
    boolean serves(Station station, StackKey block) {
        if (station.fluid() != null) return block.equals(tank);
        return station.role == Station.Role.OUTPUT ? block.equals(chest)
            : station.role == Station.Role.INPUT && buffers.containsValue(block);
    }

    int stored(StackKey item) {
        return stock.count(item);
    }

    /** A cable of exactly the voltage that carries the amps, or null. */
    Cable cable(long voltage, long amps, int needed) {
        Cable best = null;
        int bestRank = Integer.MAX_VALUE;
        for (Cable cable : cables) {
            if (cable.voltage != voltage || cable.amps < amps || cable.loss >= voltage) continue;
            int rank = rank(cable.item, needed);
            if (rank < bestRank) {
                best = cable;
                bestRank = rank;
            }
        }
        return best;
    }

    StackKey itemPipe(int needed) {
        return best(itemPipes, needed);
    }

    /** A pipe that carries the fluid at the rate without burning or leaking, or null. */
    StackKey fluidPipe(String fluid, double litresPerTick, int needed) {
        int kelvin = fluids.kelvin(fluid);
        boolean gas = fluids.gas(fluid);
        List<StackKey> fitting = new ArrayList<StackKey>();
        for (FluidPipe pipe : fluidPipes)
            if (pipe.litresPerTick >= litresPerTick && pipe.maxKelvin >= kelvin && (pipe.gasProof || !gas))
                fitting.add(pipe.item);
        return best(fitting, needed);
    }

    StackKey generator(GeneratorType type, int tier) {
        for (Generator generator : generators)
            if (generator.type == type && generator.tier == tier) return generator.item;
        return null;
    }

    private StackKey best(List<StackKey> items, int needed) {
        StackKey best = null;
        int bestRank = Integer.MAX_VALUE;
        for (StackKey item : items) {
            int rank = rank(item, needed);
            if (rank < bestRank) {
                best = item;
                bestRank = rank;
            }
        }
        return best;
    }

    private int rank(StackKey item, int needed) {
        return stock.count(item) >= needed ? 0 : stock.craftable(item) ? 1 : 2;
    }
}
