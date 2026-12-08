package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.entity.DebrisBlockEntity;
import dev.storms.physics.Noise;
import dev.storms.registry.ModTags;
import dev.storms.weather.ChunkWeather;
import dev.storms.sim.TornadoState;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;

/**
 * Wind damage to blocks.
 *
 * <p>Every block has a failure wind speed derived from what it is made of, loosely following the
 * damage indicators of the Enhanced Fujita scale:
 * <ul>
 *   <li>EF0 (29+ m/s): plants, crops, flowers, leaves stripped from trees, windows start to fail.</li>
 *   <li>EF1 (38+): glass and wool, doors and fences, roofing (exposed planks and slabs).</li>
 *   <li>EF2 (50+): trees snapped and uprooted (logs), walls of light frame structures.</li>
 *   <li>EF3 (61+): stone and brick walls with open corners, exposed soil.</li>
 *   <li>EF4 (74+): well-built masonry walls, ground scouring (grass stripped, soil removed).</li>
 *   <li>EF5 (90+): deepslate, concrete and metal; bare rock exposed.</li>
 * </ul>
 * For other blocks the threshold rises with hardness and blast resistance.
 *
 * <p>How much of a block faces the wind matters as much as its strength. A block with open air
 * on several sides (a roof edge, a chimney, a tree trunk) fails at a lower speed than a wall
 * section, which in turn fails long before a block of soil that only exposes its top face.
 * Damage therefore progresses realistically: roofs go first, then walls, then the ground itself.
 *
 * <p>Tearing a wooden block away wrenches the wood it was attached to: logs and planks next to it
 * may be twisted where they stand (see {@link Remnants#twistWoodAround}). So a tornado strips the
 * outer layers off a wooden house or a tree and leaves the wood under them twisted, unless its
 * core is strong enough to carry that away too.
 */
public final class TornadoDamage {
    private static final Map<BlockState, Float> THRESHOLDS = new IdentityHashMap<>();
    private static final float NEVER = Float.MAX_VALUE;
    /** The weakest wind (m/s) that damages anything: it flattens plants and crops. */
    public static final double LEAST_DAMAGING_WIND = 24.0;
    private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};

    private final double[] wind = new double[3];
    private final double[] axis = new double[2];

    /** Failure wind speed (m/s) for a block before exposure is taken into account. */
    public static float threshold(BlockState state, ServerLevel level, BlockPos pos) {
        Float cached = THRESHOLDS.get(state);
        if (cached != null) {
            return cached;
        }
        float value = computeThreshold(state, level, pos);
        THRESHOLDS.put(state, value);
        return value;
    }

    private static float computeThreshold(BlockState s, ServerLevel level, BlockPos pos) {
        if (s.isAir() || s.getBlock() instanceof LiquidBlock || s.is(ModTags.TORNADO_PROOF)) {
            return NEVER;
        }
        float hardness = s.getDestroySpeed(level, pos);
        if (hardness < 0) {
            return NEVER;
        }
        if (s.getCollisionShape(level, pos).isEmpty()) {
            return 24.0F + 6.0F * Math.min(hardness, 1.0F);
        }
        if (s.is(ModTags.TWISTED_WOOD)) {
            // The wood left standing after the outer layers were torn off is the best anchored:
            // only the core of an EF3 or stronger tornado sweeps it away.
            return 64.0F;
        }
        if (s.is(BlockTags.LEAVES)) {
            return 30.0F;
        }
        if (s.is(Tags.Blocks.GLASS_PANES) || s.is(Tags.Blocks.GLASS_BLOCKS)) {
            return 34.0F;
        }
        if (s.is(BlockTags.WOOL) || s.is(BlockTags.BEDS)) {
            return 37.0F;
        }
        if (s.is(BlockTags.DOORS) || s.is(BlockTags.TRAPDOORS) || s.is(BlockTags.FENCE_GATES)) {
            return 40.0F;
        }
        if (s.is(BlockTags.WOODEN_FENCES)) {
            return 42.0F;
        }
        if (s.is(BlockTags.PLANKS) || s.is(BlockTags.WOODEN_SLABS) || s.is(BlockTags.WOODEN_STAIRS)) {
            return 46.0F;
        }
        if (s.is(BlockTags.LOGS)) {
            return 54.0F;
        }
        float blast = Math.min(1200.0F, s.getBlock().getExplosionResistance());
        return (float) (30.0 + 19.0 * Math.sqrt(hardness) + 4.0 * Math.sqrt(blast));
    }

    /**
     * Multiplier on the failure speed from the block's exposure, or +∞ if it is completely
     * sheltered by solid neighbours.
     */
    static double exposureFactor(ServerLevel level, BlockPos pos) {
        boolean up = isOpen(level, pos.above());
        int sides = 0;
        for (Direction d : HORIZONTAL) {
            if (isOpen(level, pos.relative(d))) {
                sides++;
            }
        }
        if (sides == 0) {
            return up ? 1.6 : Double.POSITIVE_INFINITY;
        }
        return switch (sides) {
            case 1 -> up ? 1.12 : 1.25;
            case 2 -> up ? 1.0 : 1.1;
            default -> 0.92;
        };
    }

    private static boolean isOpen(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return s.isAir() || s.canBeReplaced() || s.getCollisionShape(level, pos).isEmpty();
    }

    /** Applies one tick of wind damage around a tornado. */
    public void tick(ServerLevel level, TornadoState t, StormManager manager) {
        StormsConfig.Server cfg = StormsConfig.SERVER;
        if (!cfg.blockDamage.get() || cfg.blockSamplesPerTick.get() <= 0) {
            return;
        }
        double translation = t.translationSpeed();
        double reach = t.vortex.radiusAboveThreshold(LEAST_DAMAGING_WIND, translation, 10.0);
        if (reach <= 0.5) {
            return;
        }
        RandomSource random = level.getRandom();
        double area = reach * reach / (28.0 * 28.0);
        int samples = (int) Math.min(4000, cfg.blockSamplesPerTick.get() * Noise.clamp(area, 0.25, 4.0));
        t.axisCenter(t.groundY + 4.0, axis);
        double cx = axis[0];
        double cz = axis[1];
        BlockPos.MutableBlockPos column = new BlockPos.MutableBlockPos();
        for (int i = 0; i < samples; i++) {
            double ang = random.nextDouble() * Math.PI * 2.0;
            double rr = reach * Math.sqrt(random.nextDouble());
            int x = (int) Math.floor(cx + Math.cos(ang) * rr);
            int z = (int) Math.floor(cz + Math.sin(ang) * rr);
            if (!LoadedChunks.has(level, x >> 4, z >> 4)) {
                continue;
            }
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            column.set(x, top, z);
            // Plants and snow sit on top of the motion-blocking surface.
            BlockState above = level.getBlockState(column);
            if (!above.isAir()) {
                tryDamage(level, t, column.immutable(), above, random, manager);
            }
            int depth = random.nextFloat() < 0.45F ? 1 + random.nextInt(12) : 1;
            column.set(x, top - depth, z);
            BlockState state = level.getBlockState(column);
            if (!state.isAir()) {
                tryDamage(level, t, column.immutable(), state, random, manager);
            }
        }
    }

    private void tryDamage(ServerLevel level, TornadoState t, BlockPos pos, BlockState state, RandomSource random,
                           StormManager manager) {
        float base = threshold(state, level, pos);
        if (base == NEVER || ChunkWeather.isShielded(level, pos)) {
            return;
        }
        double speed = windSpeedAt(t, pos);
        if (speed < base * 0.85) {
            return;
        }
        // Ground scouring: violent winds strip turf before they can tear soil away.
        if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.PODZOL) || state.is(Blocks.MYCELIUM)) {
            if (speed > 70.0 * (0.9 + 0.2 * random.nextDouble()) && isOpen(level, pos.above())) {
                level.setBlock(pos, Blocks.DIRT.defaultBlockState(), Block.UPDATE_ALL);
                return;
            }
        }
        double exposure = exposureFactor(level, pos);
        if (Double.isInfinite(exposure)) {
            return;
        }
        double needed = base * exposure * (0.88 + 0.24 * random.nextDouble());
        if (speed < needed) {
            return;
        }
        // Probability of failure in this instant rises quickly once the threshold is exceeded.
        double p = Noise.clamp((speed - needed) / (0.2 * needed) + 0.25, 0.0, 1.0);
        if (random.nextDouble() > p) {
            return;
        }
        remove(level, pos, state, random, manager);
    }

    private double windSpeedAt(TornadoState t, BlockPos pos) {
        double y = pos.getY() + 0.5;
        t.axisCenter(y, axis);
        double dx = pos.getX() + 0.5 - axis[0];
        double dz = pos.getZ() + 0.5 - axis[1];
        t.vortex.wind(dx, dz, Math.max(0.0, y - t.groundY), wind);
        double r = Math.sqrt(dx * dx + dz * dz);
        double rc4 = r / (4.0 * t.coreRadius);
        double carry = 1.0 / (1.0 + rc4 * rc4 * rc4 * rc4);
        double wx = wind[0] + t.vx * carry;
        double wz = wind[2] + t.vz * carry;
        return Math.sqrt(wx * wx + wind[1] * wind[1] + wz * wz);
    }

    private void remove(ServerLevel level, BlockPos pos, BlockState state, RandomSource random, StormManager manager) {
        StormsConfig.Server cfg = StormsConfig.SERVER;
        if (state.hasBlockEntity()) {
            if (cfg.damageBlockEntities.get()) {
                TornadoDrops.exempt(() -> tearAway(level, pos, state, random, manager));
            }
            return;
        }
        tearAway(level, pos, state, random, manager);
    }

    private void tearAway(ServerLevel level, BlockPos pos, BlockState state, RandomSource random, StormManager manager) {
        StormsConfig.Server cfg = StormsConfig.SERVER;
        boolean flimsy = state.getCollisionShape(level, pos).isEmpty() || state.is(BlockTags.LEAVES)
            || state.is(Tags.Blocks.GLASS_PANES) || state.is(Tags.Blocks.GLASS_BLOCKS) || state.is(BlockTags.FLOWERS);
        if (flimsy) {
            breakBlock(level, pos, state, false, random);
            return;
        }
        if (manager.canSpawnDebris()) {
            // Remove the block, then launch it with a fraction of the local wind plus a jolt upward.
            BlockState debrisState = state;
            if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)) {
                return;
            }
            Vec3 v = new Vec3(wind[0] * 0.012, 0.18 + random.nextDouble() * 0.2, wind[2] * 0.012);
            DebrisBlockEntity.launch(level, pos, debrisState, v);
            manager.onDebrisSpawned();
        } else {
            breakBlock(level, pos, state, random.nextDouble() < cfg.debrisDropChance.get(), random);
        }
        Remnants.twistWoodAround(level, pos, state, random);
    }

    /**
     * Like {@link ServerLevel#destroyBlock}, but shows the break effect for only some blocks: a
     * tornado can tear out hundreds of blocks a second, and the full effect for every one of them
     * would bury nearby clients in particles.
     */
    static void breakBlock(ServerLevel level, BlockPos pos, BlockState state, boolean drop, RandomSource random) {
        if (random.nextInt(3) == 0) {
            level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, pos, Block.getId(state));
        }
        if (drop) {
            BlockEntity blockEntity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
            Block.dropResources(state, level, pos, blockEntity);
        }
        FluidState fluid = level.getFluidState(pos);
        if (level.setBlock(pos, fluid.createLegacyBlock(), Block.UPDATE_ALL)) {
            level.gameEvent(GameEvent.BLOCK_DESTROY, pos, GameEvent.Context.of(state));
        }
    }
}
