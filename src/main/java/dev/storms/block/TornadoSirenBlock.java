package dev.storms.block;

import com.mojang.serialization.MapCodec;
import dev.storms.StormsConfig;
import dev.storms.registry.ModSounds;
import dev.storms.server.StormManager;
import dev.storms.sim.Radar;
import dev.storms.sim.TornadoState;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * An outdoor warning siren. It keeps its own watch, as a weather radar does, and while a tornado
 * is within range it wails, loud enough to be heard a long way off, and warns the players nearby
 * to take shelter. A redstone signal sounds it too, to test it or to wire it to something else.
 * Using it silences it, or arms it again.
 */
public class TornadoSirenBlock extends Block {
    public static final MapCodec<TornadoSirenBlock> CODEC = simpleCodec(TornadoSirenBlock::new);
    /** Wailing now: the drum spins and the beacon on top is lit. */
    public static final BooleanProperty SOUNDING = BooleanProperty.create("sounding");
    /** Sounds for tornadoes. A silenced siren sounds only for a redstone signal. */
    public static final BooleanProperty ARMED = BooleanProperty.create("armed");

    /** Ticks between looks around while quiet: once a second. */
    private static final int POLL_INTERVAL = 20;
    /** The length of one wail, the siren's sound: sixteen seconds, up, holding, and back down. */
    public static final int WAIL_TICKS = 320;
    /** The wail is heard 16 blocks away per unit of volume: 192 blocks. */
    public static final float VOLUME = 12.0F;

    private static final VoxelShape SHAPE = Shapes.or(
        Block.column(12.0, 0.0, 2.0),
        Block.column(4.0, 2.0, 5.0),
        Block.column(12.0, 5.0, 12.0),
        Block.column(10.0, 12.0, 14.0),
        Block.column(3.0, 14.0, 16.0));

    public TornadoSirenBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(SOUNDING, false).setValue(ARMED, true));
    }

    @Override
    protected MapCodec<? extends TornadoSirenBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(SOUNDING, ARMED);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        boolean armed = !state.getValue(ARMED);
        level.setBlock(pos, state.setValue(ARMED, armed), Block.UPDATE_ALL);
        level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4F, armed ? 0.7F : 0.55F);
        player.sendOverlayMessage(armed
            ? Component.translatable("storms.siren.armed", StormsConfig.SERVER.sirenRange.get())
            : Component.translatable("storms.siren.silenced"));
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        if (level instanceof ServerLevel server && !oldState.is(this)) {
            server.scheduleTick(pos, this, 1);
        }
    }

    /**
     * Once a second while quiet, and at the end of each wail while sounding: wails (again) if a
     * tornado is in range or the siren is powered, and falls quiet otherwise.
     */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        boolean tornado = state.getValue(ARMED) && tornadoInRange(level, pos);
        if (!tornado && !level.hasNeighborSignal(pos)) {
            if (state.getValue(SOUNDING)) {
                level.setBlock(pos, state.setValue(SOUNDING, false), Block.UPDATE_ALL);
            }
            level.scheduleTick(pos, this, POLL_INTERVAL);
            return;
        }
        level.playSound(null, pos, ModSounds.SIREN_WAIL.get(), SoundSource.BLOCKS, VOLUME, 1.0F);
        if (!state.getValue(SOUNDING)) {
            level.setBlock(pos, state.setValue(SOUNDING, true), Block.UPDATE_ALL);
            if (tornado) {
                warnPlayers(level, pos);
            }
        }
        level.scheduleTick(pos, this, WAIL_TICKS);
    }

    private static boolean tornadoInRange(ServerLevel level, BlockPos pos) {
        double x = pos.getX() + 0.5;
        double z = pos.getZ() + 0.5;
        TornadoState t = Radar.nearestTornado(StormManager.get(level).storms(), x, z);
        return t != null && Math.hypot(t.x - x, t.z - z) <= StormsConfig.SERVER.sirenRange.get();
    }

    /** Tells everyone in earshot why the siren is sounding. */
    private static void warnPlayers(ServerLevel level, BlockPos pos) {
        double reach = 16.0 * VOLUME;
        Component warning = Component.translatable("storms.siren.warning").withStyle(ChatFormatting.RED, ChatFormatting.BOLD);
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(pos.getCenter()) <= reach * reach) {
                player.sendOverlayMessage(warning);
            }
        }
    }
}
