package dev.nottambok.gtnhaibot.client.build;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.nottambok.gtnhaibot.client.build.VoltageCheck.Cell;
import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;

/** Networks along +x, with the generator at x 0 putting power out on its east side. */
class VoltageCheckTest {

    private static final int ALL = 63, WEST = 1 << 4, EAST = 1 << 5;

    private final Map<Pos, Cell> cells = new HashMap<Pos, Cell>();

    private void put(int x, Cell cell) {
        cells.put(new Pos(x, 64, 0), cell);
    }

    private String danger(long voltage) {
        return VoltageCheck.danger(cells::get, new Pos(0, 64, 0), EAST, voltage);
    }

    @Test
    void refusesAMachineRatedBelowTheGenerator() {
        put(1, Cell.cable("cable", 512, WEST | EAST));
        put(2, Cell.cable("cable", 512, WEST | EAST));
        put(3, Cell.block("macerator", 32, ALL, 0, 0));
        assertNull(danger(32));
        assertTrue(danger(128).contains("macerator"));
    }

    @Test
    void refusesABurningCableAndAnythingUnreadable() {
        put(1, Cell.cable("tin cable", 32, WEST | EAST));
        assertTrue(danger(128).contains("tin cable"));
        put(2, Cell.unknown("odd machine"));
        assertTrue(danger(32).contains("odd machine"));
        assertTrue(danger(0).contains("cannot be read"));
    }

    @Test
    void followsATransformersOwnOutputVoltage() {
        put(1, Cell.block("transformer", 128, WEST, 32, EAST));
        put(2, Cell.block("macerator", 32, ALL, 0, 0));
        assertNull(danger(128));
        put(1, Cell.block("transformer", 512, WEST, 128, EAST));
        assertTrue(danger(512).contains("macerator"));
    }

    @Test
    void ignoresWhatACableIsNotConnectedTo() {
        put(1, Cell.cable("cable", 128, WEST));
        put(2, Cell.block("macerator", 32, ALL, 0, 0));
        assertNull(danger(128));
    }
}
