package dev.nottambok.gtnhaibot.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

class SurvivalTest {

    private static final BooleanSupplier IN_SIGHT = () -> true;
    private static final BooleanSupplier BEHIND_A_WALL = () -> false;

    @Test
    void aShooterInSightIsADangerButNotOneBehindAWall() {
        assertEquals(
            "Skeleton could shoot from 12 blocks away",
            Survival.threat("Skeleton", 12, true, false, IN_SIGHT));
        assertNull(Survival.threat("Skeleton", 12, true, true, BEHIND_A_WALL));
        assertNull(Survival.threat("Skeleton", 20, true, true, IN_SIGHT));
    }

    @Test
    void aMobInSightIsADangerOnlyWhileThePlayerIsHurt() {
        assertNull(Survival.threat("Zombie", 9, false, false, IN_SIGHT));
        assertEquals(
            "hurt while Zombie watched from 9 blocks away",
            Survival.threat("Zombie", 9, false, true, IN_SIGHT));
        assertEquals("Zombie came within 4 blocks", Survival.threat("Zombie", 4, false, false, BEHIND_A_WALL));
    }
}
