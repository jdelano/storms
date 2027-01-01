package dev.storms.world;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The ground under the water, for working out how water moves over it: the top of the highest
 * solid block in a column, looking down through water and what grows or floats in it, and past
 * leaves (water runs in under a tree's canopy). The same on the server and the client.
 */
public final class Seabed {
    private Seabed() {
    }

    /**
     * The top of the ground in a column, or NaN where the world there isn't loaded. A tree is no
     * wall to the water: it runs on between the trunks (and knocks them down), so a tree's logs
     * and leaves are looked through to the ground under them.
     */
    public static double floor(Level level, int x, int z) {
        if (!level.hasChunk(x >> 4, z >> 4)) {
            return Double.NaN;
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        int min = level.getMinY();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        p.set(x, y - 1, z);
        boolean tree = false;
        if (level.getBlockState(p).is(BlockTags.LOGS)) {
            tree = level.getBlockState(p.set(x, y, z)).is(BlockTags.LEAVES) || level.getBlockState(p.set(x, y + 1, z)).is(BlockTags.LEAVES);
        }
        while (y > min) {
            p.set(x, y - 1, z);
            BlockState state = level.getBlockState(p);
            boolean passable = state.isAir() || state.is(BlockTags.LEAVES) || tree && state.is(BlockTags.LOGS)
                || !state.getFluidState().isEmpty() && state.getCollisionShape(level, p).isEmpty();
            if (!passable) {
                break;
            }
            y--;
        }
        return y;
    }
}
