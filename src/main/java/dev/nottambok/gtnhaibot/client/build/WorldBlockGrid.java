package dev.nottambok.gtnhaibot.client.build;

import net.minecraft.block.Block;
import net.minecraft.world.World;

/** The client's world as the site finder sees it. */
public final class WorldBlockGrid implements SiteFinder.BlockGrid {

    private final World world;

    public WorldBlockGrid(World world) {
        this.world = world;
    }

    @Override
    public boolean isLoaded(int x, int z) {
        return !world.getChunkFromBlockCoords(x, z)
            .isEmpty();
    }

    @Override
    public boolean isAir(int x, int y, int z) {
        return world.getBlock(x, y, z)
            .isAir(world, x, y, z);
    }

    @Override
    public boolean isFloor(int x, int y, int z) {
        Block block = world.getBlock(x, y, z);
        return block.isNormalCube() && !block.hasTileEntity(world.getBlockMetadata(x, y, z));
    }

    @Override
    public boolean isDry(int x, int y, int z) {
        // The precipitation height is one above the highest block that stops rain.
        return !hasWeather() || world.getPrecipitationHeight(x, z) - 1 > y;
    }

    /** Whether it can rain in the dimension. Biomes without rain count too, since a biome can change. */
    public boolean hasWeather() {
        return !world.provider.hasNoSky;
    }
}
