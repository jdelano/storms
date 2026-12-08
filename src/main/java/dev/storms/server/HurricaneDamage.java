package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.physics.Noise;
import dev.storms.sim.StormState;
import dev.storms.weather.ChunkWeather;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.Tags;

/**
 * What a hurricane's wind does to the world around players: it strips the leaves off trees,
 * flattens tall grass and flowers and breaks windows. It leaves crops, buildings and anything
 * sturdier alone: a hurricane covers far too much ground for tornado-style damage to be any fun,
 * and real hurricanes do most of their damage with water, not wind.
 *
 * <p>The same failure speeds and exposure rules as {@link TornadoDamage} decide what breaks, so the
 * eyewall of a strong hurricane does the most damage and a tropical storm barely any.
 */
final class HurricaneDamage {
    /** Columns examined around each player each tick. */
    private static final int SAMPLES = 12;
    /** How far from a player, in blocks, the wind is let loose on blocks. */
    private static final double REACH = 48.0;
    /** The sturdiest block a hurricane can break: glass (34 m/s before exposure). */
    private static final float STURDIEST = 34.0F;

    private final double[] wind = new double[3];

    private HurricaneDamage() {
    }

    private static final HurricaneDamage INSTANCE = new HurricaneDamage();

    static void tick(ServerLevel level, StormState s) {
        if (!StormsConfig.SERVER.hurricaneDamage.get() || s.hurricaneWind() < 24.0) {
            return;
        }
        INSTANCE.damageAroundPlayers(level, s);
    }

    private void damageAroundPlayers(ServerLevel level, StormState s) {
        RandomSource random = level.getRandom();
        BlockPos.MutableBlockPos column = new BlockPos.MutableBlockPos();
        for (ServerPlayer player : level.players()) {
            double dx = player.getX() - s.x;
            double dz = player.getZ() - s.z;
            if (dx * dx + dz * dz > (s.radius + REACH) * (s.radius + REACH)) {
                continue;
            }
            for (int i = 0; i < SAMPLES; i++) {
                int x = (int) Math.floor(player.getX() + (random.nextDouble() * 2.0 - 1.0) * REACH);
                int z = (int) Math.floor(player.getZ() + (random.nextDouble() * 2.0 - 1.0) * REACH);
                if (!LoadedChunks.has(level, x >> 4, z >> 4)) {
                    continue;
                }
                // Leaves and windows can be well below the top of the column: try a few heights.
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                column.set(x, top, z);
                tryDamage(level, s, column.immutable(), random);
                column.set(x, top - 1 - random.nextInt(random.nextFloat() < 0.5F ? 3 : 10), z);
                tryDamage(level, s, column.immutable(), random);
            }
        }
    }

    private void tryDamage(ServerLevel level, StormState s, BlockPos pos, RandomSource random) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || !breakable(state, level, pos) || ChunkWeather.isShielded(level, pos)) {
            return;
        }
        float base = TornadoDamage.threshold(state, level, pos);
        if (base > STURDIEST) {
            return;
        }
        s.stormWind(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, wind);
        double speed = Math.sqrt(wind[0] * wind[0] + wind[2] * wind[2]);
        if (speed < base * 0.85) {
            return;
        }
        double exposure = TornadoDamage.exposureFactor(level, pos);
        if (Double.isInfinite(exposure)) {
            return;
        }
        double needed = base * exposure * (0.88 + 0.24 * random.nextDouble());
        if (speed < needed) {
            return;
        }
        // Wind that only just exceeds the failure speed takes a while to do its work.
        double p = Noise.clamp((speed - needed) / (0.25 * needed) + 0.1, 0.0, 1.0);
        if (random.nextDouble() > p) {
            return;
        }
        TornadoDamage.breakBlock(level, pos, state, false, random);
    }

    /** Trees' leaves, plants other than crops, and glass; nothing with a block entity. */
    private static boolean breakable(BlockState state, ServerLevel level, BlockPos pos) {
        if (state.hasBlockEntity() || state.is(BlockTags.CROPS) || state.is(BlockTags.SAPLINGS)) {
            return false;
        }
        if (state.is(BlockTags.LEAVES)) {
            // Trees, not the leaves someone has put on their build.
            return !state.hasProperty(LeavesBlock.PERSISTENT) || !state.getValue(LeavesBlock.PERSISTENT);
        }
        return state.is(Tags.Blocks.GLASS_PANES) || state.is(Tags.Blocks.GLASS_BLOCKS)
            || (state.getCollisionShape(level, pos).isEmpty() && state.getFluidState().isEmpty()
                && (state.is(BlockTags.REPLACEABLE_BY_TREES) || state.is(BlockTags.FLOWERS)));
    }
}
