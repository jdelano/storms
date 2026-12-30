package dev.storms.block;

import com.mojang.serialization.MapCodec;
import dev.storms.registry.ModParticles;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * A meteorite: iron and nickel from space, dark and pitted, flecked with bright metal. Fresh
 * from its fall it's still glowing hot inside its fusion crust, its cracks pulsing red and orange,
 * too hot to stand on; it cools in a few minutes, at once with water against it. It smelts into
 * iron.
 */
public class MeteoriteBlock extends Block {
    public static final MapCodec<MeteoriteBlock> CODEC = simpleCodec(MeteoriteBlock::new);
    public static final BooleanProperty HOT = BooleanProperty.create("hot");

    public MeteoriteBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(HOT, false));
    }

    @Override
    public MapCodec<? extends MeteoriteBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HOT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState();
    }

    public static boolean hot(BlockState state) {
        return state.hasProperty(HOT) && state.getValue(HOT);
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (hot(state) && !entity.isSteppingCarefully() && entity instanceof LivingEntity && !entity.fireImmune()) {
            entity.hurt(level.damageSources().hotFloor(), 2.0F);
        }
        super.stepOn(level, pos, state, entity);
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return hot(state);
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        boolean wet = false;
        for (Direction d : Direction.values()) {
            if (level.getFluidState(pos.relative(d)).is(FluidTags.WATER)) {
                wet = true;
                break;
            }
        }
        if (wet || random.nextInt(level.isRainingAt(pos.above()) ? 4 : 14) == 0) {
            level.setBlock(pos, state.setValue(HOT, false), Block.UPDATE_ALL);
            if (wet) {
                level.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.8F, 0.8F + random.nextFloat() * 0.3F);
                level.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 8, 0.3, 0.2, 0.3, 0.03);
            }
        }
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!hot(state)) {
            return;
        }
        BlockPos above = pos.above();
        if (!level.getBlockState(above).isFaceSturdy(level, above, Direction.DOWN)) {
            if (random.nextInt(2) == 0) {
                level.addParticle(ParticleTypes.SMOKE, pos.getX() + random.nextDouble(), pos.getY() + 1.02, pos.getZ() + random.nextDouble(),
                    0.0, 0.04, 0.0);
            }
            if (random.nextInt(5) == 0) {
                level.addParticle(ModParticles.EMBER.get(), pos.getX() + random.nextDouble(), pos.getY() + 1.02, pos.getZ() + random.nextDouble(),
                    0.0, 0.06, 0.0);
            }
        }
        if (random.nextInt(40) == 0) {
            level.playLocalSound(pos, SoundEvents.LAVA_POP, SoundSource.BLOCKS, 0.3F, 0.8F + random.nextFloat() * 0.4F, false);
        }
    }
}
