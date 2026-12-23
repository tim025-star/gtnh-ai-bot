package dev.nottambok.gtnhaibot.client.build;

import java.util.List;

import dev.nottambok.gtnhaibot.client.navigation.GridPathfinder.Pos;

/**
 * Finds where a layout fits: a box of nothing but air in loaded chunks, on a floor of full blocks without tile
 * entities, that the bot can walk to. The box includes the layout's margin, so nothing in it touches a block of the
 * base but the floor, and has a roof over all of it where it can rain. Of the boxes that fit, the one closest to the
 * bot and the places given wins.
 *
 * <p>
 * GregTech machines explode in rain and thunderstorms. BaseMetaTileEntity.isRainExposed goes by the highest block that
 * stops rain in a column: a machine is exposed unless there is one above it, and one at its own height or above in each
 * of the four columns beside it. A roof over the whole box, margin included, therefore covers every machine in it.
 *
 * <p>
 * Runs on the client thread, so its cost is bounded: one pass over the columns within {@link #RADIUS} of the bot, a
 * constant-time test per position, and at most {@link #MAX_WALKS} path searches.
 */
public final class SiteFinder {

    /** The blocks of the world as the finder sees them. */
    public interface BlockGrid {

        boolean isLoaded(int x, int z);

        boolean isAir(int x, int y, int z);

        /** Whether the block is a solid full cube without a tile entity. */
        boolean isFloor(int x, int y, int z);

        /** Whether rain can never fall on the position: no weather there, or a block that stops rain above it. */
        boolean isDry(int x, int y, int z);
    }

    /** Whether the bot can walk to a position. */
    public interface Walk {

        boolean reaches(Pos stand);
    }

    /** A place for a layout: its lowest corner in the world, and whether it is turned a quarter clockwise. */
    public static final class Site {

        public final int x, y, z;
        public final boolean turned;

        Site(int x, int y, int z, boolean turned) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.turned = turned;
        }
    }

    /** How far from the bot, east, west, north and south, a box may reach. */
    static final int RADIUS = 40;
    /** How far above and below the bot's feet the box's lowest layer may lie. */
    static final int LEVELS = 8;
    static final int MAX_WALKS = 4;
    /** Boxes this close to one the bot cannot walk to are most likely in the same closed-off place. */
    private static final int UNREACHABLE_RADIUS = 8;

    private SiteFinder() {}

    /**
     * The best place for a box width long and depth wide, either way round, or null when there is none.
     *
     * @param bot  where the bot's feet are
     * @param near places to be close to besides the bot, such as the storage and the fuel
     */
    public static Site find(BlockGrid grid, int width, int depth, int height, Pos bot, List<Pos> near, Walk walk) {
        int size = 2 * RADIUS + 1;
        int levels = 2 * LEVELS + 1;
        int[][] standable = columns(grid, bot, size, levels, height);
        int[][][] blocked = new int[levels][][];
        for (int level = 0; level < levels; level++) blocked[level] = blockedSums(standable, size, level);
        Site[] unreachable = new Site[MAX_WALKS];
        for (int attempt = 0; attempt < MAX_WALKS; attempt++) {
            Site best = null;
            double bestCost = Double.MAX_VALUE;
            for (int turn = 0; turn < (width == depth ? 1 : 2); turn++) {
                int sizeX = turn == 0 ? width : depth;
                int sizeZ = turn == 0 ? depth : width;
                for (int level = 0; level < levels; level++)
                    for (int x = 0; x + sizeX <= size; x++) for (int z = 0; z + sizeZ <= size; z++) {
                        int[][] sums = blocked[level];
                        if (sums[x + sizeX][z + sizeZ] - sums[x][z + sizeZ] - sums[x + sizeX][z] + sums[x][z] > 0)
                            continue;
                        int worldX = bot.x - RADIUS + x, worldY = bot.y - LEVELS + level, worldZ = bot.z - RADIUS + z;
                        if (isNear(unreachable, attempt, worldX, worldY, worldZ)) continue;
                        double centreX = worldX + sizeX / 2.0D, centreZ = worldZ + sizeZ / 2.0D;
                        double cost = distance(bot, centreX, worldY, centreZ);
                        for (Pos place : near) cost += distance(place, centreX, worldY, centreZ);
                        if (cost < bestCost) {
                            bestCost = cost;
                            best = new Site(worldX, worldY, worldZ, turn == 1);
                        }
                    }
            }
            // The corner is in the margin, which is clear floor all the way round.
            if (best == null || walk.reaches(new Pos(best.x, best.y, best.z))) return best;
            unreachable[attempt] = best;
        }
        return null;
    }

    /** For each column, a bit per level whose floor and clear height above it fit the box. */
    private static int[][] columns(BlockGrid grid, Pos bot, int size, int levels, int height) {
        int[][] standable = new int[size][size];
        int bottom = bot.y - LEVELS;
        for (int x = 0; x < size; x++) for (int z = 0; z < size; z++) {
            int worldX = bot.x - RADIUS + x, worldZ = bot.z - RADIUS + z;
            if (!grid.isLoaded(worldX, worldZ)) continue;
            int clear = 0;
            for (int y = bottom + levels + height - 2; y >= bottom - 1 && y >= 0; y--) {
                if (y <= 255 && grid.isAir(worldX, y, worldZ)) {
                    clear++;
                    continue;
                }
                int level = y + 1 - bottom;
                if (clear >= height && level < levels
                    && y <= 255
                    && grid.isFloor(worldX, y, worldZ)
                    && grid.isDry(worldX, y + height, worldZ)) standable[x][z] |= 1 << level;
                clear = 0;
            }
        }
        return standable;
    }

    /** Summed-area table of the columns that do not fit the level, so any rectangle is counted in constant time. */
    private static int[][] blockedSums(int[][] standable, int size, int level) {
        int[][] sums = new int[size + 1][size + 1];
        for (int x = 0; x < size; x++)
            for (int z = 0; z < size; z++) sums[x + 1][z + 1] = sums[x][z + 1] + sums[x + 1][z]
                - sums[x][z]
                + ((standable[x][z] & 1 << level) == 0 ? 1 : 0);
        return sums;
    }

    private static boolean isNear(Site[] sites, int count, int x, int y, int z) {
        for (int i = 0; i < count; i++)
            if (Math.abs(sites[i].x - x) <= UNREACHABLE_RADIUS && Math.abs(sites[i].z - z) <= UNREACHABLE_RADIUS
                && sites[i].y == y) return true;
        return false;
    }

    private static double distance(Pos from, double x, double y, double z) {
        double dx = from.x + 0.5D - x, dy = from.y - y, dz = from.z + 0.5D - z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
