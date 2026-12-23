package dev.nottambok.gtnhaibot.client.line;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** Numbers worked by hand from GTNH 5.09.51's OverclockCalculator, ProcessingLogic and ParallelHelper. */
class OverclockTest {

    private static final long LV = 32L, MV = 128L, HV = 512L, EV = 2048L;

    @Test
    void basicMachineHalvesTimeAndQuadruplesPowerPerTierAboveTheRecipe() {
        assertRun(30L, 200, 0, Overclock.basicMachine(30L, 200, LV, 1));
        assertRun(480L, 50, 2, Overclock.basicMachine(30L, 200, HV, 1));
        // 25 / 2 is floored.
        assertRun(120L, 12, 1, Overclock.basicMachine(30L, 25, MV, 1));
        assertNull(Overclock.basicMachine(120L, 100, LV, 1));
    }

    @Test
    void basicMachineCountsUlvRecipesAsLv() {
        // log4(512 / max(8, 32)) = 2: one overclock fewer than 8 EU/t would allow.
        assertRun(128L, 25, 2, Overclock.basicMachine(8L, 100, HV, 1));
        assertRun(2L, 100, 0, Overclock.basicMachine(2L, 100, LV, 1));
    }

    @Test
    void basicMachineKeepsOverclockingPastOneTick() {
        assertRun(1920L, 1, 3, Overclock.basicMachine(30L, 2, EV, 1));
    }

    @Test
    void basicMachineTakesRecipesUpToItsMapsAmperage() {
        // The arc furnace's map is 3 A: 90 EU/t runs in an LV machine, without overclocks.
        assertRun(90L, 100, 0, Overclock.basicMachine(90L, 100, LV, 3));
    }

    @Test
    void multiblockOverclocksOnHatchVoltageTimesAmps() {
        assertRun(120L, 100, 1, Overclock.multiblock(30L, 200, MV, 1, 0, 0, Overclock.Rules.STANDARD));
        // Two MV hatches give 4 A: 512 EU/t of headroom.
        assertRun(480L, 50, 2, Overclock.multiblock(30L, 200, MV, 4, 0, 0, Overclock.Rules.STANDARD));
        // One tier above the hatches runs when their amps carry it, two do not, and one LV amp is too little.
        assertRun(120L, 100, 0, Overclock.multiblock(120L, 100, LV, 4, 0, 0, Overclock.Rules.STANDARD));
        assertNull(Overclock.multiblock(500L, 100, LV, 16, 0, 0, Overclock.Rules.STANDARD));
        assertNull(Overclock.multiblock(120L, 100, LV, 1, 0, 0, Overclock.Rules.STANDARD));
    }

    @Test
    void perfectOverclocksQuarterTheTime() {
        assertRun(120L, 25, 1, Overclock.multiblock(30L, 100, MV, 1, 0, 0, Overclock.Rules.PERFECT));
    }

    @Test
    void blastFurnaceDiscountsPowerForSpareHeat() {
        // 1901 K for a 1000 K recipe: 901 K spare takes 5% off 120 EU/t, then one overclock.
        assertRun(456L, 500, 1, Overclock.multiblock(120L, 1000, HV, 1, 1000, 1901, Overclock.Rules.BLAST_FURNACE));
        assertNull(Overclock.multiblock(30L, 100, MV, 1, 1750, 1701, Overclock.Rules.BLAST_FURNACE));
    }

    @Test
    void blastFurnaceHeatMakesOverclocksPerfect() {
        // 3600 K spare: 0.95^4 of 120 EU/t is 97.74; 512 / 97 allows one overclock, made perfect by the heat.
        assertRun(391L, 250, 1, Overclock.multiblock(120L, 1000, HV, 1, 1000, 4600, Overclock.Rules.BLAST_FURNACE));
        // With 2048 EU/t both overclocks are perfect: 1000 / 16, floored.
        assertRun(1564L, 62, 2, Overclock.multiblock(120L, 1000, HV, 4, 1000, 4600, Overclock.Rules.BLAST_FURNACE));
    }

    @Test
    void multiblockTurnsOverclocksBelowOneTickIntoParallels() {
        Overclock.Run run = Overclock.multiblock(30L, 2, EV, 1, 0, 0, Overclock.Rules.STANDARD);
        assertRun(1920L, 1, 3, run);
        assertEquals(4, run.parallel);
        assertEquals(8, Overclock.multiblock(30L, 1, EV, 1, 0, 0, Overclock.Rules.STANDARD).parallel);
    }

    private static void assertRun(long euPerTick, int durationTicks, int overclocks, Overclock.Run run) {
        assertEquals(euPerTick, run.euPerTick, "EU/t");
        assertEquals(durationTicks, run.durationTicks, "ticks");
        assertEquals(overclocks, run.overclocks, "overclocks");
    }
}
