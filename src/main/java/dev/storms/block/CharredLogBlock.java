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
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * What a firestorm leaves of a tree trunk. Fresh from the fire it smoulders: embers glow and
 * breathe in the cracks of the charcoal, smoke and the odd spark rise from it, and it burns
 * anything that stands on it, as magma does (unless it treads carefully). Over several minutes
 * it cools to plain black charcoal, at once if water reaches it and sooner in the rain.
 */
public class CharredLogBlock extends RotatedPillarBlock {
    public static final MapCodec<CharredLogBlock> CODEC = simpleCodec(CharredLogBlock::new);
    public static final BooleanProperty SMOULDERING = BooleanProperty.create("smouldering");

    public CharredLogBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(AXIS, Direction.Axis.Y).setValue(SMOULDERING, false));
    }

    @Override
    public MapCodec<? extends CharredLogBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(SMOULDERING);
    }

    /** Placed by hand, it's cold charcoal. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        return state == null ? null : state.setValue(SMOULDERING, false);
    }

    public static boolean smouldering(BlockState state) {
        return state.hasProperty(SMOULDERING) && state.getValue(SMOULDERING);
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (smouldering(state) && !entity.isSteppingCarefully() && entity instanceof LivingEntity && !entity.fireImmune()) {
            entity.hurt(level.damageSources().hotFloor(), 1.0F);
        }
        super.stepOn(level, pos, state, entity);
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return smouldering(state);
    }

    /** Cooling: slowly in the dry, faster in the rain, at once with water against it. */
    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        boolean wet = false;
        for (Direction d : Direction.values()) {
            if (level.getFluidState(pos.relative(d)).is(FluidTags.WATER)) {
                wet = true;
                break;
            }
        }
        boolean rain = level.isRainingAt(pos.above());
        if (wet || random.nextInt(rain ? 2 : 9) == 0) {
            level.setBlock(pos, state.setValue(SMOULDERING, false), Block.UPDATE_ALL);
            if (wet || rain) {
                level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.4F, 1.6F + random.nextFloat() * 0.4F);
                level.sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 6, 0.3, 0.1, 0.3, 0.02);
            }
        }
    }

    /** Smoke and sparks rising, and now and then a crackle. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!smouldering(state)) {
            return;
        }
        BlockPos above = pos.above();
        boolean open = !level.getBlockState(above).isFaceSturdy(level, above, Direction.DOWN);
        if (open && random.nextInt(3) == 0) {
            level.addParticle(ParticleTypes.SMOKE, pos.getX() + random.nextDouble(), pos.getY() + 1.02, pos.getZ() + random.nextDouble(),
                0.0, 0.03 + random.nextDouble() * 0.03, 0.0);
        }
        if (random.nextInt(6) == 0) {
            Direction d = Direction.getRandom(random);
            if (!level.getBlockState(pos.relative(d)).isSolidRender()) {
                double x = pos.getX() + 0.5 + d.getStepX() * 0.52 + (d.getStepX() == 0 ? random.nextDouble() - 0.5 : 0.0);
                double y = pos.getY() + 0.5 + d.getStepY() * 0.52 + (d.getStepY() == 0 ? random.nextDouble() - 0.5 : 0.0);
                double z = pos.getZ() + 0.5 + d.getStepZ() * 0.52 + (d.getStepZ() == 0 ? random.nextDouble() - 0.5 : 0.0);
                level.addParticle(ModParticles.EMBER.get(), x, y, z, (random.nextDouble() - 0.5) * 0.02, 0.04 + random.nextDouble() * 0.04,
                    (random.nextDouble() - 0.5) * 0.02);
            }
        }
        if (open && random.nextInt(8) == 0) {
            level.addParticle(ModParticles.ASH.get(), pos.getX() + random.nextDouble(), pos.getY() + 1.05, pos.getZ() + random.nextDouble(),
                0.0, 0.05, 0.0);
        }
        if (random.nextInt(60) == 0) {
            level.playLocalSound(pos, SoundEvents.CAMPFIRE_CRACKLE, SoundSource.BLOCKS, 0.4F + random.nextFloat() * 0.3F,
                0.7F + random.nextFloat() * 0.4F, false);
        }
    }

    /** It's charcoal already: it doesn't catch fire. */
    @Override
    public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return 0;
    }

    @Override
    public int getFireSpreadSpeed(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return 0;
    }

    /** A log, keeping which way it lay, left smouldering by the fire. */
    public static BlockState from(BlockState log, BlockState charred) {
        BlockState s = charred.setValue(SMOULDERING, true);
        if (log.hasProperty(BlockStateProperties.AXIS)) {
            s = s.setValue(AXIS, log.getValue(BlockStateProperties.AXIS));
        }
        return s;
    }
}
