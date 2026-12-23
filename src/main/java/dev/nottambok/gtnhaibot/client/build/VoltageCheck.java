package dev.nottambok.gtnhaibot.client.build;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;

/**
 * Follows the power a generator would put out through cables, transformers and buffers, and finds what it would
 * destroy: a GregTech machine explodes on a voltage above its own, and a cable burns.
 */
final class VoltageCheck {

    /** How one block takes part in a power network. Side masks have bit {@code 1 << side} set. */
    static final class Cell {

        final String name;
        /** The voltage a cable is rated for and the sides it is connected on; the rating is 0 for anything else. */
        private long cableVoltage;
        private int links;
        private long inputVoltage, outputVoltage;
        private int inputSides, outputSides;
        private boolean unknown;

        private Cell(String name) {
            this.name = name;
        }

        static Cell cable(String name, long voltage, int links) {
            Cell cell = new Cell(name);
            cell.cableVoltage = voltage;
            cell.links = links;
            cell.unknown = voltage <= 0L;
            return cell;
        }

        static Cell block(String name, long inputVoltage, int inputSides, long outputVoltage, int outputSides) {
            Cell cell = new Cell(name);
            cell.inputVoltage = inputVoltage;
            cell.inputSides = inputSides;
            cell.outputVoltage = outputVoltage;
            cell.outputSides = outputSides;
            return cell;
        }

        /** A block whose rating cannot be read, or one that is not loaded. */
        static Cell unknown(String name) {
            Cell cell = new Cell(name);
            cell.unknown = true;
            return cell;
        }
    }

    interface Grid {

        /** The block at the position, or null when nothing there can take power. */
        Cell at(Pos position);
    }

    private static final int MAX_BLOCKS = 4096;

    private static final class Flow {

        private final Pos to;
        /** The side of {@link #to} the power comes in on. */
        private final int side;
        private final long voltage;

        private Flow(Pos to, int side, long voltage) {
            this.to = to;
            this.side = side;
            this.voltage = voltage;
        }
    }

    private VoltageCheck() {}

    /**
     * What a generator of the voltage at the position would destroy through the sides it puts power out on, or null
     * when
     * everything it reaches is rated for it. Every cable on those sides counts as connected to it, since connecting
     * them is what comes next. Anything that cannot be read counts as a danger.
     */
    static String danger(Grid grid, Pos generator, int outputSides, long voltage) {
        if (voltage <= 0L) return "the voltage of the generator at " + generator + " cannot be read";
        Deque<Flow> open = new ArrayDeque<Flow>();
        Set<String> seen = new HashSet<String>();
        spread(open, generator, outputSides, voltage);
        while (!open.isEmpty()) {
            Flow flow = open.poll();
            Cell cell = grid.at(flow.to);
            if (cell == null
                || !seen.add(flow.to + " " + flow.voltage + (cell.cableVoltage > 0L ? "" : " " + flow.side))) continue;
            if (seen.size() > MAX_BLOCKS) return "the power network is too large to check";
            if (cell.unknown)
                return "the bot cannot tell what voltage the " + cell.name + " at " + flow.to + " can take";
            if (cell.cableVoltage > 0L) {
                if (flow.voltage > cell.cableVoltage) return "the " + cell.name
                    + " at "
                    + flow.to
                    + " is rated for "
                    + cell.cableVoltage
                    + " V and would burn at "
                    + flow.voltage
                    + " V";
                spread(open, flow.to, cell.links & ~(1 << flow.side), flow.voltage);
                continue;
            }
            if ((cell.inputSides & 1 << flow.side) == 0) continue;
            if (flow.voltage > cell.inputVoltage) return "the " + cell.name
                + " at "
                + flow.to
                + " is rated for "
                + cell.inputVoltage
                + " V and would explode at "
                + flow.voltage
                + " V";
            if (cell.outputVoltage > 0L) spread(open, flow.to, cell.outputSides, cell.outputVoltage);
        }
        return null;
    }

    private static void spread(Deque<Flow> open, Pos from, int sides, long voltage) {
        for (int side = 0; side < 6; side++)
            if ((sides & 1 << side) != 0) open.add(new Flow(BuildRules.beside(from, side), side ^ 1, voltage));
    }
}
