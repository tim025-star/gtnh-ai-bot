package dev.nottambok.gtnhaibot.client.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.nottambok.gtnhaibot.client.crafting.StackKey;

class TendRulesTest {

    private static final StackKey ORE = new StackKey("test:ore", 0, ""), SAND = new StackKey("test:sand", 0, "");

    @Test
    void stocksAnHourWithinEachKindsShareOfTheBuffer() {
        assertEquals(120, TendRules.wanted(2.0D, 1, 64));
        assertEquals(27 * 64, TendRules.wanted(100.0D, 1, 64));
        assertEquals(13 * 64, TendRules.wanted(100.0D, 2, 64));
        assertEquals(1, TendRules.wanted(0.0D, 1, 64));
    }

    @Test
    void takesNoMoreThanIsStoredAndFits() {
        Map<StackKey, Integer> missing = new LinkedHashMap<StackKey, Integer>();
        missing.put(ORE, 500);
        missing.put(SAND, 100);
        Map<StackKey, Integer> trip = new LinkedHashMap<StackKey, Integer>();
        trip.put(ORE, 128);
        trip.put(SAND, 100);
        assertEquals(trip, TendRules.trip(missing, item -> ORE.equals(item) ? 128 : 1000, item -> 64, 36));
        // Whole stacks come out of a chest, so one of the three slots stays free for the rest of the last.
        assertEquals(Collections.singletonMap(ORE, 128), TendRules.trip(missing, item -> 1000, item -> 64, 3));
        assertEquals(Collections.emptyMap(), TendRules.trip(missing, item -> 0, item -> 64, 36));
    }

    @Test
    void storesOnlyWhatTheBotTookItself() {
        Map<StackKey, Integer> before = Collections.singletonMap(ORE, 10), now = new LinkedHashMap<StackKey, Integer>();
        now.put(ORE, 30);
        now.put(SAND, 5);
        // The sand was picked up while the bot fetched ore.
        Map<StackKey, Integer> taken = TendRules.account(Collections.emptyMap(), before, now, ORE::matches);
        assertEquals(Collections.singletonMap(ORE, 20), taken);
        assertEquals(taken, TendRules.held(taken, now));
        // Loading more than it took uses up what it took, and none of the player's own is stored after that.
        taken = TendRules.account(taken, now, Collections.singletonMap(ORE, 5), ORE::matches);
        assertEquals(Collections.emptyMap(), TendRules.held(taken, now));
    }

    @Test
    void leavesHarmfulOutputsWhichStopTheLineOnlyOnceTheChestIsFull() {
        StackKey hot = new StackKey("test:hot", 0, "");
        TendRules.Output chest = TendRules
            .output(Arrays.asList(SAND, hot, ORE, null), Arrays.asList(1, 2, 3, 0), item -> item != SAND, hot::equals);
        assertEquals(2, chest.next);
        assertEquals(3, chest.takable);
        assertEquals(2, chest.harmful);
        assertFalse(chest.isFull());

        chest = TendRules.output(Arrays.asList(hot, hot), Arrays.asList(64, 64), item -> true, hot::equals);
        assertEquals(-1, chest.next);
        assertTrue(chest.isFull());
    }
}
