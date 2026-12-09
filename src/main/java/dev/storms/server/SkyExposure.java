package dev.storms.server;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * How open to the sky a spot is, 0..1, for the wind: 1 under the open sky (leaves don't count as
 * cover), less the further the air has to wind its way in, and 0 where no open-air path reaches
 * the sky within {@link #REACH} blocks, such as a mineshaft or a sealed cellar. The path follows
 * blocks a player could walk or climb through: air, plants, open doors and gates, ladders.
 *
 * <p>Results are cached per spot for a couple of seconds, since both the server and each client
 * ask for the same entities every tick.
 */
public final class SkyExposure {
    /** Longest path, in blocks, along which the wind still reaches in from the open sky. */
    public static final int REACH = 8;
    /** Most blocks a single search looks at, to bound the cost in a large cave. */
    private static final int MAX_VISITED = 1200;
    private static final int CACHE_TICKS = 40;
    private static final int CACHE_LIMIT = 4096;

    private static final Map<Level, Long2LongOpenHashMap> CACHE = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<Search> SEARCH = ThreadLocal.withInitial(Search::new);

    private static final class Search {
        final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        final LongOpenHashSet seen = new LongOpenHashSet();
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    }

    private SkyExposure() {
    }

    /** Exposure at the entity's head. */
    public static double of(Entity e) {
        double head = e.getY() + Math.max(0.3, e.getBbHeight() - 0.2);
        return at(e.level(), e.getBlockX(), (int) Math.floor(head), e.getBlockZ());
    }

    /** Exposure of the block at (x, y, z). */
    public static double at(Level level, int x, int y, int z) {
        if (openToSky(level, x, y, z)) {
            return 1.0;
        }
        long key = BlockPos.asLong(x, y, z);
        long now = level.getGameTime();
        Long2LongOpenHashMap cache = CACHE.computeIfAbsent(level, l -> new Long2LongOpenHashMap());
        synchronized (cache) {
            long entry = cache.getOrDefault(key, -1L);
            if (entry >= 0 && (entry >>> 8) > now) {
                return (entry & 0xFF) / 255.0;
            }
        }
        int steps = stepsToSky(level, x, y, z);
        double exposure = exposureForSteps(steps);
        synchronized (cache) {
            if (cache.size() >= CACHE_LIMIT) {
                cache.long2LongEntrySet().removeIf(en -> (en.getLongValue() >>> 8) <= now);
                if (cache.size() >= CACHE_LIMIT) {
                    cache.clear();
                }
            }
            cache.put(key, ((now + CACHE_TICKS) << 8) | Math.round(exposure * 255.0));
        }
        return exposure;
    }

    /** Exposure for a path of the given length to the open sky, or none (negative). */
    static double exposureForSteps(int steps) {
        if (steps < 0) {
            return 0.0;
        }
        double f = 1.0 - steps / (REACH + 1.0);
        return f * f;
    }

    /** Whether nothing that blocks movement (leaves aside) lies above the block. */
    private static boolean openToSky(Level level, int x, int y, int z) {
        return y >= level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
    }

    /** Length of the shortest open path from the block to one under the open sky, or -1. */
    private static int stepsToSky(Level level, int x, int y, int z) {
        Search s = SEARCH.get();
        s.queue.clear();
        s.seen.clear();
        long start = BlockPos.asLong(x, y, z);
        s.queue.enqueue(start);
        s.seen.add(start);
        int depth = 0;
        while (!s.queue.isEmpty() && depth < REACH) {
            depth++;
            for (int n = s.queue.size(); n > 0; n--) {
                long p = s.queue.dequeueLong();
                int px = BlockPos.getX(p);
                int py = BlockPos.getY(p);
                int pz = BlockPos.getZ(p);
                for (int dir = 0; dir < 6; dir++) {
                    int nx = px + (dir == 0 ? 1 : dir == 1 ? -1 : 0);
                    int ny = py + (dir == 2 ? 1 : dir == 3 ? -1 : 0);
                    int nz = pz + (dir == 4 ? 1 : dir == 5 ? -1 : 0);
                    long q = BlockPos.asLong(nx, ny, nz);
                    if (!s.seen.add(q) || !passable(level, s.pos.set(nx, ny, nz))) {
                        continue;
                    }
                    if (openToSky(level, nx, ny, nz)) {
                        return depth;
                    }
                    s.queue.enqueue(q);
                }
            }
            if (s.seen.size() > MAX_VISITED) {
                break;
            }
        }
        return -1;
    }

    /** Whether air can flow through the block: nothing to bump into, or an open door, gate or ladder. */
    private static boolean passable(Level level, BlockPos pos) {
        if (!level.isLoaded(pos) || level.isOutsideBuildHeight(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return true;
        }
        if (!state.getFluidState().isEmpty()) {
            return false;
        }
        if (state.getCollisionShape(level, pos).isEmpty()) {
            return true;
        }
        return state.getValueOrElse(BlockStateProperties.OPEN, false) || state.is(BlockTags.CLIMBABLE);
    }
}
