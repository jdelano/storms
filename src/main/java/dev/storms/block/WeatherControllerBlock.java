package dev.storms.block;

import com.mojang.serialization.MapCodec;
import dev.storms.StormsConfig;
import dev.storms.menu.WeatherControllerMenu;
import dev.storms.physics.EnhancedFujita;
import dev.storms.server.SnowDrifts;
import dev.storms.server.StormManager;
import dev.storms.server.TornadoDamage;
import dev.storms.sim.StormLifecycle;
import dev.storms.weather.ChunkWeather;
import dev.storms.weather.WeatherMode;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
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
 * Sets the weather in the chunk it stands in. Using it opens a screen to pick natural weather,
 * clear skies, rain or a thunderstorm, or to call a tornado to watch from a safe distance.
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
    /** How far from the controller a tornado it calls touches down, in blocks. */
    public static final double TORNADO_DISTANCE = 180.0;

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

    /** Opens the controller's screen, where the weather is picked (nothing changes by accident). */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (!level.isClientSide()) {
            player.openMenu(new SimpleMenuProvider(
                (id, inventory, p) -> new WeatherControllerMenu(id, inventory, ContainerLevelAccess.create(level, pos), pos),
                Component.translatable("container.storms.weather_controller")), pos);
        }
        return InteractionResult.SUCCESS;
    }

    /** Sets the controller at {@code pos} to a weather, as chosen on its screen. */
    public static void setMode(ServerLevel level, BlockPos pos, WeatherMode mode, ServerPlayer player) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof WeatherControllerBlock) || state.getValue(MODE) == mode) {
            return;
        }
        level.setBlock(pos, state.setValue(MODE, mode), Block.UPDATE_ALL);
        if (mode == WeatherMode.OFF) {
            level.playSound(null, pos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.8F, 1.2F);
        } else {
            level.playSound(null, pos, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.8F, 0.8F + 0.2F * mode.ordinal());
        }
        player.sendOverlayMessage(Component.translatable("storms.controller.mode",
            Component.translatable("storms.controller.mode." + mode.getSerializedName())));
    }

    /**
     * How far from the controller a called tornado of this rating touches down: at least
     * {@link #TORNADO_DISTANCE} blocks, and for the biggest ones twice as far as their damaging
     * winds could ever reach, so the controller stays well clear as the tornado passes by.
     */
    public static double touchdownDistance(EnhancedFujita rating, double sizeMultiplier) {
        double reach = StormLifecycle.maxGroundReach(rating, sizeMultiplier, TornadoDamage.LEAST_DAMAGING_WIND);
        return Math.max(TORNADO_DISTANCE, Math.ceil(2.0 * reach / 10.0) * 10.0);
    }

    /**
     * Calls a tornado of the given rating for the player to watch. It touches down
     * {@link #touchdownDistance} blocks from the controller and travels across, never toward it,
     * so it passes by.
     */
    public static void callTornado(ServerLevel level, BlockPos pos, ServerPlayer player, EnhancedFujita rating) {
        StormsConfig.Server cfg = StormsConfig.SERVER;
        if (!cfg.controllerTornadoes.get()) {
            player.sendOverlayMessage(Component.translatable("storms.controller.tornado.disabled"));
            return;
        }
        if (rating.ordinal() > cfg.controllerMaxEF.get()) {
            player.sendOverlayMessage(Component.translatable("storms.controller.tornado.too_strong",
                EnhancedFujita.values()[cfg.controllerMaxEF.get()].name()));
            return;
        }
        if (!StormManager.supportsStorms(level)) {
            player.sendOverlayMessage(Component.translatable("storms.command.not_here"));
            return;
        }
        StormManager manager = StormManager.get(level);
        if (manager.storms().size() >= cfg.maxStormsPerDimension.get()) {
            player.sendOverlayMessage(Component.translatable("storms.controller.tornado.busy"));
            return;
        }
        RandomSource random = level.getRandom();
        double distance = touchdownDistance(rating, cfg.sizeMultiplier.get());
        double angle = random.nextDouble() * Math.PI * 2.0;
        double x = pos.getX() + 0.5 + Math.cos(angle) * distance;
        double z = pos.getZ() + 0.5 + Math.sin(angle) * distance;
        double heading = angle + (random.nextBoolean() ? 0.5 : -0.5) * Math.PI + (random.nextDouble() - 0.5) * 0.2;
        manager.createTornado(x, z, heading, rating);
        level.playSound(null, pos, SoundEvents.TRIDENT_THUNDER.value(), SoundSource.BLOCKS, 1.0F, 0.7F);
        player.sendSystemMessage(Component.translatable("storms.controller.tornado.called", rating.name(), (int) distance,
            Component.translatable("storms.compass." + StormManager.compass(x - pos.getX(), z - pos.getZ()))));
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
            if (holds && mode == WeatherMode.SNOW) {
                SnowDrifts.tickControlledChunk(level, pos, random);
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
            case SNOW -> {
                for (int i = 0; i < 3; i++) {
                    level.addParticle(ParticleTypes.SNOWFLAKE, x + (random.nextDouble() - 0.5) * 1.0, y + 0.4 + random.nextDouble() * 0.6,
                        z + (random.nextDouble() - 0.5) * 1.0, (random.nextDouble() - 0.5) * 0.05, -0.04, (random.nextDouble() - 0.5) * 0.05);
                }
            }
            default -> {
            }
        }
    }
}
