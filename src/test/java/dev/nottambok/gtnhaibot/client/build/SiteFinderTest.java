package dev.nottambok.gtnhaibot.client.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;

class SiteFinderTest {

    private static final int FLOOR = 63;
    private static final Pos BOT = new Pos(0, FLOOR + 1, 0);
    private static final List<Pos> NOWHERE = Collections.<Pos>emptyList();
    private static final SiteFinder.Walk ANYWHERE = new SiteFinder.Walk() {

        @Override
        public boolean reaches(Pos stand) {
            return true;
        }
    };

    /** A floor over the given rectangle and nothing else, with blocks added and floor taken out. */
    private static final class Grid implements SiteFinder.BlockGrid {

        private final int minX, minZ, maxX, maxZ;
        private final Set<Pos> blocks = new HashSet<Pos>();
        private final Set<Pos> holes = new HashSet<Pos>();
        /** Columns rain falls in. */
        private final Set<Pos> open = new HashSet<Pos>();

        Grid(int minX, int minZ, int maxX, int maxZ) {
            this.minX = minX;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxZ = maxZ;
        }

        @Override
        public boolean isLoaded(int x, int z) {
            return true;
        }

        @Override
        public boolean isAir(int x, int y, int z) {
            return !isFloor(x, y, z) && !blocks.contains(new Pos(x, y, z));
        }

        @Override
        public boolean isFloor(int x, int y, int z) {
            return y == FLOOR && x >= minX && x <= maxX && z >= minZ && z <= maxZ && !holes.contains(new Pos(x, y, z));
        }

        @Override
        public boolean isDry(int x, int y, int z) {
            return !open.contains(new Pos(x, 0, z));
        }
    }

    @Test
    void rejectsSpacesWithABlockAHoleOrTooLittleRoom() {
        Grid exact = new Grid(3, 3, 12, 7);
        SiteFinder.Site site = SiteFinder.find(exact, 10, 5, 3, BOT, NOWHERE, ANYWHERE);
        assertNotNull(site);
        assertEquals(Arrays.asList(3, FLOOR + 1, 3), Arrays.asList(site.x, site.y, site.z));
        assertNull(SiteFinder.find(exact, 11, 5, 3, BOT, NOWHERE, ANYWHERE));

        // Anything in the top layer counts, such as a torch or a cable; above the box nothing does.
        exact.blocks.add(new Pos(8, FLOOR + 4, 5));
        assertNotNull(SiteFinder.find(exact, 10, 5, 3, BOT, NOWHERE, ANYWHERE));
        exact.blocks.add(new Pos(8, FLOOR + 3, 5));
        assertNull(SiteFinder.find(exact, 10, 5, 3, BOT, NOWHERE, ANYWHERE));

        Grid hole = new Grid(3, 3, 12, 7);
        hole.holes.add(new Pos(12, FLOOR, 7));
        assertNull(SiteFinder.find(hole, 10, 5, 3, BOT, NOWHERE, ANYWHERE));
    }

    @Test
    void rejectsASiteRainCanReachAnywhereEvenInItsMargin() {
        Grid roofed = new Grid(3, 3, 12, 7);
        assertNotNull(SiteFinder.find(roofed, 10, 5, 3, BOT, NOWHERE, ANYWHERE));
        roofed.open.add(new Pos(3, 0, 5));
        assertNull(SiteFinder.find(roofed, 10, 5, 3, BOT, NOWHERE, ANYWHERE));
    }

    @Test
    void turnsTheBoxToFitANarrowSpace() {
        SiteFinder.Site site = SiteFinder.find(new Grid(3, 3, 7, 12), 10, 5, 3, BOT, NOWHERE, ANYWHERE);
        assertNotNull(site);
        assertTrue(site.turned);
    }

    @Test
    void prefersSpotsNearTheGivenPlacesAndSkipsThoseTheBotCannotWalkTo() {
        Grid open = new Grid(-40, -40, 40, 40);
        Pos storage = new Pos(25, FLOOR + 1, 0);
        SiteFinder.Site near = SiteFinder.find(open, 10, 5, 3, BOT, Arrays.asList(storage, storage), ANYWHERE);
        assertNotNull(near);
        assertTrue(near.x > 12, "x " + near.x);

        // Two places that fit, the nearer one out of reach.
        Grid pair = new Grid(-25, 3, 12, 7);
        for (int x = -15; x <= 2; x++) for (int z = 3; z <= 7; z++) pair.holes.add(new Pos(x, FLOOR, z));
        SiteFinder.Site west = SiteFinder.find(pair, 10, 5, 3, BOT, NOWHERE, new SiteFinder.Walk() {

            @Override
            public boolean reaches(Pos stand) {
                return stand.x < 0;
            }
        });
        assertNotNull(west);
        assertEquals(-25, west.x);
        assertNull(SiteFinder.find(open, 10, 5, 3, BOT, NOWHERE, new SiteFinder.Walk() {

            @Override
            public boolean reaches(Pos stand) {
                return false;
            }
        }));
    }
}
