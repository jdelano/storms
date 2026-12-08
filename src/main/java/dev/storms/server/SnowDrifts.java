package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.physics.Noise;
import dev.storms.sim.StormState;
import dev.storms.weather.ChunkWeather;
import dev.storms.weather.WeatherMode;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;

/**
 * Snow piling up under a blizzard and in a chunk a weather controller holds in a snowstorm.
 *
 * <p>Ordinary snowfall leaves one layer of snow (the gamerule maxSnowAccumulationHeight) and only
 * in cold places. A blizzard's heavy snow piles up deeper, in uneven drifts, wherever it passes:
 * it brings its own cold air. Only columns open to the sky get snow, and lit places (torches,
 * lanterns) stay clear, as they do in vanilla.
 */
public final class SnowDrifts {
    /** Columns sampled around each player per tick, at a blizzard's heaviest snow. */
    private static final int SAMPLES = 24;
    /** How far from a player snow piles up: snow further out is never seen, so it isn't worth placing. */
    private static final int REACH = 56;
    /** Snow rate, relative to the heaviest, below which no drifts form. */
    private static final double MIN_SNOW = 0.25;

    private SnowDrifts() {
    }

    /** Piles snow around the players under a blizzard. Call every tick. */
    public static void tick(ServerLevel level, StormState s) {
        int depth = StormsConfig.SERVER.blizzardSnowDepth.get();
        if (depth <= 0 || s.intensity < 0.2) {
            return;
        }
        RandomSource random = level.getRandom();
        int samples = Math.max(1, (int) Math.round(SAMPLES * s.intensity));
        for (ServerPlayer player : level.players()) {
            double dx = player.getX() - s.x;
            double dz = player.getZ() - s.z;
            if (dx * dx + dz * dz > (s.radius + REACH) * (s.radius + REACH)) {
                continue;
            }
            for (int i = 0; i < samples; i++) {
                int x = player.getBlockX() + random.nextInt(2 * REACH + 1) - REACH;
                int z = player.getBlockZ() + random.nextInt(2 * REACH + 1) - REACH;
                double snow = s.rainAt(x + 0.5, z + 0.5);
                if (snow < MIN_SNOW || random.nextDouble() > snow) {
                    continue;
                }
                WeatherMode mode = ChunkWeather.modeAt(level, new BlockPos(x, 0, z));
                if (mode == WeatherMode.CLEAR) {
                    continue;
                }
                snowOn(level, x, z, StormState.snowDriftLayers(s.seed, x, z, depth, Noise.smoothstep(MIN_SNOW, 0.85, snow)));
            }
        }
    }

    /**
     * Snows on a few columns of a chunk held in a snowstorm by its controller, and freezes still
     * water there. Called on each of the controller's ticks.
     */
    public static void tickControlledChunk(ServerLevel level, BlockPos controller, RandomSource random) {
        int depth = Math.max(1, StormsConfig.SERVER.blizzardSnowDepth.get());
        int minX = controller.getX() & ~15;
        int minZ = controller.getZ() & ~15;
        for (int i = 0; i < 10; i++) {
            int x = minX + random.nextInt(16);
            int z = minZ + random.nextInt(16);
            if (!freeze(level, x, z)) {
                snowOn(level, x, z, StormState.snowDriftLayers(controller.asLong(), x, z, depth, 1.0));
            }
        }
    }

    /** Adds one layer of snow on top of a column, if it is open to the sky and below {@code maxLayers}. */
    private static void snowOn(ServerLevel level, int x, int z, int maxLayers) {
        if (!LoadedChunks.has(level, x >> 4, z >> 4)) {
            return;
        }
        BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, new BlockPos(x, 0, z));
        if (!level.isInsideBuildHeight(top.getY()) || level.getBrightness(LightLayer.BLOCK, top) >= 10) {
            return;
        }
        BlockState state = level.getBlockState(top);
        if (state.is(Blocks.SNOW)) {
            int layers = state.getValue(SnowLayerBlock.LAYERS);
            if (layers < maxLayers) {
                BlockState deeper = state.setValue(SnowLayerBlock.LAYERS, layers + 1);
                Block.pushEntitiesUp(state, deeper, level, top);
                level.setBlockAndUpdate(top, deeper);
            }
            return;
        }
        if (!state.isAir() || level.getBlockState(top.below()).is(Blocks.SNOW)) {
            return;
        }
        BlockState snow = Blocks.SNOW.defaultBlockState();
        if (snow.canSurvive(level, top)) {
            level.setBlockAndUpdate(top, snow);
        }
    }

    /** Freezes still water open to the sky at a column, as a cold biome does. */
    private static boolean freeze(ServerLevel level, int x, int z) {
        BlockPos below = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, new BlockPos(x, 0, z)).below();
        if (!level.isInsideBuildHeight(below.getY()) || level.getBrightness(LightLayer.BLOCK, below) >= 10) {
            return false;
        }
        BlockState state = level.getBlockState(below);
        if (state.getBlock() instanceof LiquidBlock && level.getFluidState(below).is(Fluids.WATER)
            && level.getFluidState(below).isSource()) {
            level.setBlockAndUpdate(below, Blocks.ICE.defaultBlockState());
            return true;
        }
        return false;
    }
}
