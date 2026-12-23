package dev.nottambok.gtnhaibot.client.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PlayerNavigatorTest {

    @Test
    void onALadderDescendsToANodeTheFeetAreMostOfABlockAbove() {
        assertTrue(PlayerNavigator.ladderSpeed(57.9D, 57) < 0.0D);
        assertEquals(0.0D, PlayerNavigator.ladderSpeed(57.1D, 57));
        assertTrue(PlayerNavigator.ladderSpeed(56.6D, 57) > 0.0D);
    }
}
