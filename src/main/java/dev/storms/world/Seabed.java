package dev.storms.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The ground under the water, for working out how water moves over it: the top of the highest
 * solid block in a column, looking down through water and what grows or floats in it, and past
 * leaves (water runs in under a tree's canopy). The same on the server and the client.
 */
public final class Seabed {
    /** Where the world there isn't loaded: taken as open sea this deep. */
    private static final int UNKNOWN_DEPTH = 20;

    private Seabed() {
    }

    public static double floor(Level level, int x, int z) {
        if (!level.hasChunk(x >> 4, z >> 4)) {
            return level.getSeaLevel() - UNKNOWN_DEPTH;
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        int min = level.getMinY();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        while (y > min) {
            p.set(x, y - 1, z);
            BlockState state = level.getBlockState(p);
            boolean passable = state.isAir() || !state.getFluidState().isEmpty() && state.getCollisionShape(level, p).isEmpty();
            if (!passable) {
                break;
            }
            y--;
        }
        return y;
    }
}
