package dev.storms.block;

import com.mojang.serialization.MapCodec;
import dev.storms.StormsConfig;
import dev.storms.weather.ChunkWeather;
import dev.storms.weather.WeatherMode;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Sets the weather in the chunk it stands in. Using it cycles through natural weather, clear
 * skies, rain and a thunderstorm (sneak to go backwards).
 *
 * <ul>
 *   <li>Clear skies keep rain out of the chunk even in a world-wide storm, and (unless the server
 *       turns it off) shield the chunk from tornado damage, hail and storm lightning.</li>
 *   <li>Rain makes it rain in the chunk even when the rest of the world is dry.</li>
 *   <li>A thunderstorm brings rain and, now and then, lightning. Lightning rods in or near the
 *       chunk attract it.</li>
 * </ul>
 * Only one controller runs a chunk: switching one on switches off any other in the same chunk.
 */
public class WeatherControllerBlock extends Block {
    public static final MapCodec<WeatherControllerBlock> CODEC = simpleCodec(WeatherControllerBlock::new);
    public static final EnumProperty<WeatherMode> MODE = EnumProperty.create("mode", WeatherMode.class);

    /** Ticks between checks that the controller still holds its chunk (and chances of lightning). */
    private static final int TICK_INTERVAL = 40;
    /** A thunderstorm strikes on average once every this many checks, about every 12 seconds. */
    private static final int LIGHTNING_ODDS = 6;
    /** How far from the chunk's centre a lightning rod can draw the controller's lightning. */
    private static final int ROD_RANGE = 24;

    public WeatherControllerBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(MODE, WeatherMode.OFF));
    }

    @Override
    protected MapCodec<? extends WeatherControllerBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(MODE);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        WeatherMode current = state.getValue(MODE);
        WeatherMode mode = player.isSecondaryUseActive() ? current.previous() : current.next();
        if (!level.isClientSide()) {
            level.setBlock(pos, state.setValue(MODE, mode), Block.UPDATE_ALL);
            if (mode == WeatherMode.OFF) {
                level.playSound(null, pos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.8F, 1.2F);
            } else {
                level.playSound(null, pos, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.8F, 0.8F + 0.2F * mode.ordinal());
            }
            player.sendOverlayMessage(Component.translatable("storms.controller.mode",
                Component.translatable("storms.controller.mode." + mode.getSerializedName())));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        if (!(level instanceof ServerLevel server)) {
            return;
        }
        boolean placed = !oldState.is(this);
        if (placed) {
            server.scheduleTick(pos, this, TICK_INTERVAL);
        }
        if (placed || oldState.getValue(MODE) != state.getValue(MODE)) {
            ChunkWeather.claim(server, pos, state.getValue(MODE));
        }
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        ChunkWeather.release(level, pos);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        WeatherMode mode = state.getValue(MODE);
        if (mode != WeatherMode.OFF) {
            ChunkWeather held = ChunkWeather.stored(level, pos);
            boolean holds = held != null && held.source().equals(pos) && held.mode() == mode;
            if (!holds && (held == null || held.source().equals(pos) || !isActive(level, held.source()))) {
                // The chunk lost its weather (or holds stale weather from a vanished controller).
                ChunkWeather.claim(level, pos, mode);
                holds = true;
            }
            if (holds && mode == WeatherMode.THUNDER && StormsConfig.SERVER.controllerLightning.get()
                && random.nextInt(LIGHTNING_ODDS) == 0) {
                strike(level, pos, random);
            }
        }
        level.scheduleTick(pos, this, TICK_INTERVAL);
    }

    private static boolean isActive(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof WeatherControllerBlock && state.getValue(MODE) != WeatherMode.OFF;
    }

    /** Lightning somewhere in the chunk, or on a lightning rod near it. */
    private static void strike(ServerLevel level, BlockPos controller, RandomSource random) {
        ChunkPos chunk = ChunkPos.containing(controller);
        BlockPos center = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, chunk.getMiddleBlockPosition(0));
        Optional<BlockPos> rod = level.getPoiManager().findClosest(
            p -> p.is(PoiTypes.LIGHTNING_ROD),
            rodPos -> rodPos.getY() == level.getHeight(Heightmap.Types.WORLD_SURFACE, rodPos.getX(), rodPos.getZ()) - 1,
            center, ROD_RANGE, PoiManager.Occupancy.ANY);
        BlockPos target = rod.map(BlockPos::above).orElseGet(() -> level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING,
            new BlockPos(chunk.getMinBlockX() + random.nextInt(16), 0, chunk.getMinBlockZ() + random.nextInt(16))));
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.EVENT);
        if (bolt != null) {
            bolt.snapTo(Vec3.atBottomCenterOf(target));
            bolt.setVisualOnly(!StormsConfig.SERVER.lightningFire.get());
            level.addFreshEntity(bolt);
        }
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        double x = pos.getX() + 0.5;
        double y = pos.getY() + 1.05;
        double z = pos.getZ() + 0.5;
        switch (state.getValue(MODE)) {
            case CLEAR -> {
                if (random.nextInt(3) == 0) {
                    level.addParticle(ParticleTypes.END_ROD, x + (random.nextDouble() - 0.5) * 0.6, y,
                        z + (random.nextDouble() - 0.5) * 0.6, 0.0, 0.04, 0.0);
                }
            }
            case RAIN -> {
                for (int i = 0; i < 2; i++) {
                    level.addParticle(ParticleTypes.FALLING_WATER, x + (random.nextDouble() - 0.5) * 0.9, y + 0.6 + random.nextDouble() * 0.4,
                        z + (random.nextDouble() - 0.5) * 0.9, 0.0, 0.0, 0.0);
                }
            }
            case THUNDER -> {
                level.addParticle(ParticleTypes.FALLING_WATER, x + (random.nextDouble() - 0.5) * 0.9, y + 0.6 + random.nextDouble() * 0.4,
                    z + (random.nextDouble() - 0.5) * 0.9, 0.0, 0.0, 0.0);
                for (int i = 0; i < 2; i++) {
                    level.addParticle(ParticleTypes.ELECTRIC_SPARK, x + (random.nextDouble() - 0.5) * 1.1, pos.getY() + random.nextDouble(),
                        z + (random.nextDouble() - 0.5) * 1.1, (random.nextDouble() - 0.5) * 0.2, 0.05, (random.nextDouble() - 0.5) * 0.2);
                }
            }
            default -> {
            }
        }
    }
}
