package dev.storms.block;

import com.mojang.serialization.MapCodec;
import dev.storms.StormsConfig;
import dev.storms.client.ClientHooks;
import dev.storms.server.StormManager;
import dev.storms.sim.Radar;
import dev.storms.sim.TornadoState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A Doppler weather radar. Using it opens its screen, which shows the storms around it as a
 * meteorologist would see them. It also keeps watch on its own: while a tornado is within the
 * warning range it shows a red warning on its front and gives off a redstone signal, stronger the
 * closer the tornado is, to drive sirens, lamps or doors.
 */
public class WeatherRadarBlock extends HorizontalDirectionalBlock {
    public static final MapCodec<WeatherRadarBlock> CODEC = simpleCodec(WeatherRadarBlock::new);
    public static final IntegerProperty POWER = BlockStateProperties.POWER;
    public static final BooleanProperty WARNING = BooleanProperty.create("warning");

    /** Ticks between looks around: once a second. */
    private static final int TICK_INTERVAL = 20;

    public WeatherRadarBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWER, 0).setValue(WARNING, false));
    }

    @Override
    protected MapCodec<? extends WeatherRadarBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, POWER, WARNING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (level.isClientSide()) {
            ClientHooks.openRadar(pos);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        if (level instanceof ServerLevel server && !oldState.is(this)) {
            server.scheduleTick(pos, this, 1);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        level.scheduleTick(pos, this, TICK_INTERVAL);
        double x = pos.getX() + 0.5;
        double z = pos.getZ() + 0.5;
        TornadoState t = Radar.nearestTornado(StormManager.get(level).storms(), x, z);
        int power = t == null ? 0 : Radar.warningSignal(Math.hypot(t.x - x, t.z - z), StormsConfig.SERVER.radarWarningRange.get());
        if (power == state.getValue(POWER)) {
            return;
        }
        boolean warning = power > 0;
        if (warning && !state.getValue(WARNING)) {
            // The alert tone of a weather radio.
            level.playSound(null, pos, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 1.5F, 1.5F);
            level.playSound(null, pos, SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.BLOCKS, 1.5F, 1.0F);
        }
        level.setBlock(pos, state.setValue(POWER, power).setValue(WARNING, warning), Block.UPDATE_ALL);
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return state.getValue(POWER);
    }
}
