package dev.storms.client.render;

import java.util.HashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * A smooth surface over the land that no block pokes through: each block corner takes the height
 * of the highest of the four columns around it, interpolated across each block. Trees are seen
 * through, to the ground under them. Heights are kept until {@link #clear}.
 */
final class Drape {
    private final HashMap<Long, Integer> tops = new HashMap<>();
    private final HashMap<Long, Integer> corners = new HashMap<>();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    void clear() {
        tops.clear();
        corners.clear();
    }

    /** The top of the ground at a column (first air above it), under any trees and plants. */
    int top(ClientLevel level, int x, int z) {
        long key = ((long) x << 32) ^ (z & 0xFFFFFFFFL);
        Integer cached = tops.get(key);
        if (cached != null) {
            return cached;
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        for (int k = 0; k < 16 && y > level.getMinY() + 1; k++) {
            pos.set(x, y - 1, z);
            var st = level.getBlockState(pos);
            if (st.is(BlockTags.LOGS) || st.is(BlockTags.LEAVES) || st.is(dev.storms.registry.ModBlocks.CHARRED_LOG.get())) {
                y--;
            } else {
                break;
            }
        }
        tops.put(key, y);
        return y;
    }

    private int corner(ClientLevel level, int x, int z) {
        long key = ((long) x << 32) ^ (z & 0xFFFFFFFFL);
        Integer cached = corners.get(key);
        if (cached != null) {
            return cached;
        }
        int h = Math.max(Math.max(top(level, x - 1, z - 1), top(level, x, z - 1)), Math.max(top(level, x - 1, z), top(level, x, z)));
        corners.put(key, h);
        return h;
    }

    double height(ClientLevel level, double x, double z) {
        int ix = (int) Math.floor(x);
        int iz = (int) Math.floor(z);
        double fx = x - ix;
        double fz = z - iz;
        double a = corner(level, ix, iz);
        double b = corner(level, ix + 1, iz);
        double c = corner(level, ix, iz + 1);
        double d = corner(level, ix + 1, iz + 1);
        double top = a + (b - a) * fx;
        double bottom = c + (d - c) * fx;
        return top + (bottom - top) * fz;
    }
}
