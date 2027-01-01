package dev.storms.devtest;

import com.mojang.logging.LogUtils;
import dev.storms.Storms;
import dev.storms.StormsConfig;
import dev.storms.block.WeatherControllerBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import dev.storms.client.screen.WeatherRadarScreen;
import dev.storms.block.WeatherRadarBlock;
import dev.storms.client.ClientStormManager;
import dev.storms.client.StormEffects;
import dev.storms.client.render.ShaderCompat;
import dev.storms.client.screen.WeatherControllerScreen;
import dev.storms.weather.CalledStorm;
import dev.storms.entity.ChargedEnderMan;
import dev.storms.mixin.CreeperAccessor;
import dev.storms.physics.EnhancedFujita;
import dev.storms.registry.ModBlocks;
import dev.storms.registry.ModEntities;
import dev.storms.registry.ModItems;
import dev.storms.server.Remnants;
import dev.storms.server.SkyExposure;
import dev.storms.server.StormManager;
import dev.storms.server.TornadoAlerts;
import dev.storms.sim.StormPhase;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoState;
import dev.storms.weather.ChunkWeather;
import dev.storms.weather.LocalPrecipitation;
import dev.storms.weather.WeatherMode;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.item.Item;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

/**
 * Automated in-game check, run with {@code ./gradlew runAutotest}: creates a fresh world, spawns
 * a tornado, flies the camera around it taking screenshots, logs the simulation's state and
 * performance, then quits. Inert unless {@code -Dstorms.autotest=true}.
 */
@EventBusSubscriber(modid = Storms.MODID, value = Dist.CLIENT)
public final class AutoTest {
    private static final Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("storms.autotest");
    private static final String WORLD = "storms_autotest";

    private static boolean worldRequested;
    private static int menuTicks;
    private static int tick;
    private static int stepTick;
    private static int stepIndex = -1;
    private static final List<Step> STEPS = new ArrayList<>();
    private static Vec3 origin;
    private static final double[] AXIS = new double[2];
    private static final double[] POINT = new double[2];
    /** Scratch for axis positions worked out on the server thread. */
    private static final double[] AXIS_SERVER = new double[2];
    /** Where the weather controller under test stands. */
    private static BlockPos controller;
    private static BlockPos radar;
    private static BlockPos barn;
    /** The obsidian hut of the shelter test, the cows in and beside it, and where they started. */
    private static BlockPos hut;
    private static final double[] hutSide = new double[2];
    private static net.minecraft.world.entity.animal.cow.Cow cowInside;
    private static net.minecraft.world.entity.animal.cow.Cow cowOutside;
    private static Vec3 cowInsideStart;
    private static Vec3 cowOutsideStart;
    private static int stormsBeforeCall;
    private static double naturalChance;
    private static volatile BlockPos hailPool;
    private static String controllerBiome;
    /** A spot on the nearest coast, and the direction out to sea from it, for the natural hurricane. */
    private static volatile BlockPos coast;
    private static volatile double coastSeaward;
    private static double hurricaneFrequency;
    private static int plantsBefore;
    private static double hurricanePeak;
    /** Earthquake and flood tests: where they happen, and counts taken before them. */
    private static volatile BlockPos quakeSpot;
    private static volatile BlockPos house;
    private static volatile double[] quakeView = new double[6];
    private static volatile dev.storms.sim.Earthquake bigQuake;
    private static int houseBefore;
    private static int waterBefore;
    private static double earthquakeFrequency;
    /** The tornado siren beside the first tornado's path. */
    private static BlockPos siren;
    /** Cows set in the tornado's path to be carried up the funnel. */
    private static final List<Rider> RIDERS = new ArrayList<>();
    private static double[] lastRiderCamera;
    private static Creeper testCreeper;
    private static EnderMan testEnderman;

    private AutoTest() {
    }

    /** A cow in the tornado's path, and how high and how far it was carried. */
    private static final class Rider {
        final net.minecraft.world.entity.animal.cow.Cow cow;
        final Vec3 start;
        double maxRise;
        /** Distance from the tornado's axis when it was highest, and the most since. */
        double axisAtTop;
        double axisAfterTop;
        double lastY;

        Rider(net.minecraft.world.entity.animal.cow.Cow cow) {
            this.cow = cow;
            this.start = cow.position();
            this.lastY = start.y;
        }
    }

    /** A camera placement held for some ticks, optionally ending with a screenshot. */
    private record Step(String name, int ticks, Consumer<Minecraft> setup, CameraRig camera) {
    }

    @FunctionalInterface
    private interface CameraRig {
        /** @return {x, y, z, lookX, lookY, lookZ}, or null to leave the camera alone */
        double[] place(Minecraft mc);
    }

    /** Creates the test world from whatever menu is showing once the game has finished loading. */
    private static void requestWorld(Minecraft mc) {
        worldRequested = true;
        deleteOldWorld(mc);
        LOG.info("[autotest] creating world");
        LevelSettings settings = new LevelSettings(WORLD, GameType.CREATIVE,
            new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true, WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(20261207L, false, false),
            WorldPresets::createNormalWorldDimensions, new TitleScreen());
    }

    private static void deleteOldWorld(Minecraft mc) {
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(WORLD);
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            LOG.warn("[autotest] could not delete old world", e);
        }
    }

    /** For runs with a shader pack: no dropped items (see onServerTick). */
    private static final boolean NO_ITEMS = System.getenv("STORMS_AUTOTEST_NO_ITEMS") != null;

    /** The far end of the atmospheric fog as last drawn, after every mod had its say. */
    private static String lastFogEnd = "?";

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void onFog(net.neoforged.neoforge.client.event.ViewportEvent.RenderFog event) {
        if (event.getType() == net.minecraft.world.level.material.FogType.ATMOSPHERIC) {
            lastFogEnd = String.format("%.0f", event.getFarPlaneDistance());
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (!ENABLED) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!worldRequested) {
            if (mc.getOverlay() == null && mc.level == null && mc.screen != null && ++menuTicks > 40) {
                requestWorld(mc);
            }
            return;
        }
        if (reopenWorld && mc.level == null && mc.getSingleplayerServer() == null && mc.getOverlay() == null) {
            // Back from the restart test's save and quit: load the same world again.
            reopenWorld = false;
            LOG.info("[autotest] opening the world again");
            mc.createWorldOpenFlows().openWorld(WORLD, () -> LOG.warn("[autotest] reopening the world was cancelled"));
            return;
        }
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) {
            return;
        }
        tick++;
        if (tick == 60) {
            start(mc);
        }
        if (stepIndex < 0 || stepIndex >= STEPS.size()) {
            return;
        }
        if (holdUntil != null) {
            // The step waits here (a /tick sprint) until this says it may go on.
            if (!holdUntil.getAsBoolean()) {
                return;
            }
            holdUntil = null;
        }
        Step step = STEPS.get(stepIndex);
        if (stepTick == 0) {
            LOG.info("[autotest] step '{}'", step.name());
            if (step.setup() != null) {
                step.setup().accept(mc);
            }
        }
        double[] cam = step.camera() == null ? null : step.camera().place(mc);
        if (cam != null) {
            aim(mc, cam);
        }
        stepTick++;
        if (stepTick >= step.ticks()) {
            report(mc, step.name());
            if (cam != null) {
                Screenshot.grab(mc.gameDirectory, step.name() + ".png", mc.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
            }
            stepIndex++;
            stepTick = 0;
            if (stepIndex >= STEPS.size()) {
                LOG.info("[autotest] done");
                mc.stop();
            }
        }
    }

    private static void aim(Minecraft mc, double[] c) {
        double dx = c[3] - c[0];
        double dy = c[4] - c[1];
        double dz = c[5] - c[2];
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        mc.player.snapTo(c[0], c[1] - mc.player.getEyeHeight(), c[2], yaw, pitch);
        mc.player.setDeltaMovement(Vec3.ZERO);
        mc.player.setOldPosAndRot();
    }

    private static void command(Minecraft mc, String cmd) {
        IntegratedServer server = mc.getSingleplayerServer();
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), cmd));
    }

    private static double ground(Minecraft mc, double x, double z) {
        return mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
    }

    private static TornadoState tornado() {
        for (StormState s : ClientStormManager.storms()) {
            if (s.tornado != null) {
                return s.tornado;
            }
        }
        return null;
    }

    private static StormState storm() {
        return ClientStormManager.storms().isEmpty() ? null : ClientStormManager.storms().iterator().next();
    }

    /**
     * Camera on the right flank of the tornado's track (the side away from the rain core, where
     * storm chasers watch from), {@code dist} away, looking at it.
     */
    private static CameraRig side(double dist, double eye, double lookFrac) {
        return mc -> {
            TornadoState t = tornado();
            if (t == null) {
                return null;
            }
            double sp = Math.max(0.1, Math.hypot(t.vx, t.vz));
            double rx = -t.vz / sp;
            double rz = t.vx / sp;
            double cx = t.x + rx * dist;
            double cz = t.z + rz * dist;
            double cy = Math.max(ground(mc, cx, cz), t.groundY) + eye;
            double ly = t.groundY + t.height() * lookFrac;
            t.axisCenter(ly, AXIS);
            return new double[]{cx, cy, cz, AXIS[0], ly, AXIS[1]};
        };
    }

    /** Runs a check on the server thread. */
    private static void onServer(Minecraft mc, Consumer<ServerLevel> task) {
        IntegratedServer server = mc.getSingleplayerServer();
        server.execute(() -> task.accept(server.overworld()));
    }

    private static int countItems(ServerLevel level, Item item) {
        return level.getEntities(EntityType.ITEM, e -> e.getItem().is(item)).stream().mapToInt(e -> e.getItem().getCount()).sum();
    }

    private static void setControllerMode(ServerLevel level, WeatherMode mode) {
        BlockState state = level.getBlockState(controller);
        if (state.is(ModBlocks.WEATHER_CONTROLLER.get())) {
            level.setBlock(controller, state.setValue(WeatherControllerBlock.MODE, mode), Block.UPDATE_ALL);
        }
    }

    /** Logs whether it rains, inside the controlled chunk and just outside it. */
    private static void checkRain(ServerLevel level, String what) {
        BlockPos inside = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, controller.offset(3, 0, 2));
        BlockPos outside = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, controller.offset(14, 0, 0));
        LOG.info("[autotest] {}: chunkMode={} rainingInside={} rainingOutside={} catchStormRainInside={} shielded={} worldRaining={}",
            what, ChunkWeather.modeAt(level, controller), level.isRainingAt(inside), level.isRainingAt(outside),
            LocalPrecipitation.canCatchStormRain(level, inside.above()), ChunkWeather.isShielded(level, inside), level.isRaining());
    }

    /** Catches rain the way a player does: an empty bottle used out in the open, aimed at the sky. */
    private static void tryBottleRain(Minecraft mc, ServerLevel level) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        BlockPos stand = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, controller.offset(-3, 0, -3));
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, 0.0F, -90.0F);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS_BOTTLE, 3));
        var result = player.gameMode.useItem(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND);
        int bottled = player.getInventory().countItem(ModItems.BOTTLED_RAIN.get());
        LOG.info("[autotest] bottled rain: result={} bottledRain={} glassBottlesLeft={}", result, bottled,
            player.getInventory().countItem(Items.GLASS_BOTTLE));
        player.getInventory().clearContent();
        player.setGameMode(GameType.SPECTATOR);
    }

    /** Camera standing in the controlled chunk, looking at the controller from a few blocks away. */
    private static CameraRig controllerCloseUp(double dx, double dz) {
        return m -> {
            if (controller == null) {
                return null;
            }
            double cx = controller.getX() + 0.5 + dx;
            double cz = controller.getZ() + 0.5 + dz;
            double cy = Math.max(ground(m, cx, cz), controller.getY()) + 1.8;
            return new double[]{cx, cy, cz, controller.getX() + 0.5, controller.getY() + 0.6, controller.getZ() + 0.5};
        };
    }

    /** Runs {@code action} once, {@code at} ticks into the step, while {@code rig} moves the camera. */
    private static CameraRig atTick(int at, Consumer<Minecraft> action, CameraRig rig) {
        return m -> {
            if (stepTick == at) {
                action.accept(m);
            }
            return rig == null ? null : rig.place(m);
        };
    }

    /** Opens the controller's screen the way right-clicking it does. */
    private static void openController(Minecraft mc) {
        onServer(mc, level -> {
            ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
            InteractionResult result = level.getBlockState(controller).useWithoutItem(level, player,
                new BlockHitResult(Vec3.atCenterOf(controller), Direction.UP, controller, false));
            LOG.info("[autotest] used controller: result={} serverMenu={}", result, player.containerMenu.getClass().getSimpleName());
        });
    }

    private static WeatherControllerScreen controllerScreen(Minecraft mc) {
        if (mc.screen instanceof WeatherControllerScreen screen) {
            return screen;
        }
        LOG.warn("[autotest] controller screen is not open (screen={})", mc.screen);
        return null;
    }

    /** The call button, for {@link #controlAt}. */
    private static final int TORNADO_BUTTON = WeatherControllerScreen.CALL_BUTTON;

    /**
     * Where on screen (in GUI pixels) a control is: a weather card (its mode's ordinal), a storm
     * tile, a strength chip or the call button (see {@link WeatherControllerScreen#controlCenter}).
     */
    private static double[] controlAt(WeatherControllerScreen screen, int control) {
        int left = (screen.width - WeatherControllerScreen.WIDTH) / 2;
        int top = (screen.height - WeatherControllerScreen.HEIGHT) / 2;
        int[] at = WeatherControllerScreen.controlCenter(control);
        return new double[]{left + at[0], top + at[1]};
    }

    /** Camera a few blocks south of the weather radar, looking at its screen. */
    private static CameraRig radarCloseUp() {
        return m -> {
            if (radar == null) {
                return null;
            }
            double cx = radar.getX() + 1.0;
            double cz = radar.getZ() + 3.6;
            double cy = Math.max(ground(m, cx, cz), radar.getY()) + 1.5;
            return new double[]{cx, cy, cz, radar.getX() + 1.0, radar.getY() + 0.5, radar.getZ() + 0.5};
        };
    }

    /** Points the mouse at the nearest tornado on the radar's scope, to show what's there. */
    private static void hoverRadarTornado(Minecraft mc) {
        if (!(mc.screen instanceof WeatherRadarScreen screen) || radar == null) {
            return;
        }
        TornadoState t = nearestTornado();
        if (t == null) {
            return;
        }
        double range = 512.0;
        double gx = (screen.width - 392) / 2 + 8 + 106 + (t.x - radar.getX() - 0.5) / range * 106;
        double gy = (screen.height - 238) / 2 + 19 + 106 + (t.z - radar.getZ() - 0.5) / range * 106;
        hover(mc, gx, gy);
        LOG.info("[autotest] hovering the radar at ({}, {}) over the tornado", (int) gx, (int) gy);
    }

    /**
     * Wraps each of the controller's descriptions with the game's font, with the longest place
     * names in them, and warns of any that would run past the lines the screen has for them.
     */
    private static void checkControllerTexts(Minecraft mc) {
        List<Component> texts = new ArrayList<>();
        Component far = Component.translatable("storms.compass.ne");
        Component biome = Component.translatable("biome.minecraft.old_growth_spruce_taiga");
        for (CalledStorm k : CalledStorm.values()) {
            texts.add(Component.translatable("gui.storms.controller.storm." + k.id(), far));
            texts.add(Component.translatable("gui.storms.controller.storm." + k.id() + ".unsuitable", biome));
        }
        texts.add(Component.translatable("gui.storms.controller.storm.no_weather"));
        texts.add(Component.translatable("gui.storms.controller.storm.disabled"));
        for (WeatherMode mode : WeatherMode.values()) {
            texts.add(Component.translatable("storms.controller.desc." + mode.getSerializedName()));
        }
        for (int i = 0; i < 6; i++) {
            texts.add(Component.translatable("storms.ef.desc." + i).append(" ").append(Component.translatable("gui.storms.controller.ef.distance", 320)));
            texts.add(Component.translatable("storms.ef.desc." + i).append(" ").append(Component.translatable("gui.storms.controller.ef.limited", "EF4")));
            texts.add(Component.translatable("storms.tsunami.desc." + i).append(" ").append(Component.translatable("gui.storms.controller.tsunami.reach",
                (int) Math.round(CalledStorm.TSUNAMI_HEIGHTS[i] / dev.storms.sim.Tsunami.INLAND_LOSS))));
        }
        for (int c = 1; c <= 5; c++) {
            texts.add(Component.translatable("storms.hurricane.desc." + c));
        }
        for (double magnitude : CalledStorm.MAGNITUDES) {
            int m = (int) magnitude;
            texts.add(Component.translatable("storms.quake.desc." + m).append(" ").append(Component.translatable("gui.storms.controller.quake.length", 2500)));
            texts.add(Component.translatable("storms.quake.desc." + m).append(" ").append(Component.translatable("gui.storms.controller.quake.limited", "7.0")));
        }
        int tooLong = 0;
        for (Component text : texts) {
            int lines = mc.font.split(text, WeatherControllerScreen.DESCRIPTION_WIDTH).size();
            if (lines > WeatherControllerScreen.DESCRIPTION_LINES) {
                tooLong++;
                LOG.warn("[autotest] controller text takes {} lines, more than {}: {}", lines, WeatherControllerScreen.DESCRIPTION_LINES, text.getString());
            }
        }
        LOG.info("[autotest] controller texts: {} checked, {} too long for the {} lines above the tiles", texts.size(), tooLong,
            WeatherControllerScreen.DESCRIPTION_LINES);
    }

    /** Moves the mouse pointer, so the screen draws its hover highlight and tooltips. */
    private static void hover(Minecraft mc, double guiX, double guiY) {
        try {
            double scale = (double) mc.getWindow().getScreenWidth() / mc.getWindow().getGuiScaledWidth();
            Field x = MouseHandler.class.getDeclaredField("xpos");
            Field y = MouseHandler.class.getDeclaredField("ypos");
            x.setAccessible(true);
            y.setAccessible(true);
            x.setDouble(mc.mouseHandler, guiX * scale);
            y.setDouble(mc.mouseHandler, guiY * scale);
        } catch (ReflectiveOperationException e) {
            LOG.warn("[autotest] could not move the mouse", e);
        }
    }

    /** Clicks a card, an EF chip or the tornado button, as the player would. */
    private static void click(Minecraft mc, int control) {
        WeatherControllerScreen screen = controllerScreen(mc);
        if (screen == null) {
            return;
        }
        double[] at = controlAt(screen, control);
        hover(mc, at[0], at[1]);
        boolean handled = screen.mouseClicked(new MouseButtonEvent(at[0], at[1], new MouseButtonInfo(0, 0)), false);
        screen.mouseReleased(new MouseButtonEvent(at[0], at[1], new MouseButtonInfo(0, 0)));
        LOG.info("[autotest] clicked control {} at ({}, {}): handled={}", control, (int) at[0], (int) at[1], handled);
    }

    private static void logController(ServerLevel level, String what) {
        LOG.info("[autotest] {}: block={} chunkMode={} serverStorms={}", what,
            level.getBlockState(controller).getValue(WeatherControllerBlock.MODE), ChunkWeather.modeAt(level, controller),
            StormManager.get(level).storms().size());
    }

    /** On the ground at the controller, looking east. */
    private static double[] atController(Minecraft m) {
        if (controller == null) {
            return null;
        }
        double cx = controller.getX() + 0.5;
        double cz = controller.getZ() + 0.5;
        double cy = ground(m, cx, cz) + 1.6;
        return new double[]{cx, cy, cz, cx + 30, cy + 10, cz};
    }

    /** Drops a hailstone into the test pool and another onto dry ground beside it, and logs what becomes of each. */
    private static void dropHail(Minecraft m) {
        if (hailPool == null) {
            LOG.info("[autotest] hail over water: the pool was never made");
            return;
        }
        net.minecraft.client.multiplayer.ClientLevel cl = m.level;
        double wx = hailPool.getX() + 0.5;
        double wz = hailPool.getZ() + 0.5;
        double dx = hailPool.getX() + 3.5;
        double dz = hailPool.getZ() + 0.5;
        var wet = new dev.storms.client.particle.HailParticle(cl, wx, ground(m, wx, wz) + 4.0, wz, 0.0, -1.2, 0.0,
            dev.storms.client.particle.StormSprites.hail(cl.getRandom()));
        var dry = new dev.storms.client.particle.HailParticle(cl, dx, ground(m, dx, dz) + 4.0, dz, 0.0, -1.2, 0.0,
            dev.storms.client.particle.StormSprites.hail(cl.getRandom()));
        int sank = -1;
        double lowestWet = Double.MAX_VALUE;
        for (int i = 0; i < 25; i++) {
            if (wet.isAlive()) {
                wet.tick();
                lowestWet = Math.min(lowestWet, wet.getPos().y);
                if (!wet.isAlive() && sank < 0) {
                    sank = i;
                }
            }
            if (dry.isAlive()) {
                dry.tick();
            }
        }
        LOG.info("[autotest] hail over water: water at the pool={} sank at tick {} (lowest y {}, surface {}); over dry ground alive={} at y {} (ground {})",
            cl.getFluidState(hailPool.below()).getType(), sank, String.format("%.2f", lowestWet), hailPool.getY(),
            dry.isAlive(), String.format("%.2f", dry.getPos().y), (int) ground(m, dx, dz));
    }

    /** How many of the points a natural hurricane's coast check samples round (x, z) are ocean, as "n/37". */
    /** Water above sea level within {@code r} of a point: what a flood leaves behind, if anything. */
    /** The simulated ground and water along a line inland through a place, for the client's and the server's coast water. */
    private static String coastProfile(dev.storms.sim.CoastWater cw, BlockPos through) {
        if (cw == null) {
            return "none";
        }
        double sx = Math.cos(coastSeaward);
        double sz = Math.sin(coastSeaward);
        StringBuilder b = new StringBuilder();
        int spikes = 0;
        for (int j = 1; j < cw.water.nz - 1; j++) {
            for (int i = 1; i < cw.water.nx - 1; i++) {
                if (cw.water.depth(i, j) <= 0.03) {
                    continue;
                }
                double s0 = cw.water.surface(i, j);
                double sum = 0;
                int n = 0;
                int[][] nb = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (int[] d : nb) {
                    if (cw.water.depth(i + d[0], j + d[1]) > 0.03) {
                        sum += cw.water.surface(i + d[0], j + d[1]);
                        n++;
                    }
                }
                if (n > 0 && Math.abs(s0 - sum / n) > 2.0) {
                    spikes++;
                }
            }
        }
        b.append("corner ").append((int) cw.water.originX).append(',').append((int) cw.water.originZ).append(" ticks ").append(cw.water.ticks())
            .append("; cells standing 2+ off their wet neighbours ").append(spikes).append(";");
        for (int k = -6; k <= 24; k += 2) {
            double x = through.getX() + 0.5 - sx * k;
            double z = through.getZ() + 0.5 - sz * k;
            int i = cw.water.column(x);
            int j = cw.water.row(z);
            if (i < 0 || j < 0 || i >= cw.water.nx || j >= cw.water.nz) {
                continue;
            }
            b.append(String.format(" %d:%.0f+%.1f", k, cw.water.bed(i, j), cw.water.depth(i, j)));
        }
        return b.toString();
    }

    /** What the top of the land (above the sea) round a place is made of: for seeing how much a flood scoured. */
    private static String groundReport(ServerLevel level, BlockPos c, int r) {
        java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
        int sea = level.getSeaLevel();
        for (int x = c.getX() - r; x <= c.getX() + r; x++) {
            for (int z = c.getZ() - r; z <= c.getZ() + r; z++) {
                if (!level.hasChunk(x >> 4, z >> 4)) {
                    continue;
                }
                int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                BlockState st = level.getBlockState(new BlockPos(x, y, z));
                if (y < sea || !st.getFluidState().isEmpty()) {
                    continue;
                }
                counts.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath(), 1, Integer::sum);
            }
        }
        StringBuilder b = new StringBuilder();
        counts.entrySet().stream().sorted((a, d) -> d.getValue() - a.getValue()).limit(6)
            .forEach(e -> b.append(e.getKey()).append(' ').append(e.getValue()).append(", "));
        return b.toString();
    }

    private static int waterAbove(ServerLevel level, BlockPos c, int r) {
        int n = 0;
        int sea = level.getSeaLevel();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = c.getX() - r; x <= c.getX() + r; x++) {
            for (int z = c.getZ() - r; z <= c.getZ() + r; z++) {
                if (!level.hasChunk(x >> 4, z >> 4)) {
                    continue;
                }
                for (int y = sea; y < sea + 40; y++) {
                    pos.set(x, y, z);
                    if (level.getFluidState(pos).is(net.minecraft.tags.FluidTags.WATER)) {
                        n++;
                    }
                }
            }
        }
        return n;
    }

    /** Server tick times over the last 100 ticks: mean and worst, ms. */
    private static String tickMs(ServerLevel level) {
        long[] times = level.getServer().getTickTimesNanos();
        long max = 0;
        long sum = 0;
        for (long t : times) {
            max = Math.max(max, t);
            sum += t;
        }
        return String.format("mean %.1f ms, worst %.1f ms", sum / 1e6 / times.length, max / 1e6);
    }

    private static double quakeDirection;
    private static double farAlong;

    /**
     * A small wooden house with glass windows and a stone brick footbridge beside it, to see what
     * an earthquake shakes down.
     */
    private static void buildHouse(ServerLevel level, BlockPos at) {
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        BlockState glass = Blocks.GLASS.defaultBlockState();
        BlockState bricks = Blocks.STONE_BRICKS.defaultBlockState();
        for (int dx = 0; dx < 7; dx++) {
            for (int dz = 0; dz < 7; dz++) {
                for (int dy = 0; dy < 6; dy++) {
                    BlockPos p = at.offset(dx, dy, dz);
                    boolean wall = dx == 0 || dx == 6 || dz == 0 || dz == 6;
                    BlockState state = Blocks.AIR.defaultBlockState();
                    if (dy == 0 || dy == 5) {
                        state = planks;
                    } else if (wall) {
                        boolean window = dy == 2 && (dx == 3 || dz == 3);
                        boolean door = dy <= 2 && dx == 3 && dz == 0;
                        state = door ? Blocks.AIR.defaultBlockState() : window ? glass : planks;
                    }
                    level.setBlock(p, state, Block.UPDATE_CLIENTS);
                }
            }
        }
        // Two brick pillars and a span between them, with air underneath.
        for (int dy = 0; dy < 5; dy++) {
            level.setBlock(at.offset(9, dy, 0), bricks, Block.UPDATE_CLIENTS);
            level.setBlock(at.offset(9, dy, 6), bricks, Block.UPDATE_CLIENTS);
            for (int dz = 1; dz < 6; dz++) {
                level.setBlock(at.offset(9, dy, dz), dy == 4 ? bricks : Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    private static int countHouse(ServerLevel level, BlockPos at) {
        int n = 0;
        for (int dx = 0; dx < 10; dx++) {
            for (int dz = 0; dz < 7; dz++) {
                for (int dy = 1; dy < 6; dy++) {
                    BlockState state = level.getBlockState(at.offset(dx, dy, dz));
                    if (state.is(Blocks.OAK_PLANKS) || state.is(Blocks.GLASS) || state.is(Blocks.STONE_BRICKS)) {
                        n++;
                    }
                }
            }
        }
        return n;
    }

    /** How deep a column has been cut: air from the surface down, and whether it reaches the bottom of the world. */
    private static String chasmColumn(ServerLevel level, double x, double z) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        level.getChunk(bx >> 4, bz >> 4);
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
        int y = level.getMaxY();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(bx, y, bz);
        while (y > level.getMinY() && level.getBlockState(pos.setY(y)).isAir()) {
            y--;
        }
        boolean bottomless = y <= level.getMinY() && level.getBlockState(pos.setY(level.getMinY())).isAir();
        return String.format("(%d, %d): surface heightmap %d, first block from the top at %d%s", bx, bz, top, y,
            bottomless ? " - bottomless" : "");
    }

    /** Where the quake tests stand: on land, some way in from the coast (or by the controller). */
    private static BlockPos inland(ServerLevel level, double fromCoast) {
        BlockPos c = coast != null ? coast : controller;
        double sx = Math.cos(coastSeaward);
        double sz = Math.sin(coastSeaward);
        int x = (int) Math.floor(c.getX() - sx * fromCoast);
        int z = (int) Math.floor(c.getZ() - sz * fromCoast);
        level.getChunk(x >> 4, z >> 4);
        return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    /** Whether a column is dry land above the sea. */
    private static boolean dry(ServerLevel level, double x, double z) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        level.getChunk(bx >> 4, bz >> 4);
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz) - 1;
        return top > level.getSeaLevel() && level.getFluidState(new BlockPos(bx, top, bz)).isEmpty();
    }

    /**
     * The direction from {@code from} to put a fault {@code out} blocks away, running across that
     * direction, so that as much of its middle {@code span} blocks as possible is on dry land.
     */
    private static double dryDirection(ServerLevel level, BlockPos from, double out, double span) {
        double best = 0;
        int bestDry = -1;
        for (int i = 0; i < 16; i++) {
            double ang = i * Math.PI / 8.0;
            int n = 0;
            for (double s = -span / 2; s <= span / 2; s += 8.0) {
                double x = from.getX() + Math.cos(ang) * out - Math.sin(ang) * s;
                double z = from.getZ() + Math.sin(ang) * out + Math.cos(ang) * s;
                if (dry(level, x, z)) {
                    n++;
                }
            }
            // The ground between here and the fault, where the house goes.
            for (double d = 8; d < out; d += 8.0) {
                if (dry(level, from.getX() + Math.cos(ang) * d, from.getZ() + Math.sin(ang) * d)) {
                    n++;
                }
            }
            if (n > bestDry) {
                bestDry = n;
                best = ang;
            }
        }
        LOG.info("[autotest] fault direction {} from {}: {} dry samples", String.format("%.2f", best), from.toShortString(), bestDry);
        return best;
    }

    /**
     * Water above sea level near {@code c}: sources, flowing and waterlogged, and whether any of it
     * is still counted as flood water, with a few examples.
     */
    private static String waterReport(ServerLevel level, BlockPos c, int r) {
        int sources = 0;
        int flowing = 0;
        int logged = 0;
        int flood = 0;
        java.util.Map<Integer, Integer> byY = new java.util.TreeMap<>();
        StringBuilder examples = new StringBuilder();
        int sea = level.getSeaLevel();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = c.getX() - r; x <= c.getX() + r; x++) {
            for (int z = c.getZ() - r; z <= c.getZ() + r; z++) {
                if (!level.hasChunk(x >> 4, z >> 4)) {
                    continue;
                }
                for (int y = sea; y < sea + 40; y++) {
                    pos.set(x, y, z);
                    net.minecraft.world.level.material.FluidState f = level.getFluidState(pos);
                    if (!f.is(net.minecraft.tags.FluidTags.WATER)) {
                        continue;
                    }
                    BlockState st = level.getBlockState(pos);
                    if (!st.is(Blocks.WATER)) {
                        logged++;
                        if (examples.length() < 600) {
                            examples.append(String.format(" (%d,%d,%d %s)", x, y, z, st));
                        }
                    } else if (f.isSource()) {
                        sources++;
                        if (examples.length() < 400) {
                            examples.append(String.format(" (%d,%d,%d below=%s)", x, y, z,
                                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos.below()).getBlock()).getPath()));
                        }
                    } else {
                        flowing++;
                        if (flowing <= 4) {
                            examples.append(String.format(" (%d,%d,%d flowing %d)", x, y, z, f.getAmount()));
                        }
                    }
                    if (dev.storms.server.FloodManager.isFloodWater(level, pos)) {
                        flood++;
                    }
                    byY.merge(y, 1, Integer::sum);
                }
            }
        }
        return String.format("sources %d, flowing %d, waterlogged %d, still flood water %d, by height %s, e.g.%s",
            sources, flowing, logged, flood, byY, examples);
    }

    // ------------------------------------------------------------------------------------------
    // The weather controller's storms

    /** The kinds whose bits are set, by name. */
    private static String kinds(int bits) {
        StringBuilder b = new StringBuilder();
        for (CalledStorm k : CalledStorm.values()) {
            if ((bits & k.bit()) != 0) {
                b.append(b.isEmpty() ? "" : ",").append(k.id());
            }
        }
        return "[" + b + "]";
    }

    private static String biomeAt(ServerLevel level, BlockPos pos) {
        return level.getBiome(pos).unwrapKey().map(k -> k.identifier().toString()).orElse("?");
    }

    private static void logSurvey(ServerLevel level, BlockPos pos, String where) {
        WeatherControllerBlock.Survey survey = WeatherControllerBlock.survey(level, pos);
        LOG.info("[autotest] controller survey {}: biome={} suits={} allowed={} storms={} warmSea={} ocean={}", where,
            biomeAt(level, pos), kinds(survey.relevant()), kinds(survey.allowed()), survey.storms(),
            Double.isNaN(survey.seaBearing()) ? "none" : StormManager.compass(Math.cos(survey.seaBearing()), Math.sin(survey.seaBearing())),
            Double.isNaN(survey.openSeaBearing()) ? "none" : StormManager.compass(Math.cos(survey.openSeaBearing()), Math.sin(survey.openSeaBearing())));
    }

    /** Calls each of these kinds from the controller, the way its screen does, and logs what came of it. */
    private static void callFromController(ServerLevel level, BlockPos pos, CalledStorm... calls) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        StormManager storms = StormManager.get(level);
        dev.storms.server.QuakeManager quakes = dev.storms.server.QuakeManager.get(level);
        for (CalledStorm kind : calls) {
            int before = storms.storms().size();
            int quakesBefore = quakes.quakes().size();
            int tsunamisBefore = quakes.tsunamis().size();
            WeatherControllerBlock.call(level, pos, player, kind, 0);
            String result = "refused";
            if (storms.storms().size() > before) {
                StormState s = storms.storms().stream().max(Comparator.comparingInt(st -> st.id)).orElseThrow();
                double dx = s.x - pos.getX() - 0.5;
                double dz = s.z - pos.getZ() - 0.5;
                // Heading toward the controller: the angle between its motion and the way to the controller.
                double heading = Math.atan2(s.vz, s.vx);
                double toward = Math.toDegrees(Math.abs(Math.atan2(Math.sin(Math.atan2(-dz, -dx) - heading),
                    Math.cos(Math.atan2(-dz, -dx) - heading))));
                double wind = storms.prevailingHeading();
                double offWind = Math.toDegrees(Math.abs(Math.atan2(Math.sin(heading - wind), Math.cos(heading - wind))));
                result = String.format("%s %d blocks to the %s, heading %.0f degrees off the controller, moving %s, %.0f degrees off the prevailing wind",
                    s.kind.id(), (int) Math.hypot(dx, dz), StormManager.compass(dx, dz), toward,
                    StormManager.compass(s.vx, s.vz), offWind);
            } else if (quakes.quakes().size() > quakesBefore) {
                dev.storms.sim.Earthquake q = quakes.quakes().get(quakes.quakes().size() - 1);
                result = String.format("magnitude %.1f earthquake %d blocks away", q.magnitude,
                    (int) Math.hypot(q.x - pos.getX(), q.z - pos.getZ()));
            } else if (quakes.tsunamis().size() > tsunamisBefore) {
                dev.storms.sim.Tsunami t = quakes.tsunamis().get(quakes.tsunamis().size() - 1);
                result = String.format("tsunami %.0f high %d blocks away", t.height, (int) Math.hypot(t.x - pos.getX(), t.z - pos.getZ()));
            }
            LOG.info("[autotest] controller call {}: {}", kind.id(), result);
        }
    }

    /** Opens the screen of a controller at {@code pos} the way right-clicking it does. */
    private static void openControllerAt(Minecraft mc, BlockPos pos) {
        onServer(mc, level -> {
            ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
            InteractionResult result = level.getBlockState(pos).useWithoutItem(level, player,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
            LOG.info("[autotest] used controller at {}: result={} serverMenu={}", pos, result, player.containerMenu.getClass().getSimpleName());
        });
    }

    /** Hovers a storm tile or strength chip of the controller's screen. */
    private static void hoverControl(Minecraft mc, int control) {
        WeatherControllerScreen screen = controllerScreen(mc);
        if (screen != null) {
            double[] at = controlAt(screen, control);
            hover(mc, at[0], at[1]);
        }
    }

    /** Logs what the controller's screen was told it can call. */
    private static void logScreenSurvey(Minecraft mc, String where) {
        WeatherControllerScreen screen = controllerScreen(mc);
        if (screen == null) {
            return;
        }
        var menu = screen.getMenu();
        StringBuilder b = new StringBuilder();
        for (CalledStorm k : CalledStorm.values()) {
            b.append(' ').append(k.id()).append('=').append(menu.suits(k) && menu.allowed(k) ? "yes" : menu.suits(k) ? "off" : "no");
        }
        LOG.info("[autotest] controller screen {}: surveyed={} weather={}{}", where, menu.surveyed(), menu.hasStorms(), b);
    }

    // ------------------------------------------------------------------------------------------
    // What a tsunami hits

    /** A wooden house, a stone-walled yard taller than the wave, two oak trees and some animals, on the coast. */
    private static BlockPos siteHouse;
    private static BlockPos siteYard;
    private static int siteYardTop;
    private static final List<BlockPos> siteTrees = new ArrayList<>();
    private static final List<java.util.UUID> siteAnimals = new ArrayList<>();
    private static final java.util.Map<java.util.UUID, Vec3> siteAnimalStart = new java.util.HashMap<>();

    /**
     * The surface {@code along} blocks along the coast from the shore spot and at least
     * {@code inland} in from it: the first dry, low ground on the way inland.
     */
    private static BlockPos sitePos(ServerLevel level, double along, double inland) {
        double sx = Math.cos(coastSeaward);
        double sz = Math.sin(coastSeaward);
        BlockPos first = null;
        for (double in = inland; in < inland + 60.0; in += 1.0) {
            int x = (int) Math.floor(coast.getX() + 0.5 - sz * along - sx * in);
            int z = (int) Math.floor(coast.getZ() + 0.5 + sx * along - sz * in);
            level.getChunk(x >> 4, z >> 4);
            BlockPos at = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
            if (first == null) {
                first = at;
            }
            if (level.getFluidState(at.below()).isEmpty() && at.getY() >= level.getSeaLevel() && at.getY() <= level.getSeaLevel() + 3) {
                return at;
            }
        }
        return first;
    }

    private static final java.util.Map<Block, List<BlockPos>> siteWalls = new java.util.LinkedHashMap<>();
    /** Sugar cane and flowers just in from the shore, for the flood to tear out. */
    private static final List<BlockPos> sitePlants = new ArrayList<>();
    private static BlockPos siteCellar;

    private static void buildTsunamiSite(ServerLevel level) {
        BlockState air = Blocks.AIR.defaultBlockState();
        // A one-room house of oak planks, roofed, on an earth footing.
        siteHouse = sitePos(level, 12, 4);
        int g = siteHouse.getY();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                boolean wall = Math.abs(dx) == 2 || Math.abs(dz) == 2;
                for (int y = g - 3; y <= g + 8; y++) {
                    BlockState st = y < g ? Blocks.DIRT.defaultBlockState()
                        : y == g + 4 || (wall && y < g + 4) ? Blocks.OAK_PLANKS.defaultBlockState() : air;
                    level.setBlock(new BlockPos(siteHouse.getX() + dx, y, siteHouse.getZ() + dz), st, Block.UPDATE_CLIENTS);
                }
            }
        }
        // A yard walled with stone brick two blocks thick, standing well above the wave.
        siteYard = sitePos(level, -12, 4);
        int gy = siteYard.getY();
        siteYardTop = Math.max(gy + 10, level.getSeaLevel() + 14);
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                boolean wall = Math.max(Math.abs(dx), Math.abs(dz)) >= 3;
                for (int y = gy - 3; y <= siteYardTop + 3; y++) {
                    BlockState st = y > siteYardTop ? air : wall || y < gy ? Blocks.STONE_BRICKS.defaultBlockState() : air;
                    level.setBlock(new BlockPos(siteYard.getX() + dx, y, siteYard.getZ() + dz), st, Block.UPDATE_CLIENTS);
                }
            }
        }
        // Lone walls facing the sea, a block thick, five long and four high: obsidian, brick and
        // oak planks, side by side, to see how much more the strong ones stand.
        siteWalls.clear();
        Block[] walls = {Blocks.OBSIDIAN, Blocks.BRICKS, Blocks.OAK_PLANKS};
        for (int w = 0; w < walls.length; w++) {
            List<BlockPos> blocks = new ArrayList<>();
            for (int a = -2; a <= 2; a++) {
                BlockPos base = sitePos(level, 20 + 7 * w + a, 4);
                for (int y = 0; y < 4; y++) {
                    BlockPos b = base.above(y);
                    level.setBlock(b, walls[w].defaultBlockState(), Block.UPDATE_CLIENTS);
                    blocks.add(b);
                }
            }
            siteWalls.put(walls[w], blocks);
        }
        // Sugar cane and poppies, just in from the shore, on dry land.
        sitePlants.clear();
        int sea0 = level.getSeaLevel();
        int canes = 0;
        int poppies = 0;
        for (int along = -7; along <= 16 && (canes < 3 || poppies < 3); along++) {
            if (along >= 4 && along <= 10) {
                continue;
            }
            BlockPos base = sitePos(level, along, 2);
            if (base.getY() - 1 < sea0) {
                continue;
            }
            if (canes <= poppies && canes < 3) {
                // Cane grows beside water: a little pit in the beach, sand at the sea's level with
                // water beside it, and the cane standing two high from it.
                for (int y = sea0 - 1; y <= base.getY() + 3; y++) {
                    BlockPos at = new BlockPos(base.getX(), y, base.getZ());
                    BlockState here = y == sea0 - 1 ? Blocks.SAND.defaultBlockState()
                        : y <= sea0 + 1 ? Blocks.SUGAR_CANE.defaultBlockState() : Blocks.AIR.defaultBlockState();
                    level.setBlock(at, here, Block.UPDATE_CLIENTS);
                    level.setBlock(at.east(), y == sea0 - 1 ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_CLIENTS);
                }
                sitePlants.add(new BlockPos(base.getX(), sea0, base.getZ()));
                canes++;
            } else if (poppies < 3) {
                level.setBlock(base.below(), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                level.setBlock(base, Blocks.POPPY.defaultBlockState(), Block.UPDATE_CLIENTS);
                sitePlants.add(base);
                poppies++;
            }
            along++;
        }
        // A cellar under a floor of dirt a block thick, near the shore: the water's weight should
        // break through it and pour in.
        siteCellar = sitePos(level, 7, 3);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -4; dy <= 0; dy++) {
                    boolean edge = Math.abs(dx) == 2 || Math.abs(dz) == 2;
                    BlockPos b = siteCellar.offset(dx, dy - 1, dz);
                    BlockState st = dy == 0 ? Blocks.DIRT.defaultBlockState() : dy == -4 || edge ? Blocks.STONE.defaultBlockState() : air;
                    level.setBlock(b, st, Block.UPDATE_CLIENTS);
                }
            }
        }
        // Two oak trees, grown the way saplings grow them.
        siteTrees.clear();
        var oak = level.registryAccess().lookupOrThrow(Registries.CONFIGURED_FEATURE)
            .getOrThrow(net.minecraft.data.worldgen.features.TreeFeatures.OAK);
        // Near the middle of the flooded ground round the player, where the water rises highest.
        for (BlockPos t : List.of(sitePos(level, 1, 9), sitePos(level, 6, 13))) {
            level.setBlock(t.below(), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
            boolean grew = oak.value().place(level, level.getChunkSource().getGenerator(), level.getRandom(), t);
            LOG.info("[autotest] tsunami site: oak tree at {} grew={}", t, grew);
            siteTrees.add(t);
        }
        // And two great dark oaks, their trunks two blocks across, as in a dark forest.
        var darkOak = level.registryAccess().lookupOrThrow(Registries.CONFIGURED_FEATURE)
            .getOrThrow(net.minecraft.data.worldgen.features.TreeFeatures.DARK_OAK);
        for (BlockPos t : List.of(sitePos(level, -4, 11), sitePos(level, 12, 9))) {
            for (int dx = 0; dx <= 1; dx++) {
                for (int dz = 0; dz <= 1; dz++) {
                    level.setBlock(t.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
            boolean grew = darkOak.value().place(level, level.getChunkSource().getGenerator(), level.getRandom(), t);
            LOG.info("[autotest] tsunami site: dark oak at {} grew={}", t, grew);
            siteTrees.add(t);
        }
        // Cows and sheep between the house and the yard, just in from the shore.
        for (java.util.UUID id : siteAnimals) {
            var e = level.getEntity(id);
            if (e != null) {
                e.discard();
            }
        }
        siteAnimals.clear();
        siteAnimalStart.clear();
        for (int i = 0; i < 6; i++) {
            BlockPos a = sitePos(level, -4.0 + i * 1.6, 1 + (i % 2) * 2);
            Mob animal = (i % 2 == 0 ? EntityType.COW : EntityType.SHEEP).create(level, EntitySpawnReason.COMMAND);
            if (animal == null) {
                continue;
            }
            animal.snapTo(a.getX() + 0.5, a.getY(), a.getZ() + 0.5, 0.0F, 0.0F);
            animal.setPersistenceRequired();
            level.addFreshEntity(animal);
            siteAnimals.add(animal.getUUID());
            siteAnimalStart.put(animal.getUUID(), animal.position());
        }
        LOG.info("[autotest] tsunami site: house at {}, yard at {} walls up to y {}, {} animals, sea level {}", siteHouse, siteYard,
            siteYardTop, siteAnimals.size(), level.getSeaLevel());
    }

    private static int countIn(ServerLevel level, BlockPos center, int r, int y0, int y1, java.util.function.Predicate<BlockState> what,
                               boolean ringOnly, int inner) {
        int n = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int ring = Math.max(Math.abs(dx), Math.abs(dz));
                if (ringOnly ? ring < inner : ring > inner) {
                    continue;
                }
                for (int y = y0; y <= y1; y++) {
                    if (what.test(level.getBlockState(new BlockPos(center.getX() + dx, y, center.getZ() + dz)))) {
                        n++;
                    }
                }
            }
        }
        return n;
    }

    /** What is left of the house, the yard, the trees and where the animals ended up. */
    private static void logTsunamiSite(ServerLevel level, String when) {
        if (siteHouse == null || coast == null) {
            return;
        }
        var flood = dev.storms.server.FloodManager.get(level);
        int cane = 0;
        int flowers = 0;
        for (BlockPos p : sitePlants) {
            for (int y = 0; y < 3; y++) {
                if (level.getBlockState(p.above(y)).is(Blocks.SUGAR_CANE)) {
                    cane++;
                }
            }
            if (level.getBlockState(p).is(Blocks.POPPY)) {
                flowers++;
            }
        }
        LOG.info("[autotest] tsunami site {}: plants left: sugar cane {}/6, poppies {}/3", when, cane, flowers);
        if (!sitePlants.isEmpty()) {
            BlockPos p = sitePlants.get(0);
            LOG.info("[autotest] tsunami site {}: first cane column at {}: below {}, at {}, above {}, beside below {}", when, p,
                level.getBlockState(p.below()), level.getBlockState(p), level.getBlockState(p.above()), level.getBlockState(p.below().east()));
        }
        int g = siteHouse.getY();
        int planks = countIn(level, siteHouse, 2, g, g + 4, st -> st.is(Blocks.OAK_PLANKS), false, 2);
        int gy = siteYard.getY();
        int bricks = countIn(level, siteYard, 4, gy, siteYardTop, st -> st.is(Blocks.STONE_BRICKS), true, 3);
        int bricksBuilt = (81 - 25) * (siteYardTop - gy + 1);
        int wetInside = countIn(level, siteYard, 4, gy, siteYardTop, st -> !st.getFluidState().isEmpty(), false, 2);
        int wetOutside = countIn(level, siteYard, 6, gy, siteYardTop, st -> !st.getFluidState().isEmpty(), true, 5);
        LOG.info("[autotest] tsunami site {}: water raised {} at the house, {} at the yard; house planks {}/{}; yard bricks {}/{}, "
                + "water inside the yard {}, round it {}", when,
            String.format("%.1f", flood.riseAt(siteHouse.getX(), siteHouse.getZ())),
            String.format("%.1f", flood.riseAt(siteYard.getX(), siteYard.getZ())), planks, 16 * 4 + 25, bricks, bricksBuilt, wetInside, wetOutside);
        StringBuilder wallReport = new StringBuilder();
        for (var e : siteWalls.entrySet()) {
            int standing = 0;
            for (BlockPos b : e.getValue()) {
                if (level.getBlockState(b).is(e.getKey())) {
                    standing++;
                }
            }
            BlockPos b0 = e.getValue().get(0);
            int wet = 0;
            for (int y = b0.getY(); y < b0.getY() + 12; y++) {
                for (Direction dir : Direction.Plane.HORIZONTAL) {
                    if (!level.getFluidState(new BlockPos(b0.getX(), y, b0.getZ()).relative(dir, 2)).isEmpty()) {
                        wet = Math.max(wet, y - b0.getY() + 1);
                    }
                }
            }
            wallReport.append(' ').append(shortName(e.getKey().defaultBlockState())).append(' ').append(standing).append('/').append(e.getValue().size())
                .append(" (base y ").append(b0.getY()).append(", water ").append(wet).append(" deep by it)");
        }
        LOG.info("[autotest] tsunami site {}: lone walls standing:{}", when, wallReport);
        if (siteCellar != null) {
            int floorLeft = 0;
            int wetBelow = 0;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (level.getBlockState(siteCellar.offset(dx, -1, dz)).is(Blocks.DIRT)) {
                        floorLeft++;
                    }
                    for (int dy = -4; dy <= -2; dy++) {
                        if (!level.getFluidState(siteCellar.offset(dx, dy, dz)).isEmpty()) {
                            wetBelow++;
                        }
                    }
                }
            }
            LOG.info("[autotest] tsunami site {}: cellar under a dirt floor at {}: floor left {}/9, water in the cellar {} blocks; column {}", when,
                siteCellar, floorLeft, wetBelow, flood.describeColumn(siteCellar.getX(), siteCellar.getZ()));
        }
        for (BlockPos t : siteTrees) {
            int lying = countIn(level, t, 16, t.getY() - 3, t.getY() + 3, st -> st.is(net.minecraft.tags.BlockTags.LOGS)
                && st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS)
                && st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS) != Direction.Axis.Y, false, 16);
            LOG.info("[autotest] tsunami site {}: logs lying within 16 of the tree at {}: {}", when, t, lying);
            int logs = countIn(level, t, 2, t.getY(), t.getY() + 8, st -> st.is(net.minecraft.tags.BlockTags.LOGS), false, 2);
            int leaves = countIn(level, t, 3, t.getY(), t.getY() + 9, st -> st.is(net.minecraft.tags.BlockTags.LEAVES), false, 3);
            LOG.info("[autotest] tsunami site {}: tree at {} logs {} leaves {}; trunk column {}", when, t, logs, leaves,
                flood.describeColumn(t.getX(), t.getZ()));
            StringBuilder col = new StringBuilder();
            for (int y = t.getY() - 2; y <= t.getY() + 8; y++) {
                col.append(' ').append(y).append('=').append(shortName(level.getBlockState(new BlockPos(t.getX(), y, t.getZ()))));
                for (Direction dir : Direction.Plane.HORIZONTAL) {
                    col.append(dir.getName().charAt(0)).append(shortName(level.getBlockState(new BlockPos(t.getX(), y, t.getZ()).relative(dir))).charAt(0));
                }
            }
            LOG.info("[autotest] tsunami site {}: tree column{}", when, col);
        }
        double sx = Math.cos(coastSeaward);
        double sz = Math.sin(coastSeaward);
        for (java.util.UUID id : siteAnimals) {
            var e = level.getEntity(id);
            Vec3 start = siteAnimalStart.get(id);
            if (e == null || start == null) {
                LOG.info("[autotest] tsunami site {}: animal {} gone", when, id);
                continue;
            }
            Vec3 d = e.position().subtract(start);
            LOG.info("[autotest] tsunami site {}: {} {} inland {} along {} up {} health {} inWater {}", when,
                e.getType().toShortString(), e.isAlive() ? "alive" : "dead",
                String.format("%.1f", -(d.x * sx + d.z * sz)), String.format("%.1f", -d.x * sz + d.z * sx), String.format("%.1f", d.y),
                e instanceof net.minecraft.world.entity.LivingEntity l ? String.format("%.0f", l.getHealth()) : "-", e.isInWater());
        }
    }

    private static String shortName(BlockState state) {
        return state.isAir() ? "air" : state.getBlock().builtInRegistryHolder().key().identifier().getPath();
    }

    /** Above and behind the house and the yard, looking out over them to sea. */
    private static double[] tsunamiSiteView(Minecraft m) {
        BlockPos c = coast;
        if (c == null) {
            return null;
        }
        double sx = Math.cos(coastSeaward);
        double sz = Math.sin(coastSeaward);
        double cx = c.getX() + 0.5 - sx * 34.0;
        double cz = c.getZ() + 0.5 - sz * 34.0;
        double cy = Math.max(ground(m, cx, cz), 63) + 16.0;
        return new double[]{cx, cy, cz, c.getX() + 0.5 + sx * 2.0, 64.0, c.getZ() + 0.5 + sz * 2.0};
    }

    private static void moveTo(ServerLevel level, BlockPos at) {
        for (ServerPlayer sp : level.players()) {
            sp.teleportTo(at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5);
        }
    }

    private static void logQuakes(ServerLevel level, String when) {
        dev.storms.server.QuakeManager quakes = dev.storms.server.QuakeManager.get(level);
        ServerPlayer sp = level.players().isEmpty() ? null : level.players().get(0);
        for (dev.storms.sim.Earthquake q : quakes.quakes()) {
            LOG.info("[autotest] {}: quake {} magnitude {} age {} rupture {}/{} intensity at the player {}", when, q.id,
                String.format("%.1f", q.magnitude), q.age, (int) q.ruptureFront, (int) (0.5 * q.faultLength()),
                sp == null ? "?" : String.format("%.1f", q.intensityAt(sp.getX(), sp.getZ())));
        }
        for (dev.storms.sim.Tsunami t : quakes.tsunamis()) {
            LOG.info("[autotest] {}: tsunami {} height {} at ({}, {}), front {} blocks out, {} from the player", when, t.id,
                String.format("%.1f", t.height), (int) t.x, (int) t.z, (int) t.frontDistance(),
                sp == null ? "?" : (int) Math.hypot(sp.getX() - t.x, sp.getZ() - t.z));
        }
        int falling = level.getEntities(EntityType.FALLING_BLOCK, e -> true).size();
        LOG.info("[autotest] {}: falling blocks {}, flood water {}, client shake {}, server ticks {}", when, falling,
            dev.storms.server.FloodManager.get(level).floodedBlocks(), String.format("%.2f", dev.storms.client.ClientQuakes.cameraShake()),
            tickMs(level));
    }

    /** Looks from a quake's side at its fault, {@code away} blocks off and {@code up} blocks up. */
    private static double[] quakeCamera(dev.storms.sim.Earthquake q, double along, double away, double up, double lookDown) {
        double[] p = new double[2];
        q.tracePoint(along, away, p);
        double[] t = new double[2];
        q.tracePoint(along, 0, t);
        double gy = quakeSpot == null ? 70 : quakeSpot.getY();
        return new double[]{p[0], gy + up, p[1], t[0], gy + up - lookDown, t[1]};
    }

    private static String seaShare(ServerLevel level, double x, double z) {
        int[] rings = {96, 240, 480};
        int[] counts = {8, 12, 16};
        int sea = level.getBiome(BlockPos.containing(x, level.getSeaLevel(), z)).is(net.minecraft.tags.BiomeTags.IS_OCEAN) ? 1 : 0;
        for (int ring = 0; ring < rings.length; ring++) {
            for (int i = 0; i < counts[ring]; i++) {
                double ang = (i + 0.5 * ring) * Math.PI * 2.0 / counts[ring];
                if (level.getBiome(BlockPos.containing(x + Math.cos(ang) * rings[ring], level.getSeaLevel(), z + Math.sin(ang) * rings[ring]))
                    .is(net.minecraft.tags.BiomeTags.IS_OCEAN)) {
                    sea++;
                }
            }
        }
        return sea + "/37";
    }

    /** Plants a hurricane's wind can flatten, and trees' leaves, on the surface within 40 blocks of the controller. */
    private static int countPlants(ServerLevel level) {
        int n = 0;
        for (int dx = -40; dx <= 40; dx++) {
            for (int dz = -40; dz <= 40; dz++) {
                int x = controller.getX() + dx;
                int z = controller.getZ() + dz;
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                for (int y = top - 6; y <= top; y++) {
                    BlockState st = level.getBlockState(new BlockPos(x, y, z));
                    if ((st.is(net.minecraft.tags.BlockTags.LEAVES) || st.is(net.minecraft.tags.BlockTags.FLOWERS)
                        || st.is(net.minecraft.tags.BlockTags.REPLACEABLE_BY_TREES)) && st.getFluidState().isEmpty()) {
                        n++;
                    }
                }
            }
        }
        return n;
    }

    private static BlockPos groundNear(ServerLevel level, int dx, int dz) {
        return level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, controller.offset(dx, 0, dz));
    }

    private static <T extends Mob> T spawnStill(ServerLevel level, EntityType<T> type, BlockPos at, float yaw) {
        T mob = type.create(level, EntitySpawnReason.COMMAND);
        mob.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, yaw, 0.0F);
        mob.setYHeadRot(yaw);
        mob.setNoAi(true);
        mob.setPersistenceRequired();
        level.addFreshEntity(mob);
        return mob;
    }

    /** Camera in the controlled chunk, looking at the test creatures a few blocks away. */
    private static CameraRig creatureView(double dist) {
        return m -> {
            if (controller == null) {
                return null;
            }
            double cx = controller.getX() + 1.5;
            double cz = controller.getZ() - 5.5 + dist;
            double cy = ground(m, cx, cz) + 2.2;
            return new double[]{cx, cy, cz, cx, ground(m, cx, controller.getZ() - 5.5) + 1.3, controller.getZ() - 5.5};
        };
    }

    /** The tornado nearest the controller, as the client sees it. */
    private static TornadoState nearestTornado() {
        TornadoState best = null;
        double bestD = Double.MAX_VALUE;
        for (StormState s : ClientStormManager.storms()) {
            if (s.tornado != null) {
                double d = Math.hypot(s.tornado.x - controller.getX(), s.tornado.z - controller.getZ());
                if (d < bestD) {
                    bestD = d;
                    best = s.tornado;
                }
            }
        }
        return best;
    }

    /** How often a charged enderman could spawn naturally at {@code pos}, out of 400 tries. */
    private static int spawnChances(ServerLevel level, BlockPos pos) {
        int ok = 0;
        for (int i = 0; i < 400; i++) {
            if (ChargedEnderMan.checkSpawnRules(ModEntities.CHARGED_ENDERMAN.get(), level, EntitySpawnReason.NATURAL, pos, level.getRandom())) {
                ok++;
            }
        }
        return ok;
    }

    private static int monsterRuleChances(ServerLevel level, BlockPos pos) {
        int ok = 0;
        for (int i = 0; i < 400; i++) {
            if (net.minecraft.world.entity.monster.Monster.checkMonsterSpawnRules(ModEntities.CHARGED_ENDERMAN.get(), level, EntitySpawnReason.NATURAL, pos, level.getRandom())) {
                ok++;
            }
        }
        return ok;
    }

    /** Counts the twisted wood, and the oak planks still standing, in the top blocks of each column in a box. */
    private static String countWood(ServerLevel level, BlockPos center, int rx, int rz) {
        if (center == null) {
            return "(no barn)";
        }
        int logs = 0;
        int timber = 0;
        int planks = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = center.getX() - rx; x <= center.getX() + rx; x++) {
            for (int z = center.getZ() - rz; z <= center.getZ() + rz; z++) {
                if (!level.hasChunk(x >> 4, z >> 4)) {
                    continue;
                }
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                for (int y = top; y >= top - 16; y--) {
                    BlockState s = level.getBlockState(p.set(x, y, z));
                    if (s.is(ModBlocks.TWISTED_LOG.get())) {
                        logs++;
                    } else if (s.is(ModBlocks.TWISTED_TIMBER.get())) {
                        timber++;
                    } else if (s.is(Blocks.OAK_PLANKS)) {
                        planks++;
                    }
                }
            }
        }
        return String.format("twistedLogs=%d twistedTimber=%d oakPlanksStanding=%d", logs, timber, planks);
    }

    /**
     * Tears an imaginary wooden block away from the middle of a little rig of blocks, many times
     * over, and reports what became of its neighbours: in a shielded chunk, after a stone block,
     * and after a wooden one.
     */
    private static void twistTest(ServerLevel level) {
        BlockPos at = controller.above(8).offset(-4, 0, -3);
        Runnable reset = () -> {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(at.east(), Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, net.minecraft.core.Direction.Axis.X), Block.UPDATE_ALL);
            level.setBlock(at.west(), Blocks.BIRCH_LOG.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(at.above(), Blocks.OAK_PLANKS.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(at.below(), Blocks.SPRUCE_PLANKS.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(at.north(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(at.south(), Blocks.GLASS.defaultBlockState(), Block.UPDATE_ALL);
        };
        Consumer<String> report = what -> LOG.info("[autotest] twist test, {}: east={} west={} up={} down={} north={} south={}", what,
            describe(level, at.east()), describe(level, at.west()), describe(level, at.above()), describe(level, at.below()),
            describe(level, at.north()), describe(level, at.south()));
        reset.run();
        for (int i = 0; i < 40; i++) {
            Remnants.twistWoodAround(level, at, Blocks.OAK_PLANKS.defaultBlockState(), level.getRandom());
        }
        report.accept("wood torn away in a clear-skies (shielded) chunk");
        setControllerMode(level, WeatherMode.OFF);
        reset.run();
        for (int i = 0; i < 40; i++) {
            Remnants.twistWoodAround(level, at, Blocks.STONE.defaultBlockState(), level.getRandom());
        }
        report.accept("stone torn away");
        for (int i = 0; i < 40; i++) {
            Remnants.twistWoodAround(level, at, Blocks.OAK_PLANKS.defaultBlockState(), level.getRandom());
        }
        report.accept("wood torn away");
        for (BlockPos p : new BlockPos[]{at.east(), at.west(), at.above(), at.below(), at.north(), at.south()}) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    private static String describe(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        String name = s.getBlock().builtInRegistryHolder().key().identifier().getPath();
        return s.getOptionalValue(RotatedPillarBlock.AXIS).map(axis -> name + "[" + axis.getSerializedName() + "]").orElse(name);
    }

    /** Logs what the twisted blocks drop when mined with an axe, and with a silk touch axe. */
    private static void dropTest(ServerLevel level) {
        Holder<Enchantment> silk = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH);
        ItemStack axe = new ItemStack(Items.IRON_AXE);
        ItemStack silkAxe = new ItemStack(Items.IRON_AXE);
        silkAxe.enchant(silk, 1);
        for (Block block : new Block[]{ModBlocks.TWISTED_LOG.get(), ModBlocks.TWISTED_TIMBER.get(), ModBlocks.TWISTED_PLANKS.get()}) {
            BlockState state = block.defaultBlockState();
            LOG.info("[autotest] {} drops {} (axe), {} (silk touch axe)", block.builtInRegistryHolder().key().identifier().getPath(),
                Block.getDrops(state, level, controller, null, null, axe), Block.getDrops(state, level, controller, null, null, silkAxe));
        }
    }

    /** A row of the twisted blocks on a stone slab, for a screenshot of their textures. */
    private static void buildTwistedDisplay(ServerLevel level) {
        BlockPos base = controller.offset(-6, 0, 4);
        BlockPos.betweenClosed(base.offset(0, -1, -2), base.offset(5, -1, 2)).forEach(p -> level.setBlock(p, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL));
        BlockPos.betweenClosed(base.offset(0, 0, -2), base.offset(5, 4, 2)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL));
        BlockState log = ModBlocks.TWISTED_LOG.get().defaultBlockState();
        level.setBlock(base, log, Block.UPDATE_ALL);
        level.setBlock(base.above(), log, Block.UPDATE_ALL);
        level.setBlock(base.east(), log.setValue(RotatedPillarBlock.AXIS, net.minecraft.core.Direction.Axis.X), Block.UPDATE_ALL);
        level.setBlock(base.east(2), log.setValue(RotatedPillarBlock.AXIS, net.minecraft.core.Direction.Axis.Z), Block.UPDATE_ALL);
        for (int i = 0; i < 2; i++) {
            level.setBlock(base.east(3).above(i), ModBlocks.TWISTED_TIMBER.get().defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(base.east(4).above(i), ModBlocks.TWISTED_PLANKS.get().defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(base.east(5).above(i), ModBlocks.TWISTED_PLANKS.get().defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    private static void start(Minecraft mc) {
        origin = mc.player.position();
        LOG.info("[autotest] in world at {}", origin);
        command(mc, "gamemode spectator @a");
        command(mc, "time set 7000");
        command(mc, "gamerule advance_time false");
        command(mc, "gamerule advance_weather false");
        command(mc, "weather clear");
        mc.options.hideGui = true;
        mc.options.renderDistance().set(10);

        double gx = origin.x;
        double gz = origin.z;
        STEPS.add(new Step("storms_00_setup", 80, null, m -> {
            double y = ground(m, gx, gz) + 20;
            return new double[]{gx, y, gz, gx, y, gz - 100};
        }));
        STEPS.add(new Step("storms_01_touchdown", 160,
            m -> {
                // A long wooden barn across the tornado's path, to be torn apart into twisted timber.
                int bx = (int) Math.floor(gx);
                int bz = (int) Math.floor(gz) - 70;
                int by = (int) ground(m, bx, bz);
                barn = new BlockPos(bx, by, bz);
                command(m, String.format("fill %d %d %d %d %d %d minecraft:oak_planks hollow", bx - 16, by, bz - 4, bx + 16, by + 4, bz + 4));
                command(m, String.format("fill %d %d %d %d %d %d minecraft:spruce_slab", bx - 16, by + 5, bz - 4, bx + 16, by + 5, bz + 4));
                command(m, "execute positioned " + gx + " " + ground(m, gx, gz) + " " + gz + " run storms tornado EF4 ~ ~ ~-260");
                onServer(m, level -> {
                    BlockPos at = BlockPos.containing(gx + 60, 0, gz + 20);
                    level.getChunkAt(at);
                    siren = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at);
                    level.setBlock(siren.below(), Blocks.STONE_BRICKS.defaultBlockState(), Block.UPDATE_ALL);
                    level.setBlock(siren, ModBlocks.TORNADO_SIREN.get().defaultBlockState(), Block.UPDATE_ALL);
                    LOG.info("[autotest] tornado siren placed at {}", siren);
                });
            },
            m -> {
                double y = ground(m, gx, gz) + 45;
                TornadoState t = tornado();
                if (t == null) {
                    return new double[]{gx, y, gz, gx, y, gz - 100};
                }
                return new double[]{gx, y, gz, t.x, t.groundY + t.height() * 0.4, t.z};
            }));
        STEPS.add(new Step("storms_02_approaching", 220, null, m -> {
            double y = ground(m, gx, gz) + 45;
            TornadoState t = tornado();
            if (t == null) {
                return null;
            }
            return new double[]{gx, y, gz, t.x, t.groundY + t.height() * 0.4, t.z};
        }));
        // The siren, wailing, with the tornado behind it.
        STEPS.add(new Step("storms_02b_siren", 30, m -> onServer(m, level -> logSiren(level, "tornado near")), m -> {
            TornadoState t = tornado();
            if (siren == null || t == null) {
                return null;
            }
            double dx = siren.getX() + 0.5 - t.x;
            double dz = siren.getZ() + 0.5 - t.z;
            double d = Math.max(1.0, Math.hypot(dx, dz));
            double cx = siren.getX() + 0.5 + dx / d * 3.2 + dz / d * 1.2;
            double cz = siren.getZ() + 0.5 + dz / d * 3.2 - dx / d * 1.2;
            return new double[]{cx, siren.getY() + 1.6, cz, siren.getX() + 0.5, siren.getY() + 0.7, siren.getZ() + 0.5};
        }));
        STEPS.add(new Step("storms_03_side_far", 120, null, side(230, 8, 0.4)));
        STEPS.add(new Step("storms_04_side_near", 100, null, side(80, 4, 0.35)));
        // Raised high enough to see the whole funnel over the hills, near and far.
        STEPS.add(new Step("storms_04b_funnel_view", 60, null, side(140, 30, 0.45)));
        STEPS.add(new Step("storms_04c_funnel_far", 60, null, side(320, 50, 0.4)));
        // Fewer, more opaque sprites, as drawn with a shader pack on, then the full number again, each
        // built up afresh from the same view so the two can be compared.
        STEPS.add(new Step("storms_04d_shader_detail", 220, m -> {
            ShaderCompat.previewShaderPackDetail(true);
            freshStormParticles(m);
        }, side(140, 30, 0.45)));
        STEPS.add(new Step("storms_04e_full_detail", 220, m -> {
            ShaderCompat.previewShaderPackDetail(false);
            freshStormParticles(m);
        }, side(140, 30, 0.45)));
        STEPS.add(new Step("storms_05_debris_cloud", 90, null, m -> {
            TornadoState t = tornado();
            if (t == null) {
                return null;
            }
            double d = Math.max(18.0, t.coreRadius * 2.6);
            double cx = t.x - t.vx / Math.max(0.1, t.translationSpeed()) * d;
            double cz = t.z - t.vz / Math.max(0.1, t.translationSpeed()) * d;
            double cy = Math.max(ground(m, cx, cz), t.groundY) + 3;
            return new double[]{cx, cy, cz, t.x, t.groundY + 14, t.z};
        }));
        STEPS.add(new Step("storms_06_supercell", 140, null, m -> {
            StormState s = storm();
            if (s == null) {
                return null;
            }
            s.stormPoint(-120, -420, POINT);
            double cy = ground(m, POINT[0], POINT[1]) + 35;
            s.stormPoint(40, 0, AXIS);
            return new double[]{POINT[0], cy, POINT[1], AXIS[0], s.cloudBaseY - 10, AXIS[1]};
        }));
        STEPS.add(new Step("storms_07_rain_core", 120, null, m -> {
            StormState s = storm();
            if (s == null) {
                return null;
            }
            double sc = s.radius / 220.0;
            s.stormPoint(95 * sc, 55 * sc, POINT);
            double cy = ground(m, POINT[0], POINT[1]) + 2;
            TornadoState t = tornado();
            double lx = t != null ? t.x : s.x;
            double lz = t != null ? t.z : s.z;
            return new double[]{POINT[0], cy, POINT[1], lx, cy + 10, lz};
        }));
        STEPS.add(new Step("storms_07b_hail_core", 140,
            m -> onServer(m, level -> {
                StormState s = StormManager.get(level).storms().stream().findFirst().orElse(null);
                if (s != null) {
                    double sc = s.radius / 220.0;
                    s.stormPoint(95 * sc, 55 * sc, POINT);
                    BlockPos core = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, BlockPos.containing(POINT[0], 0, POINT[1]));
                    LOG.info("[autotest] rain core: stormRain={} catchStormRain={}", String.format("%.2f",
                        StormManager.get(level).rainAt(POINT[0], POINT[1])), LocalPrecipitation.canCatchStormRain(level, core.above()));
                }
            }),
            m -> {
                StormState s = storm();
                if (s == null) {
                    return null;
                }
                double sc = s.radius / 220.0;
                s.stormPoint(48 * sc, 30 * sc, POINT);
                double cy = ground(m, POINT[0], POINT[1]) + 3;
                s.stormPoint(48 * sc + 10, 30 * sc + 6, AXIS);
                return new double[]{POINT[0], cy, POINT[1], AXIS[0], cy - 3, AXIS[1]};
            }));
        STEPS.add(new Step("storms_08_damage_path", 120, null, m -> {
            TornadoState t = tornado();
            if (t == null) {
                return null;
            }
            double sp = Math.max(0.1, t.translationSpeed());
            double bx = t.x - t.vx / sp * 140;
            double bz = t.z - t.vz / sp * 140;
            double cy = Math.max(ground(m, bx, bz), t.groundY) + 70;
            double lx = t.x - t.vx / sp * 60;
            double lz = t.z - t.vz / sp * 60;
            return new double[]{bx, cy, bz, lx, t.groundY, lz};
        }));
        STEPS.add(new Step("storms_09_dusk", 140, m -> command(m, "time set 12600"), side(160, 6, 0.4)));
        // Counted once the camera (and so the loaded chunks) has moved to the barn.
        STEPS.add(new Step("storms_09b_barn_ruins", 80, m -> command(m, "time set 6000"), atTick(60, m -> onServer(m, level -> {
            LOG.info("[autotest] what the tornado left of the barn: {}", countWood(level, barn, 20, 8));
            LOG.info("[autotest] within 64 blocks of the barn (trees included): {}", countWood(level, barn, 64, 64));
        }), m -> {
            if (barn == null) {
                return null;
            }
            double cx = barn.getX() + 14.5;
            double cz = barn.getZ() + 15.5;
            double cy = Math.max(ground(m, cx, cz), barn.getY()) + 9;
            return new double[]{cx, cy, cz, barn.getX() + 2.5, barn.getY() + 2, barn.getZ() + 0.5};
        })));

        // Shelter: a cow in an obsidian hut on the tornado's path, and one out in the open beside it.
        STEPS.add(new Step("storms_09c_shelter", 260, m -> onServer(m, level -> buildShelterTest(level)), m -> {
            if (hut == null) {
                return null;
            }
            double cx = hut.getX() + 0.5 + hutSide[0] * 34.0;
            double cz = hut.getZ() + 0.5 + hutSide[1] * 34.0;
            double cy = Math.max(ground(m, cx, cz), hut.getY()) + 14;
            return new double[]{cx, cy, cz, hut.getX() + 0.5, hut.getY() + 1.5, hut.getZ() + 0.5};
        }));
        STEPS.add(new Step("storms_09d_shelter_check", 1, m -> onServer(m, level -> checkShelterTest(level)), null));

        // The funnel ride: cows in the tornado's path are carried up the funnel and thrown out of the top.
        STEPS.add(new Step("storms_09e_ride", 170, m -> onServer(m, level -> placeRiders(level)), m -> {
            onServer(m, AutoTest::trackRiders);
            return riderCamera(m);
        }));
        STEPS.add(new Step("storms_09f_ride_thrown", 100, null, m -> {
            onServer(m, AutoTest::trackRiders);
            return riderCamera(m);
        }));
        STEPS.add(new Step("storms_09g_ride_check", 1, m -> onServer(m, level -> checkRiders(level)), null));

        // A player in survival flying the way creative players do (with a mod's flight): the wind
        // carries them off, and with affectFlyingPlayers off it leaves them be.
        STEPS.add(new Step("storms_09h_flying_push", 50, m -> onServer(m, level -> startFlyer(level, true)), null));
        STEPS.add(new Step("storms_09i_flying_still", 50, m -> onServer(m, level -> {
            logFlyer(level, "affectFlyingPlayers=true");
            startFlyer(level, false);
        }), m -> {
            // The client keeps the speed the last test gave it through the teleport: stop it, and
            // measure from where it stands once stopped.
            if (stepTick <= 4) {
                m.player.setDeltaMovement(Vec3.ZERO);
            }
            if (stepTick == 4 && flyerStart != null) {
                onServer(m, level -> flyerStart = level.getServer().getPlayerList().getPlayers().get(0).position());
            }
            return null;
        }));
        STEPS.add(new Step("storms_09j_flying_check", 1, m -> onServer(m, level -> {
            logFlyer(level, "affectFlyingPlayers=false");
            endFlyer(level);
        }), null));

        // Underground: a dropped item and the player in a sealed tunnel fifteen blocks down,
        // beside a tornado, and an item on the surface above them. The wind reaches only the one up top.
        STEPS.add(new Step("storms_09k_underground", 60, m -> {
            playerUnderStart = null;
            underArrived = false;
            onServer(m, AutoTest::buildUndergroundTest);
        }, m -> {
            // How fast the player was still going, on their own client, when they reached the
            // tunnel: stopped until then, so the flying test's speed doesn't carry them on.
            Vec3 start = playerUnderStart;
            if (!underArrived) {
                m.player.setDeltaMovement(Vec3.ZERO);
            }
            if (start != null && !underArrived && m.player.position().distanceTo(start) < 1.5) {
                underArrived = true;
                LOG.info("[autotest] underground test: the player reached the tunnel on their own client going {} blocks a tick",
                    String.format("%.2f", m.player.getDeltaMovement().horizontalDistance()));
            }
            return null;
        }));
        STEPS.add(new Step("storms_09l_underground_check", 1, m -> onServer(m, AutoTest::checkUndergroundTest), null));

        // Weather controller: a rain chunk in a dry world, then a clear chunk in a world-wide storm.
        if (System.getenv("STORMS_AUTOTEST_QUICK") != null) {
            STEPS.removeIf(st -> !st.name().equals("storms_00_setup"));
            LOG.info("[autotest] quick run: skipping the tornado steps");
        }

        STEPS.add(new Step("storms_10_controller_rain_outside", 200, m -> {
            command(m, "storms clear");
            command(m, "time set 6000");
            command(m, "weather clear");
            onServer(m, level -> {
                logSiren(level, "storms cleared");
                LOG.info("[autotest] hailstones on the ground after the tornado: {}", countItems(level, ModItems.HAILSTONE.get()));
                for (String id : new String[]{"storm_core", "weather_controller", "twisted_planks", "tornado_siren"}) {
                    ResourceKey<Recipe<?>> key = ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath(Storms.MODID, id));
                    LOG.info("[autotest] recipe storms:{} present={}", id, level.getServer().getRecipeManager().byKey(key).isPresent());
                }
                BlockPos column = BlockPos.containing(gx, 0, gz);
                BlockPos middle = new BlockPos((column.getX() & ~15) + 8, 0, (column.getZ() & ~15) + 8);
                level.getChunkAt(middle);
                controller = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, middle);
                level.setBlock(controller, ModBlocks.WEATHER_CONTROLLER.get().defaultBlockState(), Block.UPDATE_ALL);
                setControllerMode(level, WeatherMode.RAIN);
                LOG.info("[autotest] controller at {}", controller);
                checkRain(level, "rain chunk, dry world");
            });
        }, m -> {
            if (controller == null) {
                return null;
            }
            // Just outside the rained-on chunk, above it, looking back across its edge.
            double cx = (controller.getX() & ~15) + 16 + 3.0;
            double cz = controller.getZ() + 5.5;
            double cy = Math.max(ground(m, cx, cz), controller.getY()) + 7;
            return new double[]{cx, cy, cz, controller.getX() + 0.5, controller.getY(), controller.getZ() + 0.5};
        }));
        STEPS.add(new Step("storms_11_controller_rain", 140, null, controllerCloseUp(3.5, 4.5)));
        STEPS.add(new Step("storms_12_controller_thunder", 160, m -> onServer(m, level -> {
            logSiren(level, "15 seconds after the storms cleared");
            setControllerMode(level, WeatherMode.THUNDER);
            checkRain(level, "thunder chunk, dry world");
            tryBottleRain(m, level);
        }), controllerCloseUp(-4.0, 3.0)));
        STEPS.add(new Step("storms_13_controller_clear", 220, m -> {
            command(m, "weather thunder");
            onServer(m, level -> setControllerMode(level, WeatherMode.CLEAR));
        }, m -> {
            if (controller == null) {
                return null;
            }
            double cx = (controller.getX() & ~15) + 12.5;
            double cz = controller.getZ() + 0.5;
            double cy = ground(m, cx, cz) + 2;
            return new double[]{cx, cy, cz, cx + 20, cy + 2, cz + 4};
        }));
        STEPS.add(new Step("storms_14_controller_check", 1, m -> onServer(m, level -> checkRain(level, "clear chunk, world-wide thunderstorm")), null));

        // Twisted wood: how tearing wood away twists its neighbours, what the blocks drop, how they look.
        STEPS.add(new Step("storms_14b_twisted_wood", 80, m -> {
            command(m, "weather clear");
            onServer(m, level -> {
                twistTest(level);
                dropTest(level);
                buildTwistedDisplay(level);
            });
        }, m -> {
            if (controller == null) {
                return null;
            }
            double cx = controller.getX() - 3.5;
            double cz = controller.getZ() + 8.5;
            return new double[]{cx, controller.getY() + 2.2, cz, cx, controller.getY() + 0.9, controller.getZ() + 4.5};
        }));

        // The controller's screen: open it, hover a card, pick a weather, call a tornado (two clicks).
        STEPS.add(new Step("storms_15_controller_gui", 60, m -> {
            command(m, "weather clear");
            command(m, "gamemode creative @a");
        },
            atTick(20, AutoTest::openController, controllerCloseUp(2.5, 3.0))));
        STEPS.add(new Step("storms_16_controller_gui_hover", 30, m -> {
            WeatherControllerScreen screen = controllerScreen(m);
            if (screen != null) {
                double[] at = controlAt(screen, WeatherMode.THUNDER.ordinal());
                hover(m, at[0], at[1]);
            }
        }, controllerCloseUp(2.5, 3.0)));
        // Storms that can't come here are greyed out, and hovering one says why.
        STEPS.add(new Step("storms_16a_controller_gui_greyed", 30, m -> {
            logScreenSurvey(m, "at the controller");
            hoverControl(m, WeatherControllerScreen.TILES + CalledStorm.BLIZZARD.ordinal());
        }, controllerCloseUp(2.5, 3.0)));
        // Every description fits above the storm tiles, and the hurricane's (the longest) stays clear of them.
        STEPS.add(new Step("storms_16a_controller_gui_hurricane", 30, m -> {
            checkControllerTexts(m);
            hoverControl(m, WeatherControllerScreen.TILES + CalledStorm.HURRICANE.ordinal());
        }, controllerCloseUp(2.5, 3.0)));
        // An earthquake can strike anywhere: pick one, and the strongest magnitude.
        STEPS.add(new Step("storms_16a_controller_gui_quake", 30, m -> {
            click(m, WeatherControllerScreen.TILES + CalledStorm.EARTHQUAKE.ordinal());
            int m10 = WeatherControllerScreen.CHIPS + CalledStorm.MAGNITUDES.length - 1;
            click(m, m10);
            hoverControl(m, m10);
        }, controllerCloseUp(2.5, 3.0)));
        // Back to tornadoes: pick EF5 from the strength chips; hovering a chip describes the rating.
        STEPS.add(new Step("storms_16b_controller_gui_ef5", 30, m -> {
            click(m, WeatherControllerScreen.TILES + CalledStorm.TORNADO.ordinal());
            int ef5 = WeatherControllerScreen.CHIPS + EnhancedFujita.EF5.ordinal();
            click(m, ef5);
            WeatherControllerScreen screen = controllerScreen(m);
            if (screen != null) {
                double[] at = controlAt(screen, ef5);
                hover(m, at[0], at[1]);
            }
        }, controllerCloseUp(2.5, 3.0)));
        STEPS.add(new Step("storms_17_controller_gui_click", 40, m -> {
            click(m, WeatherMode.RAIN.ordinal());
            click(m, TORNADO_BUTTON);
        }, controllerCloseUp(2.5, 3.0)));
        STEPS.add(new Step("storms_18_controller_gui_check", 20, m -> {
            onServer(m, level -> {
                logController(level, "after clicking Rain and the tornado button once");
                stormsBeforeCall = StormManager.get(level).storms().size();
            });
            click(m, TORNADO_BUTTON);
        }, null));
        STEPS.add(new Step("storms_19_called_tornado", 320, m -> {
            onServer(m, level -> {
                logController(level, "after the second click");
                LOG.info("[autotest] tornado called: {} (storms before={}, after={})",
                    StormManager.get(level).storms().size() > stormsBeforeCall, stormsBeforeCall, StormManager.get(level).storms().size());
                for (StormState s : StormManager.get(level).storms()) {
                    if (s.tornado != null) {
                        TornadoState t = s.tornado;
                        LOG.info("[autotest] called tornado: peakRating={} peakGroundWind={} distance={} expected={} heading={}",
                            t.peakRating(), (int) (t.peakVMax + t.translationSpeed()),
                            (int) Math.hypot(t.x - controller.getX() - 0.5, t.z - controller.getZ() - 0.5),
                            (int) WeatherControllerBlock.touchdownDistance(t.peakRating(), StormsConfig.SERVER.sizeMultiplier.get()),
                            String.format("%.0f", Math.toDegrees(Math.atan2(t.vz, t.vx))));
                    }
                }
                setControllerMode(level, WeatherMode.CLEAR);
            });
            m.player.closeContainer();
            command(m, "gamemode spectator @a");
        }, m -> {
            if (controller == null || nearestTornado() == null) {
                return null;
            }
            // The tornado lands far away: watch from 130 blocks short of it, on the controller's side.
            TornadoState t = nearestTornado();
            double dx = controller.getX() + 0.5 - t.x;
            double dz = controller.getZ() + 0.5 - t.z;
            double d = Math.max(1.0, Math.hypot(dx, dz));
            double cx = t.x + dx / d * Math.min(d, 130.0);
            double cz = t.z + dz / d * Math.min(d, 130.0);
            double cy = Math.max(ground(m, cx, cz), t.groundY) + 18;
            double ly = t.groundY + t.height() * 0.35;
            t.axisCenter(ly, AXIS);
            return new double[]{cx, cy, cz, AXIS[0], ly, AXIS[1]};
        }));

        // A weather radar beside the controller, with a redstone lamp wired to its warning signal.
        // The tornado just called is inside its warning range.
        STEPS.add(new Step("storms_19b_radar_block", 70, m -> onServer(m, level -> {
            radar = groundNear(level, 3, 0);
            level.setBlock(radar, ModBlocks.WEATHER_RADAR.get().defaultBlockState().setValue(WeatherRadarBlock.FACING, Direction.SOUTH),
                Block.UPDATE_ALL);
            level.setBlock(radar.east(), Blocks.REDSTONE_LAMP.defaultBlockState(), Block.UPDATE_ALL);
            LOG.info("[autotest] radar placed at {}", radar);
        }), radarCloseUp()));
        STEPS.add(new Step("storms_19c_radar_screen", 50, m -> {
            onServer(m, level -> {
                BlockState state = level.getBlockState(radar);
                TornadoState t = dev.storms.sim.Radar.nearestTornado(StormManager.get(level).storms(), radar.getX() + 0.5, radar.getZ() + 0.5);
                LOG.info("[autotest] radar: warning={} power={} lampLit={} nearestTornado={} warningRange={}",
                    state.getValue(WeatherRadarBlock.WARNING), state.getValue(WeatherRadarBlock.POWER),
                    level.getBlockState(radar.east()).getValue(RedstoneLampBlock.LIT),
                    t == null ? "none" : (int) Math.hypot(t.x - radar.getX() - 0.5, t.z - radar.getZ() - 0.5),
                    StormsConfig.SERVER.radarWarningRange.get());
            });
            WeatherRadarScreen screen = new WeatherRadarScreen(radar);
            m.setScreen(screen);
            screen.setView(false, 1);
        }, atTick(30, AutoTest::hoverRadarTornado, radarCloseUp())));
        STEPS.add(new Step("storms_19d_radar_wind", 50, m -> {
            if (m.screen instanceof WeatherRadarScreen screen) {
                screen.setView(true, 1);
            } else {
                LOG.warn("[autotest] radar screen is not open (screen={})", m.screen);
            }
        }, atTick(30, AutoTest::hoverRadarTornado, radarCloseUp())));
        STEPS.add(new Step("storms_19e_radar_closed", 20, m -> m.setScreen(null), null));
        // The controller calls up each kind of storm that suits its chunk, and refuses the rest.
        STEPS.add(new Step("storms_19e_controller_calls", 20, m -> onServer(m, level -> {
            StormManager.get(level).clear();
            dev.storms.server.QuakeManager.get(level).clear();
            logSurvey(level, controller, "at the controller");
            logDimensions(level);
            double wind = StormManager.get(level).prevailingHeading();
            LOG.info("[autotest] prevailing wind at game time {}: storms moving {} ({} degrees)", level.getGameTime(),
                StormManager.compass(Math.cos(wind), Math.sin(wind)), Math.round(Math.toDegrees(wind)));
            callFromController(level, controller, CalledStorm.SUPERCELL, CalledStorm.RAINSTORM, CalledStorm.BLIZZARD,
                CalledStorm.SANDSTORM, CalledStorm.EARTHQUAKE);
            // With the storms cleared away, so they don't fill the dimension.
            StormManager.get(level).clear();
            callFromController(level, controller, CalledStorm.TORNADO);
            StormManager.get(level).clear();
            dev.storms.server.QuakeManager.get(level).clear();
        }), null));

        // Snow: a controller held in a snowstorm, then a blizzard sweeping over the same place.
        STEPS.add(new Step("storms_19f_controller_snow", 240, m -> {
            command(m, "storms clear");
            command(m, "weather clear");
            onServer(m, level -> {
                setControllerMode(level, WeatherMode.SNOW);
                checkRain(level, "snow chunk, dry world");
            });
        }, m -> {
            if (controller == null) {
                return null;
            }
            // Standing in a corner of the snowstorm chunk, looking across it at the controller.
            double cx = (controller.getX() & ~15) + 1.5;
            double cz = (controller.getZ() & ~15) + 14.5;
            double cy = ground(m, cx, cz) + 1.6;
            return new double[]{cx, cy, cz, controller.getX() + 0.5, controller.getY() + 0.5, controller.getZ() + 0.5};
        }));
        STEPS.add(new Step("storms_19g_controller_snow_gui", 40, m -> {
            onServer(m, level -> LOG.info("[autotest] snowstorm chunk after {} ticks: {}", 240, snowIn(level, controller, 8)));
            command(m, "gamemode creative @a");
            openController(m);
        }, atTick(20, m -> {
            WeatherControllerScreen screen = controllerScreen(m);
            if (screen != null) {
                double[] at = controlAt(screen, WeatherMode.SNOW.ordinal());
                hover(m, at[0], at[1]);
            }
        }, controllerCloseUp(2.5, 3.0))));
        STEPS.add(new Step("storms_19h_blizzard_inside", 400, m -> {
            m.player.closeContainer();
            command(m, "gamemode spectator @a");
            onServer(m, level -> {
                setControllerMode(level, WeatherMode.OFF);
                // A grown blizzard whose heaviest snow is over the controller, moving east-south-east.
                double heading = Math.PI / 8.0;
                StormState b = StormManager.get(level).createBlizzard(controller.getX(), controller.getZ(), heading);
                b.x -= Math.cos(heading) * (0.1 * b.radius + 60.0);
                b.z -= Math.sin(heading) * (0.1 * b.radius + 60.0);
                b.phase = dev.storms.sim.StormPhase.MATURE;
                b.phaseDuration = 1_000_000;
                b.intensity = 0.9;
                LOG.info("[autotest] blizzard {} at ({}, {}) radius={} base={} snowAtController={}", b.id, (int) b.x, (int) b.z,
                    (int) b.radius, (int) b.cloudBaseY, String.format("%.2f", b.rainAt(controller.getX(), controller.getZ())));
            });
        }, m -> {
            if (controller == null) {
                return null;
            }
            // On the ground beside the controller, looking out over open country.
            double cx = controller.getX() + 6.5;
            double cz = controller.getZ() - 4.5;
            double cy = ground(m, cx, cz) + 1.6;
            return new double[]{cx, cy, cz, cx + 30, cy + 1, cz + 12};
        }));
        STEPS.add(new Step("storms_19i_blizzard_radar", 50, m -> {
            onServer(m, level -> {
                BlockPos at = groundNear(level, 9, -6);
                LOG.info("[autotest] under the blizzard: precipitationAt={} biome={} snow near controller={} stormy={}",
                    level.precipitationAt(at), level.getBiome(at).value().getPrecipitationAt(at, level.getSeaLevel()),
                    snowIn(level, controller, 40), dev.storms.weather.LocalPrecipitation.isStormyAt(level, at));
            });
            WeatherRadarScreen screen = new WeatherRadarScreen(radar);
            m.setScreen(screen);
            screen.setView(false, 1);
        }, radarCloseUp()));
        STEPS.add(new Step("storms_19j_blizzard_outside", 160, m -> m.setScreen(null), m -> {
            StormState b = storm();
            if (b == null) {
                return null;
            }
            // Beyond its upwind edge, looking at the snow deck and curtains coming in.
            double[] f = new double[2];
            b.forward(f);
            double cx = b.x - f[0] * (b.radius + 120.0) + f[1] * 60.0;
            double cz = b.z - f[1] * (b.radius + 120.0) - f[0] * 60.0;
            double cy = ground(m, cx, cz) + 22;
            return new double[]{cx, cy, cz, b.x, b.cloudBaseY - 12, b.z};
        }));

        // An ordinary rain storm grown over the controller: from under it, on the radar, and from outside.
        STEPS.add(new Step("storms_19k_rainstorm_under", 240, m -> {
            command(m, "storms clear");
            onServer(m, level -> {
                double heading = -Math.PI / 6.0;
                StormState r = StormManager.get(level).createRainstorm(controller.getX(), controller.getZ(), heading);
                r.phase = dev.storms.sim.StormPhase.MATURE;
                r.phaseDuration = 1_000_000;
                r.intensity = 0.9;
                LOG.info("[autotest] rain storm {} at ({}, {}) radius={} base={} thundery={} rainAtController={}", r.id, (int) r.x, (int) r.z,
                    (int) r.radius, (int) r.cloudBaseY, r.thundery(), String.format("%.2f", r.rainAt(controller.getX(), controller.getZ())));
            });
        }, m -> {
            if (controller == null) {
                return null;
            }
            double cx = controller.getX() + 6.5;
            double cz = controller.getZ() - 4.5;
            double cy = ground(m, cx, cz) + 1.6;
            return new double[]{cx, cy, cz, cx + 30, cy + 4, cz + 12};
        }));
        STEPS.add(new Step("storms_19l_rainstorm_radar", 50, m -> {
            onServer(m, level -> {
                BlockPos at = groundNear(level, 9, -6);
                StormState r = StormManager.get(level).storms().stream().findFirst().orElse(null);
                LOG.info("[autotest] under the rain storm: precipitationAt={} stormy={} catchStormRain={} hail={} tornado={} kind={}",
                    level.precipitationAt(at), dev.storms.weather.LocalPrecipitation.isStormyAt(level, at),
                    dev.storms.weather.LocalPrecipitation.canCatchStormRain(level, at),
                    String.format("%.2f", StormManager.get(level).hailAt(at.getX(), at.getZ())), r == null ? null : r.tornado,
                    r == null ? null : r.kind);
            });
            WeatherRadarScreen screen = new WeatherRadarScreen(radar);
            m.setScreen(screen);
            screen.setView(false, 1);
        }, radarCloseUp()));
        STEPS.add(new Step("storms_19m_rainstorm_outside", 160, m -> m.setScreen(null), m -> {
            StormState r = storm();
            if (r == null) {
                return null;
            }
            double[] f = new double[2];
            r.forward(f);
            double cx = r.x + f[0] * (r.radius + 160.0) + f[1] * 80.0;
            double cz = r.z + f[1] * (r.radius + 160.0) - f[0] * 80.0;
            double cy = ground(m, cx, cz) + 18;
            return new double[]{cx, cy, cz, r.x, r.cloudBaseY - 25, r.z};
        }));
        // Natural spawning with the chance turned up: rain storms form alongside the supercells.
        STEPS.add(new Step("storms_19n_natural_storms", 640, m -> {
            command(m, "storms clear");
            command(m, "gamemode creative @a");
            onServer(m, level -> {
                naturalChance = StormsConfig.SERVER.spawnChanceClear.get();
                StormsConfig.SERVER.spawnChanceClear.set(1.0);
            });
        }, null));
        STEPS.add(new Step("storms_19o_natural_check", 1, m -> {
            command(m, "gamemode spectator @a");
            onServer(m, level -> {
                StormsConfig.SERVER.spawnChanceClear.set(naturalChance);
                java.util.Map<String, Integer> kinds = new java.util.TreeMap<>();
                for (StormState s : StormManager.get(level).storms()) {
                    kinds.merge(s.kind.id(), 1, Integer::sum);
                }
                LOG.info("[autotest] natural storms after 30 seconds at full chance: {} (max {} of each)", kinds,
                    StormsConfig.SERVER.maxStormsPerDimension.get());
            });
        }, null));

        // A sand storm: its wall coming in, seen side on, from inside it, and on the radar.
        STEPS.add(new Step("storms_19p_sandstorm_coming", 120, m -> {
            command(m, "storms clear");
            onServer(m, level -> {
                setControllerMode(level, WeatherMode.OFF);
                // Moving east, its wall 230 blocks west of the controller.
                StormState d = StormManager.get(level).createSandstorm(controller.getX(), controller.getZ(), 0.0);
                d.x -= d.dustFront(0) + 230.0;
                d.phase = dev.storms.sim.StormPhase.MATURE;
                d.phaseDuration = 1_000_000;
                d.intensity = 0.95;
                LOG.info("[autotest] sand storm {} at ({}, {}) radius={} top={} speed={} wall {} blocks west of the controller", d.id,
                    (int) d.x, (int) d.z, (int) d.radius, (int) d.cloudBaseY, String.format("%.1f", d.speed()),
                    (int) (controller.getX() - d.x - d.dustFront(0)));
            });
        }, m -> {
            StormState d = storm();
            if (controller == null || d == null) {
                return null;
            }
            // Up above the land east of the controller, looking west at the wall rolling in.
            double cx = controller.getX() + 20.5;
            double cz = controller.getZ() + 0.5;
            double cy = ground(m, cx, cz) + 30;
            return new double[]{cx, cy, cz, d.x + d.dustFront(0), cy - 4, cz};
        }));
        STEPS.add(new Step("storms_19q_sandstorm_side", 60, null, m -> {
            StormState d = storm();
            if (controller == null || d == null) {
                return null;
            }
            // From the same place, looking along the wall's face as it sweeps back into the distance.
            double cx = controller.getX() + 20.5;
            double cz = controller.getZ() + 0.5;
            double cy = ground(m, cx, cz) + 30;
            d.stormPoint(d.dustFront(0.45 * d.radius), 0.45 * d.radius, AXIS);
            return new double[]{cx, cy, cz, AXIS[0], d.cloudBaseY - 40, AXIS[1]};
        }));
        STEPS.add(new Step("storms_19r_sandstorm_inside", 200, m -> onServer(m, level -> {
            // The wall has passed over the controller and is 60 blocks beyond it.
            StormState d = StormManager.get(level).storms().stream().findFirst().orElse(null);
            if (d != null) {
                d.x = controller.getX() + 60.0 - d.dustFront(0);
                d.z = controller.getZ();
            }
        }), atTick(190, m -> {
            double[] w = dev.storms.client.LocalWeather.wind();
            LOG.info("[autotest] inside the sand storm: sandDust={} brownout={} wind={} m/s rain={} thunder={} particles={}",
                String.format("%.2f", dev.storms.client.LocalWeather.sandDust()), String.format("%.2f", dev.storms.client.LocalWeather.brownout()),
                String.format("%.1f", Math.hypot(w[0], w[2])), String.format("%.2f", m.level.getRainLevel(1.0F)),
                String.format("%.2f", m.level.getThunderLevel(1.0F)), m.particleEngine.countParticles());
        }, m -> {
            if (controller == null) {
                return null;
            }
            double cx = controller.getX() + 6.5;
            double cz = controller.getZ() - 4.5;
            double cy = ground(m, cx, cz) + 1.6;
            return new double[]{cx, cy, cz, cx + 30, cy + 3, cz + 8};
        })));
        STEPS.add(new Step("storms_19s_sandstorm_radar", 50, m -> {
            onServer(m, level -> {
                BlockPos at = groundNear(level, 9, -6);
                StormState d = StormManager.get(level).storms().stream().findFirst().orElse(null);
                LOG.info("[autotest] under the sand storm: precipitationAt={} stormy={} hail={} tornado={} kind={} thundery={}",
                    level.precipitationAt(at), dev.storms.weather.LocalPrecipitation.isStormyAt(level, at),
                    String.format("%.2f", StormManager.get(level).hailAt(at.getX(), at.getZ())), d == null ? null : d.tornado,
                    d == null ? null : d.kind, d == null ? null : d.thundery());
            });
            WeatherRadarScreen screen = new WeatherRadarScreen(radar);
            m.setScreen(screen);
            screen.setView(false, 1);
        }, radarCloseUp()));
        STEPS.add(new Step("storms_19t_sandstorm_behind", 120, m -> m.setScreen(null), m -> {
            StormState d = storm();
            if (d == null) {
                return null;
            }
            // Behind the storm, where the dust has thinned, looking after the wall as it goes.
            double[] p = new double[2];
            d.stormPoint(d.dustFront(0) - 1.5 * d.radius, 0.3 * d.radius, p);
            double cy = ground(m, p[0], p[1]) + 40;
            d.stormPoint(d.dustFront(0), 0.0, AXIS);
            return new double[]{p[0], cy, p[1], AXIS[0], cy - 5, AXIS[1]};
        }));
        // Sand storms form on their own over a desert.
        STEPS.add(new Step("storms_19u_desert", 40, m -> {
            command(m, "storms clear");
            command(m, "gamemode creative @a");
        }, atTick(30, m -> onServer(m, level -> {
            // Once the player is back at the controller and the land around it is loaded.
            BlockPos c = controller;
            controllerBiome = level.getBiome(c).unwrapKey().map(k -> k.identifier().toString()).orElse("minecraft:plains");
            int y = groundNear(level, 0, 0).getY();
            // Put the player there on the server too: the camera only moves it on the client, and a
            // long jump across the land can leave the server's copy stuck in the ground.
            for (ServerPlayer sp : level.players()) {
                sp.teleportTo(c.getX() + 0.5, y, c.getZ() + 0.5);
            }
            var server = level.getServer();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), String.format(
                "fillbiome %d %d %d %d %d %d minecraft:desert", c.getX() - 12, y - 8, c.getZ() - 12, c.getX() + 12, y + 30, c.getZ() + 12));
            LOG.info("[autotest] biome at the controller {} -> {}", controllerBiome,
                level.getBiome(c.atY(y + 2)).unwrapKey().map(k -> k.identifier().toString()).orElse("?"));
        }), AutoTest::atController)));
        // In the desert the controller offers sand storms, but no tornadoes, rain storms or blizzards.
        STEPS.add(new Step("storms_19u_desert_controller", 40, m -> {
            onServer(m, level -> {
                logSurvey(level, controller, "in the desert");
                callFromController(level, controller, CalledStorm.TORNADO, CalledStorm.SANDSTORM);
                StormManager.get(level).clear();
            });
            openController(m);
        }, atTick(25, m -> {
            logScreenSurvey(m, "in the desert");
            hoverControl(m, WeatherControllerScreen.TILES + CalledStorm.TORNADO.ordinal());
        }, controllerCloseUp(2.5, 3.0))));
        STEPS.add(new Step("storms_19u_desert_controller_closed", 2, m -> m.player.closeContainer(), AutoTest::atController));
        STEPS.add(new Step("storms_19u_natural_sandstorm", 640, m -> onServer(m, level -> {
            naturalChance = StormsConfig.SERVER.spawnChanceClear.get();
            StormsConfig.SERVER.spawnChanceClear.set(1.0);
        }), AutoTest::atController));
        STEPS.add(new Step("storms_19v_natural_sandstorm_check", 1, m -> {
            command(m, "gamemode spectator @a");
            onServer(m, level -> {
                StormsConfig.SERVER.spawnChanceClear.set(naturalChance);
                java.util.Map<String, Integer> kinds = new java.util.TreeMap<>();
                for (StormState s : StormManager.get(level).storms()) {
                    kinds.merge(s.kind.id(), 1, Integer::sum);
                }
                LOG.info("[autotest] natural storms over the desert after 32 seconds at full chance: {}", kinds);
                for (ServerPlayer sp : level.players()) {
                    BlockPos at = sp.blockPosition();
                    LOG.info("[autotest]   player {} at {} biome={} precipitation={} spectator={}", sp.getName().getString(), at,
                        level.getBiome(at).unwrapKey().map(k -> k.identifier().toString()).orElse("?"),
                        level.getBiome(at).value().getPrecipitationAt(at, level.getSeaLevel()), sp.isSpectator());
                }
                for (StormState s : StormManager.get(level).storms()) {
                    LOG.info("[autotest]   {} {} at ({}, {}) age={}", s.kind.id(), s.id, (int) s.x, (int) s.z, s.age);
                }
                BlockPos c = controller;
                int y = groundNear(level, 0, 0).getY();
                var server = level.getServer();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), String.format(
                    "fillbiome %d %d %d %d %d %d %s", c.getX() - 12, y - 8, c.getZ() - 12, c.getX() + 12, y + 30, c.getZ() + 12, controllerBiome));
            });
            command(m, "storms clear");
        }, null));
        // Hail plunges into water instead of bouncing off it.
        STEPS.add(new Step("storms_19w_hail_into_water", 50, m -> hailPool = null, atTick(15, m -> onServer(m, level -> {
            // Once the camera has brought the player back to the controller and its land is loaded.
            for (ServerPlayer sp : level.players()) {
                BlockPos at = groundNear(level, 0, 0);
                sp.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            }
            BlockPos pool = groundNear(level, -14, 10);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    level.setBlockAndUpdate(pool.offset(dx, -1, dz), Blocks.WATER.defaultBlockState());
                }
            }
            // The stone dropped for comparison must land on something solid.
            BlockPos dry = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, pool.offset(3, 0, 0)).below();
            if (!level.getFluidState(dry).isEmpty()) {
                level.setBlockAndUpdate(dry, Blocks.SAND.defaultBlockState());
            }
            hailPool = pool;
        }), atTick(35, AutoTest::dropHail, m -> {
            if (hailPool == null) {
                return atController(m);
            }
            double cx = hailPool.getX() + 4.5;
            double cy = hailPool.getY() + 2.5;
            double cz = hailPool.getZ() + 4.5;
            return new double[]{cx, cy, cz, hailPool.getX() + 0.5, hailPool.getY(), hailPool.getZ() + 0.5};
        }))));

        // A hurricane: its deck coming in, the eyewall, the eye, the radar, and coming ashore.
        STEPS.add(new Step("storms_19x_hurricane_coming", 160, m -> {
            command(m, "storms clear");
            onServer(m, level -> {
                setControllerMode(level, WeatherMode.OFF);
                // A category 4, its centre 900 blocks west of the controller, coming east.
                StormState h = StormManager.get(level).createHurricane(controller.getX() - 900.0, controller.getZ(), 0.0, 4);
                h.phase = dev.storms.sim.StormPhase.MATURE;
                h.phaseDuration = 1_000_000;
                h.intensity = 1.0;
                hurricanePeak = h.maxWind;
                LOG.info("[autotest] hurricane {} at ({}, {}) radius={} eyewall={} eye={} base={} speed={} peak={} m/s category={}",
                    h.id, (int) h.x, (int) h.z, (int) h.radius, (int) h.eyewallRadius(), (int) h.eyeRadius(), (int) h.cloudBaseY,
                    String.format("%.1f", h.speed()), String.format("%.1f", h.maxWind), h.category());
            });
        }, m -> {
            StormState h = storm();
            if (controller == null || h == null) {
                return null;
            }
            // High above the land at the edge of the storm, looking in toward its centre.
            double cx = controller.getX() + 0.5;
            double cz = controller.getZ() + 0.5;
            double cy = ground(m, cx, cz) + 30;
            return new double[]{cx, cy, cz, cx - 200, cy + 22, cz + 40};
        }));
        STEPS.add(new Step("storms_19x_hurricane_eyewall", 220, m -> onServer(m, level -> {
            // The controller just inside the eyewall, east of the eye.
            StormState h = StormManager.get(level).storms().stream().findFirst().orElse(null);
            if (h != null) {
                h.x = controller.getX() - 1.05 * h.eyewallRadius();
                h.z = controller.getZ();
                // Held still for the photographs, or its eye would cross the controller in a few seconds.
                h.vx = 0.0;
                h.vz = 0.0;
            }
        }), atTick(20, m -> onServer(m, level -> {
            for (ServerPlayer sp : level.players()) {
                BlockPos at = groundNear(level, 0, 0);
                sp.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            }
            plantsBefore = countPlants(level);
        }), atTick(210, m -> {
            double[] w = dev.storms.client.LocalWeather.wind();
            StormState h = storm();
            LOG.info("[autotest] in the eyewall: rain={} deluge={} wind={} m/s rainLevel={} thunder={} particles={} category={}",
                String.format("%.2f", h == null ? 0 : h.rainAt(m.gameRenderer.getMainCamera().position().x, m.gameRenderer.getMainCamera().position().z)),
                String.format("%.2f", dev.storms.client.LocalWeather.deluge()), String.format("%.1f", Math.hypot(w[0], w[2])),
                String.format("%.2f", m.level.getRainLevel(1.0F)), String.format("%.2f", m.level.getThunderLevel(1.0F)),
                m.particleEngine.countParticles(), h == null ? -1 : h.category());
            onServer(m, level -> LOG.info("[autotest] hurricane wind damage round the player: plants {} -> {}", plantsBefore,
                countPlants(level)));
        }, m -> {
            StormState h = storm();
            if (controller == null || h == null) {
                return null;
            }
            // On the ground, looking along the wind (north, here) through the rain.
            double cx = controller.getX() + 0.5;
            double cz = controller.getZ() + 6.5;
            double cy = ground(m, cx, cz) + 1.6;
            return new double[]{cx, cy, cz, cx - 12, cy + 4, cz - 40};
        }))));
        STEPS.add(new Step("storms_19y_hurricane_eye", 240, m -> onServer(m, level -> {
            StormState h = StormManager.get(level).storms().stream().findFirst().orElse(null);
            if (h != null) {
                h.x = controller.getX() + 0.5;
                h.z = controller.getZ() + 0.5;
            }
        }), atTick(230, m -> {
            double[] w = dev.storms.client.LocalWeather.wind();
            StormState h = storm();
            Vec3 cam = m.gameRenderer.getMainCamera().position();
            LOG.info("[autotest] in the eye: rain={} cover={} deluge={} wind={} m/s rainLevel={} thunder={} particles={}",
                String.format("%.2f", h == null ? 0 : h.rainAt(cam.x, cam.z)), String.format("%.2f", h == null ? 0 : h.coverageAt(cam.x, cam.z)),
                String.format("%.2f", dev.storms.client.LocalWeather.deluge()), String.format("%.1f", Math.hypot(w[0], w[2])),
                String.format("%.2f", m.level.getRainLevel(1.0F)), String.format("%.2f", m.level.getThunderLevel(1.0F)),
                m.particleEngine.countParticles());
        }, m -> {
            StormState h = storm();
            if (controller == null || h == null) {
                return null;
            }
            // Standing in the eye, looking up at the eyewall towering all round.
            double cx = h.x + 10.0;
            double cz = h.z + 6.0;
            double cy = ground(m, cx, cz) + 2.0;
            return new double[]{cx, cy, cz, h.x - h.eyewallRadius(), cy + 60, h.z - 0.4 * h.eyewallRadius()};
        })));
        STEPS.add(new Step("storms_19y_hurricane_radar", 100, m -> {
            onServer(m, level -> {
                StormState h = StormManager.get(level).storms().stream().findFirst().orElse(null);
                if (h != null) {
                    // The eye 300 blocks south-west of the radar, so the whole storm is on the screen.
                    h.x = radar.getX() - 210.0;
                    h.z = radar.getZ() + 210.0;
                    // Moving again, so the radar can show its track.
                    h.vx = 6.5;
                }
                BlockPos at = groundNear(level, 0, 0);
                LOG.info("[autotest] hurricane ashore: peak {} m/s -> {} m/s, category {}; at the controller precipitationAt={} stormy={} hail={} thundery={}",
                    String.format("%.1f", hurricanePeak), h == null ? 0 : String.format("%.1f", h.maxWind),
                    h == null ? -1 : h.category(), level.precipitationAt(at), LocalPrecipitation.isStormyAt(level, at),
                    String.format("%.2f", StormManager.get(level).hailAt(at.getX(), at.getZ())), h == null ? null : h.thundery());
            });
            WeatherRadarScreen screen = new WeatherRadarScreen(radar);
            m.setScreen(screen);
            screen.setView(false, 2);
        }, radarCloseUp()));
        // Hurricanes form on their own at sea near a coast, and come ashore.
        STEPS.add(new Step("storms_19z_coast", 80, m -> {
            m.setScreen(null);
            command(m, "storms clear");
            command(m, "gamemode creative @a");
            coast = null;
            onServer(m, level -> {
                LOG.info("[autotest] sea near the controller: share {} bearing {}", seaShare(level, controller.getX(), controller.getZ()),
                    StormManager.get(level).seawardBearing(controller.getX(), controller.getZ()));
                coast = findCoast(level, controller);
            });
        }, null));
        // A tornado out at sea, seen from up on the shore with the sea behind it: it stands on the
        // water, in front of it, with improved transparency as without.
        STEPS.add(new Step("storms_19z_water_tornado", 240, m -> onServer(m, level -> {
            if (coast == null) {
                return;
            }
            StormManager.get(level).clear();
            double x = coast.getX() + Math.cos(coastSeaward) * 70.0;
            double z = coast.getZ() + Math.sin(coastSeaward) * 70.0;
            // Held where it touched down, to photograph.
            StormState s = StormManager.get(level).createTornado(x, z, coastSeaward, EnhancedFujita.EF4);
            s.vx = 0;
            s.vz = 0;
            s.tornado.vx = 0;
            s.tornado.vz = 0;
            waterTornado = new Vec3(x, level.getSeaLevel(), z);
            TornadoState t = serverTornado(level);
            LOG.info("[autotest] tornado out at sea at ({}, {}): ground {}, sea level {}", (int) x, (int) z,
                t == null ? "?" : String.format("%.1f", t.groundY), level.getSeaLevel());
        }), m -> waterTornadoView()));
        STEPS.add(new Step("storms_19z_water_tornado_improved", 60, m -> m.options.improvedTransparency().set(true), m -> waterTornadoView()));
        STEPS.add(new Step("storms_19z_water_tornado_done", 10, m -> {
            m.options.improvedTransparency().set(false);
            command(m, "storms clear");
        }, null));
        // On the coast a controller offers hurricanes and tsunamis too.
        STEPS.add(new Step("storms_19z_coast_controller", 50, m -> {
            onServer(m, level -> {
                if (coast == null) {
                    return;
                }
                level.setBlock(coast, ModBlocks.WEATHER_CONTROLLER.get().defaultBlockState(), Block.UPDATE_ALL);
                moveTo(level, coast);
                logSurvey(level, coast, "on the coast");
            });
            if (coast != null) {
                openControllerAt(m, coast);
            }
        }, atTick(25, m -> {
            logScreenSurvey(m, "on the coast");
            click(m, WeatherControllerScreen.TILES + CalledStorm.HURRICANE.ordinal());
            int cat5 = WeatherControllerScreen.CHIPS + 4;
            click(m, cat5);
            hoverControl(m, cat5);
        }, m -> {
            BlockPos c = coast;
            if (c == null) {
                return null;
            }
            // A few blocks from the controller, looking at it.
            double cx = c.getX() + 3.0;
            double cz = c.getZ() + 3.5;
            double cy = Math.max(ground(m, cx, cz), c.getY()) + 1.8;
            return new double[]{cx, cy, cz, c.getX() + 0.5, c.getY() + 0.6, c.getZ() + 0.5};
        })));
        STEPS.add(new Step("storms_19z_coast_controller_closed", 2, m -> {
            m.player.closeContainer();
            onServer(m, level -> {
                if (coast != null && level.getBlockState(coast).is(ModBlocks.WEATHER_CONTROLLER.get())) {
                    level.setBlock(coast, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            });
        }, null));
        STEPS.add(new Step("storms_19z_natural_hurricane", 640, m -> onServer(m, level -> {
            naturalChance = StormsConfig.SERVER.spawnChanceClear.get();
            hurricaneFrequency = StormsConfig.SERVER.hurricaneFrequency.get();
            StormsConfig.SERVER.spawnChanceClear.set(1.0);
            StormsConfig.SERVER.hurricaneFrequency.set(4.0);
        }), m -> {
            BlockPos c = coast;
            if (c == null) {
                return null;
            }
            // On the shore, looking out to sea.
            double cx = c.getX() + 0.5;
            double cz = c.getZ() + 0.5;
            double cy = Math.max(ground(m, cx, cz), 63) + 12.0;
            return new double[]{cx, cy, cz, cx + Math.cos(coastSeaward) * 100.0, cy + 6.0, cz + Math.sin(coastSeaward) * 100.0};
        }));
        STEPS.add(new Step("storms_19z_natural_hurricane_check", 1, m -> onServer(m, level -> {
            StormsConfig.SERVER.spawnChanceClear.set(naturalChance);
            StormsConfig.SERVER.hurricaneFrequency.set(hurricaneFrequency);
            StormManager manager = StormManager.get(level);
            java.util.Map<String, Integer> kinds = new java.util.TreeMap<>();
            for (StormState s : manager.storms()) {
                kinds.merge(s.kind.id(), 1, Integer::sum);
            }
            LOG.info("[autotest] natural storms on the coast after 32 seconds at full chance: {}", kinds);
            for (StormState s : manager.storms()) {
                ServerPlayer sp = level.players().isEmpty() ? null : level.players().get(0);
                LOG.info("[autotest]   {} {} at ({}, {}) {} blocks from the player, over the sea={}, category={}, heading {} (player bearing {})",
                    s.kind.id(), s.id, (int) s.x, (int) s.z, sp == null ? -1 : (int) Math.hypot(s.x - sp.getX(), s.z - sp.getZ()),
                    manager.environment().overWater(s.x, s.z), s.isHurricane() ? s.category() : -1,
                    String.format("%.2f", Math.atan2(s.vz, s.vx)), sp == null ? "?" : String.format("%.2f", Math.atan2(sp.getZ() - s.z, sp.getX() - s.x)));
                if (s.isHurricane() && sp != null) {
                    // What it is over, from behind where it formed to where the player is.
                    StringBuilder path = new StringBuilder();
                    for (double f = -0.4; f <= 1.001; f += 0.1) {
                        double x = s.x + (sp.getX() - s.x) * f;
                        double z = s.z + (sp.getZ() - s.z) * f;
                        BlockPos at = BlockPos.containing(x, level.getSeaLevel(), z);
                        path.append(String.format(" %.1f:%s%s", f, level.getBiome(at).unwrapKey().map(k -> k.identifier().getPath()).orElse("?"),
                            manager.environment().overWater(x, z) ? "" : "(land)"));
                    }
                    LOG.info("[autotest]   under its track:{}", path);
                }
            }
        }), null));
        // Storm surge: a category 5 hurricane held just off the coast, its onshore wind piling the sea up.
        STEPS.add(new Step("storms_19q_surge", 420, m -> {
            command(m, "storms clear");
            onServer(m, level -> {
                if (coast == null) {
                    return;
                }
                waterBefore = waterAbove(level, coast, 64);
                double sx = Math.cos(coastSeaward);
                double sz = Math.sin(coastSeaward);
                StormManager storms = StormManager.get(level);
                StormState h = storms.createHurricane(coast.getX(), coast.getZ(), 0.0, 5);
                h.phase = dev.storms.sim.StormPhase.MATURE;
                h.phaseDuration = 1_000_000;
                h.intensity = 1.0;
                // Its centre along the coast, so its wind at the shore blows straight onshore, with
                // the shore inside the eye: the sea is just as high there, and the sky clear enough
                // to see it.
                h.x = coast.getX() - sz * 0.5 * h.eyewallRadius();
                h.z = coast.getZ() + sx * 0.5 * h.eyewallRadius();
                h.vx = 0.0;
                h.vz = 0.0;
                moveTo(level, coast);
                LOG.info("[autotest] surge: water above sea level round the coast before {}, surge at the shore {} blocks", waterBefore,
                    String.format("%.1f", dev.storms.sim.StormSurge.at(h, coast.getX(), coast.getZ(), sx, sz)));
            });
        }, atTick(410, m -> onServer(m, level -> {
            if (coast != null) {
                LOG.info("[autotest] surge: flood water placed {}, sea raised {} blocks at the shore, water above sea level {} (was {}), server ticks {}",
                    dev.storms.server.FloodManager.get(level).floodedBlocks(),
                    String.format("%.1f", dev.storms.server.FloodManager.get(level).riseAt(coast.getX(), coast.getZ())),
                    waterAbove(level, coast, 64), waterBefore, tickMs(level));
                coastReport(level, "surge");
                dev.storms.sim.CoastWater cw = dev.storms.server.FloodManager.get(level).coastAt(coast.getX() + 0.5, coast.getZ() + 0.5);
                if (cw != null) {
                    double sx = Math.cos(coastSeaward);
                    double sz = Math.sin(coastSeaward);
                    StringBuilder b = new StringBuilder();
                    for (int k = -24; k <= 40; k += 8) {
                        double x = coast.getX() + 0.5 - sx * k;
                        double z = coast.getZ() + 0.5 - sz * k;
                        b.append(String.format(" inland %d: surface %.1f depth %.1f;", k, cw.water.surfaceAt(x, z), cw.water.depthAt(x, z)));
                    }
                    LOG.info("[autotest] surge simulated:{}", b);
                }
            }
        }), m -> {
            BlockPos c = coast;
            if (c == null) {
                return null;
            }
            // Above the water, looking inland across the flooded shore.
            double sx = Math.cos(coastSeaward);
            double sz = Math.sin(coastSeaward);
            double cx = c.getX() + 0.5 + sx * 24.0;
            double cz = c.getZ() + 0.5 + sz * 24.0;
            return new double[]{cx, 63 + 18.0, cz, c.getX() - sx * 50.0, 63.0, c.getZ() - sz * 50.0};
        })));
        STEPS.add(new Step("storms_19q_surge_drain", 300, m -> command(m, "storms clear"), atTick(295, m -> onServer(m, level -> {
            if (coast != null) {
                LOG.info("[autotest] surge drained: flood water left {}, water above sea level {} (before the surge {})",
                    dev.storms.server.FloodManager.get(level).floodedBlocks(), waterAbove(level, coast, 64), waterBefore);
                LOG.info("[autotest] surge drained: {}", waterReport(level, coast, 64));
            }
        }), m -> {
            BlockPos c = coast;
            if (c == null) {
                return null;
            }
            double sx = Math.cos(coastSeaward);
            double sz = Math.sin(coastSeaward);
            double cx = c.getX() + 0.5 + sx * 24.0;
            double cz = c.getZ() + 0.5 + sz * 24.0;
            return new double[]{cx, 63 + 18.0, cz, c.getX() - sx * 50.0, 63.0, c.getZ() - sz * 50.0};
        })));

        // What the tsunami will hit: a wooden house, a stone-walled yard taller than the wave, oak trees and animals.
        STEPS.add(new Step("storms_19q_tsunami_site", 40, m -> onServer(m, level -> {
            if (coast == null) {
                return;
            }
            moveTo(level, coast);
            buildTsunamiSite(level);
        }), atTick(35, m -> onServer(m, level -> {
            logTsunamiSite(level, "before");
            LOG.info("[autotest] ground before the tsunami: {}", groundReport(level, coast, 48));
        }), AutoTest::tsunamiSiteView)));
        // A tsunami 10 blocks high, from 220 blocks out to sea: its front racing in, and coming ashore.
        STEPS.add(new Step("storms_19q_tsunami_coming", 300, m -> onServer(m, level -> {
            if (coast == null) {
                return;
            }
            waterBefore = waterAbove(level, coast, 64);
            moveTo(level, coast);
            dev.storms.server.QuakeManager.get(level).startTsunami(coast.getX() + Math.cos(coastSeaward) * 220.0,
                coast.getZ() + Math.sin(coastSeaward) * 220.0, 10.0);
        }), atTick(295, m -> onServer(m, level -> {
            logQuakes(level, "tsunami coming");
            coastReport(level, "coming");
        }), m -> {
            BlockPos c = coast;
            if (c == null) {
                return null;
            }
            // On the shore, looking out to sea.
            double cx = c.getX() + 0.5;
            double cz = c.getZ() + 0.5;
            double cy = Math.max(ground(m, cx, cz), 63) + 8.0;
            return new double[]{cx, cy, cz, cx + Math.cos(coastSeaward) * 100.0, 63.0, cz + Math.sin(coastSeaward) * 100.0};
        })));
        STEPS.add(new Step("storms_19q_tsunami_ashore", 240, null, atTick(60, coastShot("storms_19q_tsunami_ashore_60"),
            atTick(120, coastShot("storms_19q_tsunami_ashore_120"), atTick(180, coastShot("storms_19q_tsunami_ashore_180"),
            atTick(235, m -> onServer(m, level -> {
            coastReport(level, "ashore");
            logQuakes(level, "tsunami ashore");
            logTsunamiSite(level, "ashore");
            if (coast != null) {
                LOG.info("[autotest] tsunami ashore: sea raised {} blocks at the shore, water above sea level {} (was {})",
                    String.format("%.1f", dev.storms.server.FloodManager.get(level).riseAt(coast.getX(), coast.getZ())),
                    waterAbove(level, coast, 64), waterBefore);
                LOG.info("[autotest] tsunami ashore: flood water over the open sea {} blocks (should be none), {} placed in all",
                    floodOverOpenSea(level, coast), dev.storms.server.FloodManager.get(level).floodedBlocks());
            }
        }), m -> {
            BlockPos c = coast;
            if (c == null) {
                return null;
            }
            // Up above the shore, looking along the coast at the water pouring inland.
            double sx = Math.cos(coastSeaward);
            double sz = Math.sin(coastSeaward);
            double cx = c.getX() + 0.5 - sx * 30.0 + sz * 40.0;
            double cz = c.getZ() + 0.5 - sz * 30.0 - sx * 40.0;
            return new double[]{cx, 63 + 34.0, cz, c.getX() - sx * 10.0 - sz * 30.0, 63.0, c.getZ() - sz * 10.0 + sx * 30.0};
        }))))));
        // The first wave comes ashore and runs up over the land.
        STEPS.add(new Step("storms_19q_tsunami_wave", 480, null, atTick(100, coastShot("storms_19q_tsunami_wave_100"),
            atTick(200, coastShot("storms_19q_tsunami_wave_200"), atTick(300, coastShot("storms_19q_tsunami_wave_300"),
            atTick(420, coastShot("storms_19q_tsunami_wave_420"), m -> {
                if (stepTick >= 235 && stepTick < 360 && !siteWalls.isEmpty()) {
                    // From the dry side of the lone walls, watching the water force its way through.
                    List<BlockPos> bricks = siteWalls.get(Blocks.BRICKS);
                    BlockPos mid = bricks.get(bricks.size() / 2);
                    double sx = Math.cos(coastSeaward);
                    double sz = Math.sin(coastSeaward);
                    if (stepTick == 240 || stepTick == 270 || stepTick == 300) {
                        BlockPos at = mid;
                        int tk = stepTick;
                        var cc = dev.storms.client.ClientCoast.coast();
                        var sc = m.getSingleplayerServer() == null ? null
                            : dev.storms.server.FloodManager.get(m.getSingleplayerServer().overworld()).coastAt(at.getX() + 0.5, at.getZ() + 0.5);
                        if (cc != null && sc != null && cc.water.originX == sc.water.originX && cc.water.originZ == sc.water.originZ) {
                            int differ = 0;
                            int wetDiffer = 0;
                            StringBuilder where = new StringBuilder();
                            for (int j = 0; j < cc.water.nz; j++) {
                                for (int i = 0; i < cc.water.nx; i++) {
                                    float a = cc.water.bed(i, j);
                                    float b = sc.water.bed(i, j);
                                    if (Math.abs(a - b) > 1.0F) {
                                        differ++;
                                        if (where.length() < 400) {
                                            where.append(String.format(" (%d,%d) %.0f/%.0f", i, j, a, b));
                                        }
                                    }
                                    if (Math.abs(cc.water.depth(i, j) - sc.water.depth(i, j)) > 1.0F) {
                                        wetDiffer++;
                                    }
                                }
                            }
                            LOG.info("[autotest] profile at {}: ground differs (client/server) in {} columns, water by a block in {};{}; client {}, server {}",
                                tk, differ, wetDiffer, where, cc.water.edges(), sc.water.edges());
                        }
                        LOG.info("[autotest] profile at {} client: {} (game time {}, ages {})", tk, coastProfile(dev.storms.client.ClientCoast.coast(), at),
                            m.level.getGameTime(), dev.storms.client.ClientQuakes.tsunamis().stream().map(t -> t.age).toList());
                        onServer(m, level -> LOG.info("[autotest] profile at {} server: {} (game time {}, ages {})", tk,
                            coastProfile(dev.storms.server.FloodManager.get(level).coastAt(at.getX() + 0.5, at.getZ() + 0.5), at),
                            level.getGameTime(), dev.storms.server.QuakeManager.get(level).tsunamis().stream().map(t -> t.age).toList()));
                    }
                    if (stepTick == 290 || stepTick == 315 || stepTick == 340) {
                        Screenshot.grab(m.gameDirectory, "storms_19q_tsunami_walls_" + stepTick + ".png", m.getMainRenderTarget(), 1,
                            msg -> LOG.info("[autotest] {}", msg.getString()));
                        LOG.info("[autotest] walls at {}: leaks {}, jets drawn {}", stepTick, dev.storms.client.ClientLeaks.leaks().size(),
                            dev.storms.client.render.StormMeshes.leakQuads());
                    }
                    return new double[]{mid.getX() + 0.5 - sx * 11.0 + sz * 5.0, mid.getY() + 9.0, mid.getZ() + 0.5 - sz * 11.0 - sx * 5.0,
                        mid.getX() + 0.5, mid.getY() + 1.0, mid.getZ() + 0.5};
                }
                BlockPos c = coast;
                if (c == null) {
                    return null;
                }
                double sx = Math.cos(coastSeaward);
                double sz = Math.sin(coastSeaward);
                double cx = c.getX() + 0.5 - sx * 30.0 + sz * 40.0;
                double cz = c.getZ() + 0.5 - sz * 30.0 - sx * 40.0;
                return new double[]{cx, 63 + 26.0, cz, c.getX() + sx * 20.0 - sz * 30.0, 63.0, c.getZ() + sz * 20.0 + sx * 30.0};
            }))))));
        // Left to run its course, with no clearing up: all three waves, the water draining away,
        // and the coast water ending. Real water must never be left piled up on the land.
        STEPS.add(new Step("storms_19q_tsunami_course", 1000, null, m -> {
            if (stepTick % 125 == 0 || stepTick == 995) {
                int at = stepTick;
                onServer(m, level -> {
                    if (coast == null) {
                        return;
                    }
                    var fm = dev.storms.server.FloodManager.get(level);
                    var qm = dev.storms.server.QuakeManager.get(level);
                    LOG.info("[autotest] tsunami course at {}: tsunamis {}, server coasts {}, real water above sea level {} (placed {}), "
                            + "simple model's rise at the shore {} (it used to flood wherever the coast water had ended)",
                        at, qm.tsunamis().size(), fm.coastCount(), waterAbove(level, coast, 96), fm.floodedBlocks(),
                        String.format("%.1f", fm.riseAt(coast.getX(), coast.getZ())));
                    if (at == 995) {
                        LOG.info("[autotest] ground after the tsunami: {} (blocks scoured away {})", groundReport(level, coast, 48),
                            fm.erodedBlocks());
                        var cw = fm.coastAt(coast.getX() + 0.5, coast.getZ() + 0.5);
                        int wet = 0;
                        if (cw != null) {
                            for (int j = 0; j < cw.water.nz; j++) {
                                for (int i = 0; i < cw.water.nx; i++) {
                                    if (cw.water.bed(i, j) >= level.getSeaLevel() && cw.water.depth(i, j) > 0.03) {
                                        wet++;
                                    }
                                }
                            }
                        }
                        LOG.info("[autotest] tsunami course: land columns still wet in the simulation {}", wet);
                    }
                });
            }
            if (stepTick == 500 || stepTick == 750 || stepTick == 990) {
                Screenshot.grab(m.gameDirectory, "storms_19q_tsunami_course_" + stepTick + ".png", m.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
            }
            BlockPos c = coast;
            if (c == null) {
                return null;
            }
            // High over the shore, looking down along it, as a player watching from the hills.
            double sx = Math.cos(coastSeaward);
            double sz = Math.sin(coastSeaward);
            double cx = c.getX() + 0.5 - sx * 45.0 + sz * 35.0;
            double cz = c.getZ() + 0.5 - sz * 45.0 - sx * 35.0;
            return new double[]{cx, 63 + 40.0, cz, c.getX() + sx * 10.0 - sz * 20.0, 63.0, c.getZ() + sz * 10.0 + sx * 20.0};
        }));
        STEPS.add(new Step("storms_19q_tsunami_drain", 400, m -> command(m, "storms clear"), atTick(150, m -> onServer(m, level -> {
            if (coast != null) {
                LOG.info("[autotest] tsunami draining: flood water left {}, water above sea level {}",
                    dev.storms.server.FloodManager.get(level).floodedBlocks(), waterReport(level, coast, 64));
            }
        }), atTick(395, m -> onServer(m, level -> {
            if (coast != null) {
                LOG.info("[autotest] tsunami drained: flood water left {}, water above sea level {} (before {})",
                    dev.storms.server.FloodManager.get(level).floodedBlocks(), waterAbove(level, coast, 64), waterBefore);
                LOG.info("[autotest] tsunami drained: {}", waterReport(level, coast, 64));
            }
        }), m -> {
            BlockPos c = coast;
            if (c == null) {
                return null;
            }
            double sx = Math.cos(coastSeaward);
            double sz = Math.sin(coastSeaward);
            double cx = c.getX() + 0.5 - sx * 30.0 + sz * 40.0;
            double cz = c.getZ() + 0.5 - sz * 30.0 - sx * 40.0;
            return new double[]{cx, 63 + 34.0, cz, c.getX() - sx * 10.0 - sz * 30.0, 63.0, c.getZ() - sz * 10.0 + sx * 30.0};
        }))));

        // What the tsunami left: the house knocked down, the yard dry behind its walls, the trees gone.
        STEPS.add(new Step("storms_19q_tsunami_aftermath", 40, null,
            atTick(35, m -> onServer(m, level -> logTsunamiSite(level, "after the drain")), AutoTest::tsunamiSiteView)));
        // A great tsunami, thirty blocks, sent in from 400 blocks out as the command does: seen from the
        // beach and from above as it comes in, it must come as a straight wall, not a ring.
        STEPS.add(new Step("storms_19q_tsunami_big", 1200, m -> {
            command(m, "storms clear");
            // Far enough to see the wave coming from well out to sea.
            m.options.renderDistance().set(16);
            onServer(m, level -> {
                if (coast == null) {
                    return;
                }
                moveTo(level, coast);
                dev.storms.server.QuakeManager.get(level).startTsunami(coast.getX() + Math.cos(coastSeaward) * 400.0,
                    coast.getZ() + Math.sin(coastSeaward) * 400.0, 30.0);
            });
        }, m -> {
            BlockPos c = coast;
            if (c == null) {
                return null;
            }
            double sx = Math.cos(coastSeaward);
            double sz = Math.sin(coastSeaward);
            boolean above = stepTick >= 980 && stepTick < 1020;
            int[] shots = {700, 850, 950, 1000, 1040, 1070, 1100, 1150};
            for (int shot : shots) {
                if (stepTick == shot) {
                    Screenshot.grab(m.gameDirectory, "storms_19q_tsunami_big_" + shot + ".png", m.getMainRenderTarget(), 1,
                        msg -> LOG.info("[autotest] {}", msg.getString()));
                }
            }
            if (above) {
                // High above the shore, looking out along the way the wave comes.
                return new double[]{c.getX() + 0.5 - sx * 70.0, 63 + 75.0, c.getZ() + 0.5 - sz * 70.0,
                    c.getX() + sx * 90.0, 63.0, c.getZ() + sz * 90.0};
            }
            // On the beach, looking out to sea.
            return new double[]{c.getX() + 0.5 - sx * 6.0, 63 + 14.0, c.getZ() + 0.5 - sz * 6.0,
                c.getX() + sx * 120.0, 66.0, c.getZ() + sz * 120.0};
        }));
        STEPS.add(new Step("storms_19q_tsunami_big_clear", 60, m -> {
            command(m, "storms clear");
            m.options.renderDistance().set(10);
        }, null));

        // Earthquakes: a 5 that is only felt, an 8 that splits the ground, and a 10 that opens an abyss.
        // A light earthquake a little way off, felt at about III to IV like most natural ones,
        // settles some of a patch of sand by the player: the top block here and there.
        STEPS.add(new Step("storms_19r_quake_light_sand", 140, m -> onServer(m, level -> {
            dev.storms.server.QuakeManager.get(level).clear();
            // Dry land for the patch: its middle and corners above the sea.
            BlockPos spot = inland(level, 240.0);
            for (double d = 200.0; d <= 520.0; d += 20.0) {
                BlockPos at = inland(level, d);
                boolean dryPatch = true;
                for (int[] o : new int[][]{{8, 0}, {1, -7}, {1, 7}, {15, -7}, {15, 7}}) {
                    dryPatch &= dry(level, at.getX() + o[0], at.getZ() + o[1]);
                }
                if (dryPatch) {
                    spot = at;
                    break;
                }
            }
            moveTo(level, spot);
            int cx = spot.getX() + 8;
            int cz = spot.getZ();
            dev.storms.sim.Earthquake q = dev.storms.server.QuakeManager.get(level).startEarthquake(cx - 40.0, cz, 4.0, Math.PI / 2.0, false);
            laySandPatch(level, cx, cz, q);
        }), atTick(135, m -> onServer(m, level -> logSandPatch(level, "light earthquake")), m -> sandView())));
        STEPS.add(new Step("storms_19r_quake_m5", 160, m -> onServer(m, level -> {
            quakeSpot = inland(level, 160.0);
            moveTo(level, quakeSpot);
            quakeDirection = dryDirection(level, quakeSpot, 44.0, 120.0);
            int hx = quakeSpot.getX() + (int) Math.round(Math.cos(quakeDirection) * 14.0);
            int hz = quakeSpot.getZ() + (int) Math.round(Math.sin(quakeDirection) * 14.0);
            house = new BlockPos(hx, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, hx, hz), hz);
            buildHouse(level, house);
            houseBefore = countHouse(level, house);
            dev.storms.server.QuakeManager.get(level).startEarthquake(quakeSpot.getX() + 30.0, quakeSpot.getZ() + 30.0, 5.0, 0.4, false);
        }), atTick(60, m -> onServer(m, level -> logQuakes(level, "magnitude 5")), m -> {
            BlockPos q = quakeSpot;
            BlockPos h = house;
            if (q == null || h == null) {
                return null;
            }
            return new double[]{q.getX() + 0.5, q.getY() + 3.0, q.getZ() + 0.5, h.getX() + 4.0, h.getY() + 2.0, h.getZ() + 3.0};
        })));
        STEPS.add(new Step("storms_19r_quake_m8_opening", 24, m -> onServer(m, level -> {
            LOG.info("[autotest] magnitude 5: house {} -> {} blocks", houseBefore, countHouse(level, house));
            houseBefore = countHouse(level, house);
            // The fault 30 blocks out, running across the view; the house 30 blocks from it.
            double ang = quakeDirection;
            double ex = quakeSpot.getX() + Math.cos(ang) * 44.0;
            double ez = quakeSpot.getZ() + Math.sin(ang) * 44.0;
            bigQuake = dev.storms.server.QuakeManager.get(level).startEarthquake(ex, ez, 8.0, ang + Math.PI / 2.0, false);
            dev.storms.sim.Earthquake q = bigQuake;
            laySandPatch(level, q, ang);
            quakeView = quakeCamera(q, 0, 36.0, 26.0, 26.0);
        }), atTick(22, m -> onServer(m, level -> logQuakes(level, "magnitude 8 opening")), m -> quakeView)));
        STEPS.add(new Step("storms_19r_quake_m8_chasm", 240, null, atTick(235, m -> onServer(m, level -> {
            logQuakes(level, "magnitude 8 after");
            dev.storms.sim.Earthquake q = bigQuake;
            double[] p = new double[2];
            q.tracePoint(0, 0, p);
            LOG.info("[autotest] magnitude 8 chasm at the epicentre {}", chasmColumn(level, p[0], p[1]));
            q.tracePoint(0.5 * q.faultLength() * 0.8, 0, p);
            LOG.info("[autotest] magnitude 8 chasm toward its end {}", chasmColumn(level, p[0], p[1]));
            LOG.info("[autotest] magnitude 8: house {} -> {} blocks", houseBefore, countHouse(level, house));
        }), m -> {
            dev.storms.sim.Earthquake q = bigQuake;
            if (q == null) {
                return null;
            }
            // Over the chasm, looking down along it past the epicentre; near enough the house for
            // the shaking round the player to reach it.
            double[] from = new double[2];
            double[] to = new double[2];
            q.tracePoint(22.0, 0, from);
            q.tracePoint(-12.0, 0, to);
            double gy = quakeSpot == null ? 70 : quakeSpot.getY();
            return new double[]{from[0], gy + 14.0, from[1], to[0], gy - 8.0, to[1]};
        })));
        STEPS.add(new Step("storms_19r_quake_m8_sand", 40, m -> onServer(m, level -> logSandPatch(level, "magnitude 8")), m -> sandView()));
        STEPS.add(new Step("storms_19r_quake_m10_before", 80, m -> {
            quakeView = null;
            onServer(m, level -> {
                LOG.info("[autotest] magnitude 8: house {} -> {} blocks once the shaking was over", houseBefore, countHouse(level, house));
                dev.storms.server.QuakeManager.get(level).clear();
                // Further inland, on as much dry land as there is.
                quakeSpot = inland(level, 420.0);
                moveTo(level, quakeSpot);
                double ang = dryDirection(level, quakeSpot, 70.0, 300.0);
                // Not started yet: where it will strike, for the camera.
                bigQuake = new dev.storms.sim.Earthquake(0, 0, quakeSpot.getX() + Math.cos(ang) * 70.0,
                    quakeSpot.getZ() + Math.sin(ang) * 70.0, 10.0, ang + Math.PI / 2.0);
                quakeView = quakeCamera(bigQuake, 0, 60.0, 40.0, 40.0);
            });
        }, m -> quakeView));
        STEPS.add(new Step("storms_19r_quake_m10_opening", 40, m -> onServer(m, level -> {
            dev.storms.sim.Earthquake planned = bigQuake;
            bigQuake = dev.storms.server.QuakeManager.get(level).startEarthquake(planned.x, planned.z, 10.0, planned.strike, false);
            quakeView = quakeCamera(bigQuake, 0, 60.0, 40.0, 40.0);
        }), atTick(38, m -> onServer(m, level -> logQuakes(level, "magnitude 10 opening")), m -> quakeView)));
        STEPS.add(new Step("storms_19r_quake_m10_abyss", 300, null, atTick(295, m -> onServer(m, level -> {
            logQuakes(level, "magnitude 10 after");
            dev.storms.sim.Earthquake q = bigQuake;
            double[] p = new double[2];
            q.tracePoint(0, 0, p);
            LOG.info("[autotest] magnitude 10 abyss at the epicentre {}", chasmColumn(level, p[0], p[1]));
            q.tracePoint(40, 0, p);
            LOG.info("[autotest] magnitude 10 abyss 40 blocks along {}", chasmColumn(level, p[0], p[1]));
        }), m -> {
            dev.storms.sim.Earthquake q = bigQuake;
            return q == null ? null : quakeCamera(q, 0, 22.0, 30.0, 60.0);
        })));
        STEPS.add(new Step("storms_19r_quake_m10_far", 140, m -> onServer(m, level -> {
            // Far along the fault, on land, in chunks that weren't loaded when the rupture went by.
            double[] p = new double[2];
            farAlong = 600.0;
            for (double a = 500.0; a <= 1100.0; a += 25.0) {
                bigQuake.tracePoint(a, 0, p);
                if (dry(level, p[0], p[1])) {
                    farAlong = a;
                    break;
                }
            }
            LOG.info("[autotest] magnitude 10 far: {} blocks along, rupture front at {}", (int) farAlong, (int) bigQuake.ruptureFront);
            bigQuake.tracePoint(farAlong, 30, p);
            BlockPos at = BlockPos.containing(p[0], 0, p[1]);
            level.getChunk(at.getX() >> 4, at.getZ() >> 4);
            moveTo(level, at.atY(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ())));
            quakeView = quakeCamera(bigQuake, farAlong, 30.0, 30.0, 40.0);
        }), atTick(135, m -> onServer(m, level -> {
            double[] p = new double[2];
            bigQuake.tracePoint(farAlong, 0, p);
            LOG.info("[autotest] magnitude 10 abyss {} blocks along, cut when its chunks loaded {}", (int) farAlong, chasmColumn(level, p[0], p[1]));
            logQuakes(level, "magnitude 10 far");
        }), m -> quakeView)));
        STEPS.add(new Step("storms_19r_quake_natural", 620, m -> {
            command(m, "storms clear");
            onServer(m, level -> {
                earthquakeFrequency = StormsConfig.SERVER.earthquakeFrequency.get();
                StormsConfig.SERVER.earthquakeFrequency.set(100.0);
                moveTo(level, inland(level, 160.0));
            });
        }, atTick(615, m -> onServer(m, level -> {
            StormsConfig.SERVER.earthquakeFrequency.set(earthquakeFrequency);
            logQuakes(level, "natural");
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "storms earthquake 4.2");
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "storms list");
            logQuakes(level, "commanded");
        }), null)));
        STEPS.add(new Step("storms_19r_quake_done", 20, m -> command(m, "storms clear"), null));

        STEPS.add(new Step("storms_19z_back", 60, m -> {
            command(m, "storms clear");
            command(m, "gamemode spectator @a");
        }, atTick(20, m -> onServer(m, level -> {
            for (ServerPlayer sp : level.players()) {
                BlockPos at = groundNear(level, 0, 0);
                sp.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            }
        }), atTick(30, m -> {
            // The command: no sea near the controller, so it comes in from the south-east.
            command(m, "storms hurricane 2");
            command(m, "storms list");
        }, atTick(55, m -> onServer(m, level -> {
            for (StormState s : StormManager.get(level).storms()) {
                LOG.info("[autotest] commanded {} {}: phase {} category {} at ({}, {}), {} blocks from the controller, heading {}", s.kind.id(), s.id,
                    s.phase, s.category(), (int) s.x, (int) s.z, (int) Math.hypot(s.x - controller.getX(), s.z - controller.getZ()),
                    String.format("%.2f", Math.atan2(s.vz, s.vx)));
            }
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "storms clear");
        }), AutoTest::atController)))));

        // Lightning in a Bottle from a charged creeper; an enderman struck by lightning becomes charged.
        STEPS.add(new Step("storms_20_charged_creeper", 80, m -> {
            command(m, "storms clear");
            command(m, "difficulty hard");
            command(m, "gamerule spawn_mobs false");
            onServer(m, level -> {
                testCreeper = spawnStill(level, EntityType.CREEPER, groundNear(level, 4, -6), 200.0F);
                testCreeper.getEntityData().set(CreeperAccessor.storms$poweredData(), true);
                testEnderman = spawnStill(level, EntityType.ENDERMAN, groundNear(level, -2, -6), 160.0F);
                LOG.info("[autotest] creeper powered={} enderman={}", testCreeper.isPowered(), testEnderman.getType());
            });
        }, creatureView(9.0)));
        STEPS.add(new Step("storms_21_bottled_and_struck", 100, m -> onServer(m, level -> {
            ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
            player.setGameMode(GameType.SURVIVAL);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS_BOTTLE, 2));
            InteractionResult result = player.interactOn(testCreeper, InteractionHand.MAIN_HAND, testCreeper.position());
            LOG.info("[autotest] bottled the creeper: result={} creeperStillPowered={} lightningInABottle={} glassBottlesLeft={}",
                result, testCreeper.isPowered(), player.getInventory().countItem(ModItems.LIGHTNING_IN_A_BOTTLE.get()),
                player.getInventory().countItem(Items.GLASS_BOTTLE));
            player.getInventory().clearContent();
            player.setGameMode(GameType.SPECTATOR);
            // Lightning beside the enderman (close enough to strike it, not so close its fire burns it).
            LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.COMMAND);
            bolt.snapTo(Vec3.atBottomCenterOf(testEnderman.blockPosition().offset(-2, 0, 0)));
            level.addFreshEntity(bolt);
        }), creatureView(9.0)));
        STEPS.add(new Step("storms_22_charged_enderman_kill", 30, m -> {
            command(m, "time set 18000");
            onServer(m, level -> {
                List<? extends ChargedEnderMan> charged = level.getEntities(ModEntities.CHARGED_ENDERMAN.get(), e -> true);
                LOG.info("[autotest] after the strike: chargedEndermen={} plainEndermen={} creeperPowered={}",
                    charged.size(), level.getEntities(EntityType.ENDERMAN, e -> true).size(), testCreeper.isPowered());
                ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
                for (ChargedEnderMan c : charged) {
                    LOG.info("[autotest] charged enderman: health={}/{} noAi={}", c.getHealth(), c.getMaxHealth(), c.isNoAi());
                    c.hurtServer(level, level.damageSources().playerAttack(player), 1000.0F);
                }
                LOG.info("[autotest] drops: chargedEnderPearls={} enderPearls={}",
                    countItems(level, ModItems.CHARGED_ENDER_PEARL.get()), countItems(level, Items.ENDER_PEARL));
                testCreeper.discard();
                setControllerMode(level, WeatherMode.THUNDER);
            });
        }, null));
        STEPS.add(new Step("storms_23_spawn_rules", 20, m -> onServer(m, level -> {
            BlockPos inside = groundNear(level, -8, -7);
            BlockPos outside = groundNear(level, 30, 2);
            LOG.info("[autotest] spawn light at {}: skyDarken={} skyLight={} blockLight={} rawBrightness={} below={} validSpawn={} canSeeSky={} difficulty={} monsterRules={}/400",
                inside, level.getSkyDarken(), level.getBrightness(net.minecraft.world.level.LightLayer.SKY, inside),
                level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, inside), level.getMaxLocalRawBrightness(inside),
                level.getBlockState(inside.below()), level.getBlockState(inside.below()).isValidSpawn(level, inside.below(), ModEntities.CHARGED_ENDERMAN.get()),
                level.canSeeSky(inside), level.getDifficulty(), monsterRuleChances(level, inside));
            LOG.info("[autotest] natural charged enderman spawns at night, 400 tries: thunderChunk={} (stormy={}) clearWorldOutside={} (stormy={})",
                spawnChances(level, inside), LocalPrecipitation.isStormyAt(level, inside),
                spawnChances(level, outside), LocalPrecipitation.isStormyAt(level, outside));
        }), null));
        STEPS.add(new Step("storms_24_charged_enderman_night", 100, m -> onServer(m, level -> {
            spawnStill(level, ModEntities.CHARGED_ENDERMAN.get(), groundNear(level, 1, -6), 180.0F);
        }), creatureView(4.5)));
        // Sleeping through a storm by day: a thunderstorm that won't make a tornado rains on the
        // bed. The player sleeps, the night is skipped, and the storms have blown over.
        STEPS.add(new Step("storms_25_sleep_thunder", 170, m -> {
            command(m, "storms clear");
            command(m, "weather clear");
            command(m, "time set 6000");
            command(m, "gamerule advance_time true");
            CHAT.clear();
            onServer(m, level -> sleepSite(level, false));
        }, atTick(40, m -> onServer(m, level -> trySleep(level, "day, thunderstorm overhead, no watch")),
            atTick(165, m -> onServer(m, level -> logSleep(level, "after sleeping")), null))));
        // A night's sleep cut short: a supercell that will make a tornado forms, the watch goes
        // out and wakes the player, who can't sleep again until it ends.
        STEPS.add(new Step("storms_25b_sleep_watch", 90, m -> {
            command(m, "storms clear");
            command(m, "time set 18000");
            CHAT.clear();
            onServer(m, level -> sleepSite(level, true));
        }, atTick(10, m -> onServer(m, level -> trySleep(level, "night, no storm")),
            atTick(20, m -> onServer(m, level -> tornadicStorm(level, 600.0)),
                atTick(60, m -> onServer(m, level -> {
                    logSleep(level, "after the watch went out");
                    trySleep(level, "night, tornado watch");
                }), atTick(85, m -> logChat("watch"), null))))));
        // A tornado touches down nearby: the warning goes out at once, and ends when it is gone.
        STEPS.add(new Step("storms_25c_warning", 80, m -> CHAT.clear(), atTick(5, m -> onServer(m, level -> {
            ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
            StormManager.get(level).createTornado(player.getX() + 500.0, player.getZ(), Math.PI, EnhancedFujita.EF2);
            LOG.info("[autotest] alerts right after touchdown: {}", TornadoAlerts.outlook(player).alert());
            trySleep(level, "night, tornado warning");
        }), atTick(40, m -> command(m, "storms clear"), atTick(75, m -> {
            logChat("warning");
            command(m, "gamerule advance_time false");
            onServer(m, level -> level.getServer().getPlayerList().getPlayers().get(0).setGameMode(GameType.SPECTATOR));
        }, null)))));
        // ---- Storm shelter attributes, storm lightning, pinned storms and dimensionFrequencies.
        // Wind resistance: the player (at 1, then 0.5, then 0) and three zombies (at 0, 0.5 and 1)
        // on a bare floor in the eyewall gales of a category 5 hurricane pinned where it stands.
        STEPS.add(new Step("storms_26a_wind_site", 80, m -> {
            command(m, "storms clear");
            command(m, "time set 6000");
            command(m, "gamerule advance_time false");
            command(m, "difficulty hard");
            command(m, "gamerule spawn_mobs false");
            onServer(m, level -> {
                // Go there first, so that the land is loaded before the floor is laid on it.
                BlockPos c = groundNear(level, 0, 240);
                level.getServer().getPlayerList().getPlayers().get(0).teleportTo(c.getX() + 0.5, c.getY() + 30, c.getZ() + 0.5);
            });
        }, null));
        STEPS.add(new Step("storms_26a_wind_pad", 80, m -> onServer(m, AutoTest::buildWindTest), null));
        STEPS.add(new Step("storms_26b_wind_player_1", 30, m -> onServer(m, level -> resetWindTest(level, 1.0)), windRig()));
        STEPS.add(new Step("storms_26c_wind_player_half", 30, m -> onServer(m, level -> {
            logWindTest(level, "1");
            resetWindTest(level, 0.5);
        }), windRig()));
        STEPS.add(new Step("storms_26d_wind_player_0", 30, m -> onServer(m, level -> {
            logWindTest(level, "0.5");
            resetWindTest(level, 0.0);
        }), windRig()));
        STEPS.add(new Step("storms_26e_wind_done", 1, m -> onServer(m, level -> {
            logWindTest(level, "0");
            endWindTest(level);
        }), null));
        // Quake resistance: an earthquake shakes the player's view until their resistance is 1,
        // and jostles a zombie on the floor but not one beside it with a resistance of 1.
        STEPS.add(new Step("storms_26f_quake", 100, m -> onServer(m, AutoTest::startQuakeTest), quakeRig()));
        STEPS.add(new Step("storms_26g_quake_check", 1, m -> onServer(m, AutoTest::endQuakeTest), null));
        // In an EF3's core: a player and a zombie with a wind resistance of 1 stay where they are,
        // while a zombie without it is carried up the funnel.
        STEPS.add(new Step("storms_26g_core_form", 20, m -> {
            coreMature = false;
            onServer(m, AutoTest::startCoreTest);
            // Wait, holding it still, until it has touched down and grown to its full strength.
            int[] waited = {0};
            holdUntil = () -> {
                onServer(m, AutoTest::holdCoreTornado);
                return coreMature || ++waited[0] > 1200;
            };
        }, m -> {
            onServer(m, AutoTest::holdCoreTornado);
            return null;
        }));
        STEPS.add(new Step("storms_26g_core", 60, m -> onServer(m, AutoTest::placeInCore), m -> {
            onServer(m, AutoTest::holdCoreTornado);
            if (stepTick <= 4) {
                m.player.setDeltaMovement(Vec3.ZERO);
            }
            if (stepTick == 4) {
                coreClientStart = m.player.position();
                onServer(m, AutoTest::anchorCore);
            }
            if (stepTick > 4 && coreClientStart != null) {
                coreClientMoved = Math.max(coreClientMoved, m.player.position().distanceTo(coreClientStart));
            }
            if (stepTick > 4) {
                onServer(m, AutoTest::trackCore);
            }
            if (stepTick == 59) {
                onServer(m, AutoTest::endCoreTest);
            }
            return null;
        }));
        // Storm sight: from inside a sand storm, the dust closes in, and with a storm sight of 1 it doesn't.
        STEPS.add(new Step("storms_26h_sight_0", 100, m -> onServer(m, AutoTest::startSightTest), sightRig("0")));
        STEPS.add(new Step("storms_26i_sight_1", 80, m -> command(m, "attribute @p storms:storm_sight base set 1"), sightRig("1")));
        // Storm lightning carries the storms.storm_lightning tag; a summoned bolt doesn't.
        STEPS.add(new Step("storms_26j_lightning_tag", 400, m -> {
            command(m, "attribute @p storms:storm_sight base set 0");
            onServer(m, AutoTest::startLightningTest);
        }, m -> {
            onServer(m, AutoTest::watchLightning);
            if (stepTick == 200) {
                onServer(m, level -> run(level, String.format(java.util.Locale.ROOT, "summon minecraft:lightning_bolt %d %d %d",
                    windPad.getX() + 30, windPad.getY(), windPad.getZ())));
            }
            if (stepTick == 260 || stepTick == 300) {
                onServer(m, AutoTest::controllerStrike);
            }
            if (stepTick == 399) {
                onServer(m, AutoTest::logLightning);
            }
            return null;
        }));
        // Pinned storms: a category 5 hurricane, a supercell that makes EF4+ tornadoes and a rain
        // storm, through two in-game days, a restart, unpinning and /storms clear.
        STEPS.add(new Step("storms_26k_pinned", 20, m -> {
            PIN_FURTHEST.clear();
            CHAT.clear();
            onServer(m, AutoTest::createPinnedStorms);
        }, null));
        STEPS.add(new Step("storms_26l_sprint_2d", 20, m -> {
            trackTornadoes = true;
            sprint(m, "2d");
        }, null));
        STEPS.add(new Step("storms_26m_after_2d", 20, m -> onServer(m, level -> logPinned(level, "after /tick sprint 2d")), null));
        STEPS.add(new Step("storms_26n_restart", 60, m -> {
            trackTornadoes = false;
            LOG.info("[autotest] leaving the world to restart it");
            reopenWorld = true;
            m.disconnectWithSavingScreen();
        }, null));
        STEPS.add(new Step("storms_26o_after_restart", 20, m -> {
            CHAT.clear();
            onServer(m, level -> {
                logPinned(level, "after the restart");
                runAsPlayer(level, "storms list");
                checkOldSave(level);
            });
        }, atTick(15, m -> logChat("list after the restart"), null)));
        STEPS.add(new Step("storms_26p_unpin", 20, m -> onServer(m, AutoTest::unpinTest), null));
        STEPS.add(new Step("storms_26q_sprint_unpinned", 20, m -> sprint(m, "2400"), null));
        STEPS.add(new Step("storms_26r_after_unpin", 20, m -> onServer(m, level -> logPinned(level, "unpinned hurricane, 2400 ticks later")), null));
        STEPS.add(new Step("storms_26s_clear", 20, m -> onServer(m, level -> {
            int before = StormManager.get(level).storms().size();
            int removed = run(level, "storms clear");
            LOG.info("[autotest] /storms clear with pinned storms: {} storms before, the command returned {}, {} left",
                before, removed, StormManager.get(level).storms().size());
        }), null));
        // Sleeping through the night clears the storms but for the pinned ones.
        STEPS.add(new Step("storms_26t_sleep_pinned", 170, m -> {
            command(m, "time set 6000");
            command(m, "gamerule advance_time true");
            onServer(m, level -> {
                sleepSite(level, false);
                ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
                int id = run(level, String.format(java.util.Locale.ROOT, "storms rainstorm %d %d %d pinned 0",
                    (int) player.getX() + 400, (int) player.getY(), (int) player.getZ()));
                LOG.info("[autotest] before sleeping: storms {}", describeStorms(level));
            });
        }, atTick(40, m -> onServer(m, level -> trySleep(level, "day, thunderstorm overhead, a pinned rain storm 400 blocks off")),
            atTick(165, m -> onServer(m, level -> {
                logSleep(level, "after sleeping, with a pinned storm");
                LOG.info("[autotest] after sleeping: storms {}", describeStorms(level));
            }), null))));
        // Natural spawning leaves pinned storms out of its counts.
        STEPS.add(new Step("storms_26u_natural_pinned", 640, m -> {
            command(m, "gamerule advance_time false");
            command(m, "storms clear");
            onServer(m, AutoTest::startNaturalPinned);
        }, atTick(635, m -> onServer(m, level -> endNatural(level, "with pinned storms filling every count")), null)));
        // Nor does a pinned hurricane keep a natural one from forming: on a coast, with one pinned out at sea.
        STEPS.add(new Step("storms_26u_coast", 80, m -> {
            command(m, "storms clear");
            // The ocean the hurricane test on the coast uses: open sea far enough out for one to form.
            onServer(m, level -> naturalCoast = findCoast(level, controller != null ? controller
                : level.getServer().getPlayerList().getPlayers().get(0).blockPosition()));
        }, null));
        STEPS.add(new Step("storms_26u_natural_hurricane", 640, m -> onServer(m, AutoTest::startNaturalHurricane),
            atTick(635, m -> onServer(m, AutoTest::endNaturalHurricane), null)));
        // dimensionFrequencies "minecraft:overworld 0": no natural storms or earthquakes, but commands work.
        STEPS.add(new Step("storms_26v_frequency_0", 640, m -> {
            command(m, "storms clear");
            onServer(m, AutoTest::startFrequencyZero);
        }, atTick(635, m -> onServer(m, level -> {
            endNatural(level, "with dimensionFrequencies [\"minecraft:overworld 0\"]");
            LOG.info("[autotest] natural earthquakes with frequency 0: {}", dev.storms.server.QuakeManager.get(level).quakes().size());
        }), null)));
        // And three days in thunder bring none either, while /storms tornado still works.
        STEPS.add(new Step("storms_26w_frequency_sprint", 20, m -> {
            command(m, "weather thunder");
            SEEN_STORMS.clear();
            SEEN_QUAKES.clear();
            trackNatural = true;
            sprint(m, "3d");
        }, null));
        STEPS.add(new Step("storms_26x_frequency_done", 20, m -> onServer(m, level -> {
            trackNatural = false;
            LOG.info("[autotest] /tick sprint 3d in thunder (thundering {}) with dimensionFrequencies [\"minecraft:overworld 0\"]: "
                + "{} natural storms and {} earthquakes came", level.isThundering(), SEEN_STORMS.size(), SEEN_QUAKES.size());
            int id = run(level, "storms tornado");
            LOG.info("[autotest] /storms tornado with frequency 0 returned {}; storms now {}", id, describeStorms(level));
            StormsConfig.SERVER.dimensionFrequencies.set(List.of());
            StormsConfig.SERVER.earthquakeFrequency.set(earthquakeFrequency);
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "storms clear");
            level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "weather clear");
            ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
            player.setGameMode(GameType.SPECTATOR);
        }), null));
        // The weather controller leaves pinned storms out of maxStormsPerDimension too: with two
        // pinned storms and the default limit of 2, it still calls up two storms, then is busy.
        STEPS.add(new Step("storms_26y_controller_pinned", 20, m -> onServer(m, AutoTest::controllerWithPinned), null));
        // ---- The storms' new look: the sea in a hurricane's wind, lightning striking, and
        // lightning flickering inside the cloud, each photographed the moment it shows.
        STEPS.add(new Step("storms_27a_sea_site", 80, m -> {
            command(m, "storms clear");
            command(m, "time set 6000");
            command(m, "gamerule advance_time false");
            command(m, "gamemode spectator @a");
            onServer(m, level -> visualCoast = findCoast(level, controller != null ? controller
                : level.getServer().getPlayerList().getPlayers().get(0).blockPosition()));
        }, null));
        STEPS.add(new Step("storms_27b_stormy_sea", 200, m -> onServer(m, AutoTest::startStormySea), m -> {
            if (stepTick == 199) {
                LOG.info("[autotest] stormy sea: roughness {}, {} quads of sea, {} of waves, {} of funnels",
                    String.format("%.2f", dev.storms.client.render.StormMeshes.seaRoughness()), dev.storms.client.render.StormMeshes.seaQuads(),
                    dev.storms.client.render.StormMeshes.waveQuads(), dev.storms.client.render.StormMeshes.funnelQuads());
            }
            return seaView(m, -3.0, 8.0, 60.0, 0.0);
        }));
        STEPS.add(new Step("storms_27c_lightning", 220, m -> {
            boltShots = 0;
            BOLTS_SHOT.clear();
            onServer(m, AutoTest::startLightningPhoto);
        }, m -> {
            if (stepTick == 60 || stepTick == 120 || stepTick == 180) {
                Vec3 at = boltTarget(m, stepTick / 60);
                if (at != null) {
                    command(m, String.format(java.util.Locale.ROOT, "summon minecraft:lightning_bolt %.1f %.1f %.1f", at.x, at.y, at.z));
                }
            }
            grabOnBolt(m);
            return seaView(m, 30.0, 4.0, 160.0, 0.0);
        }));
        STEPS.add(new Step("storms_27d_cloud_flash", 500, m -> flashShots = 0, m -> {
            if (flashShots < 2 && dev.storms.client.render.LightningFlashes.brightestInCloud(flashShots == 0) > 0.6F) {
                flashShots++;
                Screenshot.grab(m.gameDirectory, "storms_27d_cloud_flash_" + flashShots + ".png", m.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
                LOG.info("[autotest] photographed a flash inside the cloud ({})", flashShots == 1 ? "a crawler" : "any");
            }
            return seaView(m, 30.0, 4.0, 160.0, 60.0);
        }));
        // Out in the rain, drops land on the screen and run down it.
        STEPS.add(new Step("storms_27e_raindrops", 300, m -> {
            command(m, "weather rain");
            LOG.info("[autotest] lightning photographed: {} strikes, {} flashes in the cloud", boltShots, flashShots);
        }, m -> {
            if (stepTick == 299) {
                LOG.info("[autotest] raindrops on the screen after 15 seconds in the rain: {}", dev.storms.client.ScreenRain.count());
            }
            return seaView(m, 30.0, 4.0, 160.0, 25.0);
        }));
        STEPS.add(new Step("storms_27f_done", 10, m -> {
            command(m, "storms clear");
            command(m, "weather clear");
        }, null));
        // ---- Firestorms: a fire set in a forest runs through it, by day and by night; ash falls
        // in its smoke downwind; the trunks it leaves smoulder, hot enough to hurt; rain puts it
        // out in great plumes of steam and smoke.
        STEPS.add(new Step("storms_28a_fire_site", 80, m -> {
            command(m, "storms clear");
            command(m, "weather clear");
            command(m, "time set 6000");
            command(m, "gamerule advance_time false");
            command(m, "gamemode spectator @a");
            onServer(m, AutoTest::findFireSite);
        }, null));
        STEPS.add(new Step("storms_28b_fire_front", 500, m -> onServer(m, AutoTest::startFire), m -> {
            if (stepTick == 250 || stepTick == 499) {
                logFire(m, "fire front");
            }
            if (stepTick == 250) {
                Screenshot.grab(m.gameDirectory, "storms_28b_fire_front_early.png", m.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
            }
            return fireView(m, 16.0, 0.0);
        }));
        STEPS.add(new Step("storms_28c_fire_night", 140, m -> command(m, "time set 18000"), m -> fireView(m, 16.0, 0.0)));
        STEPS.add(new Step("storms_28c_fire_night_far", 120, null, m -> farFireView(m)));
        STEPS.add(new Step("storms_28d_in_the_smoke", 240, m -> command(m, "time set 6000"), m -> {
            if (stepTick == 239) {
                LOG.info("[autotest] in the smoke: haze {}, ash falling {}, {} particles",
                    String.format("%.2f", dev.storms.client.ClientFires.haze()), String.format("%.2f", dev.storms.client.ClientFires.ashfall()),
                    m.particleEngine.countParticles());
            }
            return smokeView(m);
        }));
        STEPS.add(new Step("storms_28e_charred_logs", 120, m -> onServer(m, AutoTest::charredLogs), m -> {
            if (charredPile == null) {
                return null;
            }
            return new double[]{charredPile.getX() + 0.5 - 3.5, charredPile.getY() + 2.0, charredPile.getZ() + 0.5 - 2.5,
                charredPile.getX() + 1.0, charredPile.getY() + 0.3, charredPile.getZ() + 0.5};
        }));
        STEPS.add(new Step("storms_28f_douse", 500, m -> {
            onServer(m, AutoTest::checkHotFloor);
            command(m, "weather rain");
        }, m -> {
            if (stepTick == 499) {
                logFire(m, "after the rain");
            }
            return douseView(m);
        }));
        STEPS.add(new Step("storms_28g_done", 10, m -> {
            command(m, "storms clear");
            command(m, "weather clear");
            StormsConfig.SERVER.firestormSpread.set(1.0);
        }, null));
        // ---- A volcano: on flat land the ground shakes and a mountain heaves up with a caldera in
        // its top; it erupts, a fountain of magma, bombs, an ash column and cloud; lava flows creep
        // down its flanks setting the woods alight; a pyroclastic flow pours down a side.
        STEPS.add(new Step("storms_29a_volcano_site", 300, m -> {
            command(m, "storms clear");
            command(m, "weather clear");
            command(m, "time set 6000");
            command(m, "gamerule advance_time false");
            command(m, "gamemode spectator @a");
            onServer(m, AutoTest::findVolcanoSite);
        }, m -> volcanoView(m, 0.0)));
        STEPS.add(new Step("storms_29b_volcano_rising", 960, m -> onServer(m, AutoTest::startVolcano), m -> {
            if (stepTick == 300 || stepTick == 600 || stepTick == 959) {
                logVolcano(m, "rising");
            }
            if (stepTick == 450) {
                Screenshot.grab(m.gameDirectory, "storms_29b_volcano_rising_half.png", m.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
            }
            return volcanoView(m, 20.0);
        }));
        STEPS.add(new Step("storms_29c_volcano_awakening", 280, null, m -> volcanoView(m, 40.0)));
        STEPS.add(new Step("storms_29d_volcano_erupting", 1000, null, m -> {
            if (stepTick == 400 || stepTick == 999) {
                logVolcano(m, "erupting");
            }
            if (stepTick == 400) {
                Screenshot.grab(m.gameDirectory, "storms_29d_volcano_erupting_early.png", m.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
            }
            return volcanoView(m, 70.0);
        }));
        STEPS.add(new Step("storms_29d_fountain_close", 80, null, AutoTest::calderaView));
        STEPS.add(new Step("storms_29d_fountain_rim", 40, null, m -> {
            // On the caldera's rim beside the fountain, as a player would stand to watch it.
            var vs = dev.storms.client.ClientVolcanoes.volcanoes();
            if (vs.isEmpty()) {
                return volcanoView(m, 40.0);
            }
            var v = vs.get(0);
            if (stepTick == 20 || stepTick == 23) {
                Screenshot.grab(m.gameDirectory, "storms_29d_fountain_rim_" + stepTick + ".png", m.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
                LOG.info("[autotest] fountain from the rim: fps {}, fire quads {}, spatter and bombs in flight {}", m.getFps(),
                    dev.storms.client.render.StormMeshes.fireQuads(), dev.storms.client.particle.LavaBombParticle.live().size());
            }
            return new double[]{v.x + v.calderaRadius * 1.15, v.lakeY() + 16.0, v.z + 3.0, v.x, v.lakeY() + 14.0, v.z};
        }));
        STEPS.add(new Step("storms_29e_lava_flow", 200, null, m -> {
            if (stepTick == 199) {
                logVolcano(m, "lava close up");
            }
            return lavaView(m);
        }));
        STEPS.add(new Step("storms_29e_lava_above", 60, AutoTest::logLavaHeights, AutoTest::lavaAboveView));
        STEPS.add(new Step("storms_29f_lava_night", 160, m -> command(m, "time set 18000"), m -> {
            if (stepTick == 159) {
                logVolcano(m, "lava at night");
            }
            return lavaView(m);
        }));
        STEPS.add(new Step("storms_29g_volcano_night", 120, null, m -> volcanoView(m, 60.0)));
        STEPS.add(new Step("storms_29g_fountain_night", 60, null, AutoTest::calderaView));
        STEPS.add(new Step("storms_29h_pyroclastic", 160, m -> {
            command(m, "time set 6000");
            onServer(m, AutoTest::startPyroclastic);
        }, m -> volcanoView(m, 15.0)));
        STEPS.add(new Step("storms_29i_under_the_ash", 200, null, m -> {
            if (stepTick == 199) {
                LOG.info("[autotest] under the ash: haze {}, gloom {}, ash falling {}, tremor {}, {} particles",
                    String.format("%.2f", dev.storms.client.ClientVolcanoes.haze()), String.format("%.2f", dev.storms.client.ClientVolcanoes.gloom()),
                    String.format("%.2f", dev.storms.client.ClientVolcanoes.ashfall()), String.format("%.2f", dev.storms.client.ClientVolcanoes.tremor()),
                    m.particleEngine.countParticles());
            }
            return ashView(m);
        }));
        STEPS.add(new Step("storms_29j_done", 10, m -> {
            onServer(m, AutoTest::volcanoReport);
            command(m, "storms clear");
            command(m, "time set 6000");
        }, null));
        // A volcano woken under a floating island raises its own mountain from the ground beneath,
        // rather than taking the island for a mountain to erupt from.
        STEPS.add(new Step("storms_29k_volcano_island", 40, m -> onServer(m, AutoTest::volcanoUnderIsland), null));
        // ---- Meteors: a small one and a big one on open land, one at night, the crater, and one
        // into the sea.
        STEPS.add(new Step("storms_30a_meteor_site", 260, m -> {
            command(m, "storms clear");
            command(m, "weather clear");
            command(m, "time set 6000");
            command(m, "gamerule advance_time false");
            command(m, "gamemode spectator @a");
            onServer(m, level -> hazardSite = findHazardSite(level, b -> b.is(net.minecraft.world.level.biome.Biomes.PLAINS)
                || b.is(net.minecraft.world.level.biome.Biomes.SAVANNA), -500, 7, 120.0));
        }, m -> siteView(m, 0.0, 30.0)));
        STEPS.add(new Step("storms_30b_meteor_entry", 200, m -> onServer(m, level -> {
            if (hazardSite != null) {
                run(level, String.format(java.util.Locale.ROOT, "storms meteor 3 %d %d %d", hazardSite.getX() + 150, hazardSite.getY(),
                    hazardSite.getZ() + 150));
            }
        }), m -> {
            // On the ground, watching it come in across the sky.
            if (hazardSite == null) {
                return null;
            }
            var ms = dev.storms.client.ClientHazards.meteors();
            double cx = hazardSite.getX() + 0.5;
            double cz = hazardSite.getZ() + 0.5;
            if (!ms.isEmpty()) {
                // Off to the side of its track, so it crosses the sky rather than coming head on.
                double[] dir = ms.get(0).direction();
                double hl = Math.max(1e-3, Math.hypot(dir[0], dir[2]));
                cx = ms.get(0).x - dir[2] / hl * 320.0;
                cz = ms.get(0).z + dir[0] / hl * 320.0;
            }
            double cy = hazardSite.getY() + 40.0;
            double[] look = {cx + 150.0, cy + 30.0, cz + 150.0};
            if (!ms.isEmpty()) {
                var met = ms.get(0);
                double t = Math.min(met.age, dev.storms.sim.Meteor.FALL_TICKS - 1);
                look = met.position(Math.max(0, t));
                if (stepTick == 30 || stepTick == 80 || stepTick == 130) {
                    double d = Math.sqrt((look[0] - cx) * (look[0] - cx) + (look[1] - cy) * (look[1] - cy) + (look[2] - cz) * (look[2] - cz));
                    LOG.info("[autotest] meteor entry at tick {}: head {} blocks off, {} up; hazard quads {}", stepTick, (int) d,
                        (int) (look[1] - cy), dev.storms.client.render.StormMeshes.hazardQuads());
                }
            }
            if (stepTick == 30 || stepTick == 80 || stepTick == 130) {
                Screenshot.grab(m.gameDirectory, "storms_30b_meteor_entry_" + stepTick + ".png", m.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
            }
            // Keep the head a little off-centre so the trail behind it shows.
            return new double[]{cx, cy, cz, look[0], look[1] - 25.0, look[2]};
        }));
        STEPS.add(new Step("storms_30b_meteor_small", 240, m -> onServer(m, level -> {
            if (hazardSite != null) {
                run(level, String.format(java.util.Locale.ROOT, "storms meteor 1 %d %d %d", hazardSite.getX() - 40, hazardSite.getY(), hazardSite.getZ()));
            }
        }), m -> {
            if (stepTick == 170) {
                Screenshot.grab(m.gameDirectory, "storms_30b_meteor_small_impact.png", m.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
            }
            return siteView(m, -40.0, 20.0);
        }));
        STEPS.add(new Step("storms_30c_meteor_big", 640, m -> onServer(m, level -> {
            meteorCow(level);
            if (hazardSite != null) {
                run(level, String.format(java.util.Locale.ROOT, "storms meteor 8 %d %d %d", hazardSite.getX(), hazardSite.getY(), hazardSite.getZ()));
            }
        }), m -> {
            if (stepTick == 110 || stepTick == 168 || stepTick == 260) {
                Screenshot.grab(m.gameDirectory, "storms_30c_meteor_big_" + stepTick + ".png", m.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
                logHazards(m, "big meteor at " + stepTick);
            }
            if (stepTick == 639) {
                logHazards(m, "big meteor after");
                onServer(m, AutoTest::meteorReport);
            }
            return siteView(m, 0.0, 40.0);
        }));
        STEPS.add(new Step("storms_30d_meteor_night", 220, m -> {
            command(m, "time set 18000");
            onServer(m, level -> {
                if (hazardSite != null) {
                    run(level, String.format(java.util.Locale.ROOT, "storms meteor 3 %d %d %d", hazardSite.getX() + 60, hazardSite.getY(),
                        hazardSite.getZ() + 30));
                }
            });
        }, m -> {
            if (stepTick == 120 || stepTick == 165) {
                Screenshot.grab(m.gameDirectory, "storms_30d_meteor_night_" + stepTick + ".png", m.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
            }
            return siteView(m, 30.0, 60.0);
        }));
        STEPS.add(new Step("storms_30e_crater", 80, m -> command(m, "time set 6000"), m -> {
            if (hazardSite == null) {
                return null;
            }
            double y = Math.max(ground(m, hazardSite.getX() - 45, hazardSite.getZ() - 45), hazardSite.getY()) + 32.0;
            return new double[]{hazardSite.getX() - 45.5, y, hazardSite.getZ() - 45.5, hazardSite.getX() + 0.5, hazardSite.getY() - 10.0,
                hazardSite.getZ() + 0.5};
        }));
        STEPS.add(new Step("storms_30f_meteor_sea", 300, m -> {
            command(m, "storms clear");
            onServer(m, level -> {
                visualCoast = findCoast(level, hazardSite != null ? hazardSite : level.getServer().getPlayerList().getPlayers().get(0).blockPosition());
                if (visualCoast != null) {
                    int x = (int) (visualCoast.getX() + Math.cos(coastSeaward) * 160.0);
                    int z = (int) (visualCoast.getZ() + Math.sin(coastSeaward) * 160.0);
                    run(level, String.format(java.util.Locale.ROOT, "storms meteor 6 %d %d %d", x, level.getSeaLevel(), z));
                    for (var met : dev.storms.server.HazardManager.get(level).meteors()) {
                        if (!met.fragment) {
                            BlockPos at = BlockPos.containing(met.x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) met.x, (int) met.z) - 1, met.z);
                            LOG.info("[autotest] the sea meteor: at sea {}, strikes at y {}, the block there {}, biome {}", met.ocean, (int) met.y,
                                level.getBlockState(at), level.getBiome(at).unwrapKey().map(k -> k.identifier().toString()).orElse("?"));
                        }
                    }
                }
            });
        }, m -> {
            if (stepTick == 299) {
                onServer(m, level -> LOG.info("[autotest] meteor into the sea: tsunamis now {}, earthquakes {}",
                    dev.storms.server.QuakeManager.get(level).tsunamis().size(), dev.storms.server.QuakeManager.get(level).quakes().size()));
            }
            return seaView(m, -3.0, 10.0, 160.0, 25.0);
        }));
        // ---- A landslide on a steep slope, an avalanche on a snowy one.
        STEPS.add(new Step("storms_31a_landslide_site", 200, m -> {
            command(m, "storms clear");
            onServer(m, level -> {
                hazardSite = findHazardSite(level, b -> b.is(net.minecraft.world.level.biome.Biomes.PLAINS), 700, 6, 40.0);
                buildSteepHill(level);
            });
        }, null));
        STEPS.add(new Step("storms_31b_landslide", 320, m -> onServer(m, level -> startSlide(level, dev.storms.sim.Slide.Kind.LANDSLIDE)), m -> {
            if (stepTick == 60) {
                Screenshot.grab(m.gameDirectory, "storms_31b_landslide_60.png", m.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
            }
            if (stepTick == 319) {
                logHazards(m, "landslide");
            }
            return slideView(m);
        }));
        STEPS.add(new Step("storms_31c_avalanche_site", 200, m -> {
            command(m, "storms clear");
            onServer(m, level -> hazardSite = findHazardSite(level, b -> b.is(net.minecraft.world.level.biome.Biomes.SNOWY_SLOPES)
                || b.is(net.minecraft.world.level.biome.Biomes.JAGGED_PEAKS) || b.is(net.minecraft.world.level.biome.Biomes.FROZEN_PEAKS)
                || b.is(net.minecraft.world.level.biome.Biomes.GROVE), 0, 6, 40.0));
        }, null));
        STEPS.add(new Step("storms_31d_avalanche", 300, m -> onServer(m, level -> startSlide(level, dev.storms.sim.Slide.Kind.AVALANCHE)), m -> {
            if (stepTick == 40 || stepTick == 90) {
                Screenshot.grab(m.gameDirectory, "storms_31d_avalanche_" + stepTick + ".png", m.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
            }
            if (stepTick == 299) {
                logHazards(m, "avalanche");
            }
            return slideView(m);
        }));
        // ---- A sinkhole opening in the woods.
        STEPS.add(new Step("storms_32a_sinkhole_site", 200, m -> {
            command(m, "storms clear");
            onServer(m, level -> hazardSite = findHazardSite(level, b -> b.is(net.minecraft.world.level.biome.Biomes.PLAINS)
                || b.is(net.minecraft.world.level.biome.Biomes.SUNFLOWER_PLAINS), 300, 5, 30.0));
        }, m -> siteView(m, 0.0, 0.0)));
        STEPS.add(new Step("storms_32b_sinkhole", 760, m -> onServer(m, level -> {
            if (hazardSite != null) {
                run(level, String.format(java.util.Locale.ROOT, "storms sinkhole 8 %d %d %d", hazardSite.getX(), hazardSite.getY(), hazardSite.getZ()));
            }
        }), m -> {
            if (stepTick == 90 || stepTick == 150 || stepTick == 330) {
                Screenshot.grab(m.gameDirectory, "storms_32b_sinkhole_" + stepTick + ".png", m.getMainRenderTarget(), 1,
                    msg -> LOG.info("[autotest] {}", msg.getString()));
            }
            if (stepTick == 759) {
                onServer(m, AutoTest::sinkholeReport);
            }
            if (hazardSite == null) {
                return null;
            }
            if (stepTick > 400) {
                // Looking down into it from the edge.
                return new double[]{hazardSite.getX() - 13.5, hazardSite.getY() + 9.0, hazardSite.getZ() + 0.5, hazardSite.getX() + 2.0,
                    hazardSite.getY() - 14.0, hazardSite.getZ() + 0.5};
            }
            return new double[]{hazardSite.getX() - 22.5, hazardSite.getY() + 14.0, hazardSite.getZ() + 0.5, hazardSite.getX() + 0.5,
                hazardSite.getY() - 3.0, hazardSite.getZ() + 0.5};
        }));
        STEPS.add(new Step("storms_32c_done", 10, m -> {
            command(m, "storms clear");
            command(m, "time set 6000");
            onServer(m, level -> {
                for (var c : HAZARD_CHUNKS) {
                    level.setChunkForced(c.x(), c.z(), false);
                }
                HAZARD_CHUNKS.clear();
            });
        }, null));
        if (System.getenv("STORMS_AUTOTEST_STORM_ONLY") != null) {
            STEPS.removeIf(st -> st.name().compareTo("storms_10") >= 0);
            LOG.info("[autotest] storm-only run: skipping the steps after the tornado");
        }
        if (System.getenv("STORMS_AUTOTEST_SNOW_ONLY") != null) {
            // The snow steps, and the ones that place the controller and the radar they use.
            java.util.Set<String> keep = java.util.Set.of("storms_00_setup", "storms_10_controller_rain_outside", "storms_19b_radar_block",
                "storms_19e_radar_closed");
            STEPS.removeIf(st -> !keep.contains(st.name()) && (st.name().compareTo("storms_19f") < 0 || st.name().compareTo("storms_20") >= 0));
            LOG.info("[autotest] snow-only run: {} steps", STEPS.size());
        }
        String only = System.getenv("STORMS_AUTOTEST_ONLY");
        if (only != null) {
            // The named steps (by prefix), and the ones that place the controller and the radar they use.
            List<String> prefixes = List.of(only.split(","));
            java.util.Set<String> keep = java.util.Set.of("storms_00_setup", "storms_10_controller_rain_outside", "storms_19b_radar_block",
                "storms_19e_radar_closed");
            STEPS.removeIf(st -> !keep.contains(st.name()) && prefixes.stream().noneMatch(st.name()::startsWith));
            LOG.info("[autotest] selected steps only: {} steps", STEPS.size());
        }
        stepIndex = 0;
        stepTick = 0;
    }

    /** System chat messages the client received, for the alert tests. */
    private static final List<String> CHAT = java.util.Collections.synchronizedList(new ArrayList<>());
    private static BlockPos bed;
    private static BlockPos tunnel;
    private static ItemEntity itemUnder;
    private static ItemEntity itemAbove;
    private static Vec3 itemUnderStart;
    private static Vec3 itemAboveStart;
    private static Vec3 playerUnderStart;

    @SubscribeEvent
    public static void onChat(net.neoforged.neoforge.client.event.ClientChatReceivedEvent event) {
        if (ENABLED && event.isSystem()) {
            CHAT.add(event.getMessage().getString());
        }
    }

    private static void logChat(String what) {
        synchronized (CHAT) {
            LOG.info("[autotest] chat during the {} test: {}", what, CHAT.isEmpty() ? "(none)" : String.join(" | ", CHAT));
        }
    }

    /**
     * A bed on open ground beside the player, who stands at it in survival. With {@code night}
     * nothing else; otherwise a mature supercell that won't make a tornado rains on it.
     */
    private static void sleepSite(ServerLevel level, boolean night) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        BlockPos at = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, BlockPos.containing(player.getX() + 6, 0, player.getZ()));
        for (int dx = -1; dx <= 2; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlock(at.offset(dx, -1, dz), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                for (int dy = 0; dy <= 2; dy++) {
                    level.setBlock(at.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        }
        bed = at;
        BlockState foot = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
        level.setBlock(at, foot, Block.UPDATE_ALL);
        level.setBlock(at.east(), foot.setValue(BedBlock.PART, BedPart.HEAD), Block.UPDATE_ALL);
        player.setGameMode(GameType.SURVIVAL);
        player.getAbilities().invulnerable = true;
        player.onUpdateAbilities();
        player.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() - 0.5);
        if (night) {
            return;
        }
        StormManager manager = StormManager.get(level);
        StormState s = manager.createStorm(at.getX(), at.getZ(), manager.prevailingHeading());
        s.tornadic = false;
        s.phase = StormPhase.MATURE;
        s.phaseTicks = 0;
        s.phaseDuration = 20000;
        s.intensity = 0.95;
        // Put its heaviest rain over the bed.
        double bestRain = -1;
        double bx = s.x;
        double bz = s.z;
        for (int dx = -240; dx <= 240; dx += 8) {
            for (int dz = -240; dz <= 240; dz += 8) {
                s.x = at.getX() + dx;
                s.z = at.getZ() + dz;
                double r = s.rainAt(at.getX() + 0.5, at.getZ() + 0.5);
                if (r > bestRain) {
                    bestRain = r;
                    bx = s.x;
                    bz = s.z;
                }
            }
        }
        s.x = bx;
        s.z = bz;
        s.vx *= 0.05;
        s.vz *= 0.05;
        LOG.info("[autotest] sleep site: bed at {}, storm {} tornadic={} rain on the bed {}", at, s.id, s.tornadic, String.format("%.2f", bestRain));
    }

    private static void tornadicStorm(ServerLevel level, double distance) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        StormManager manager = StormManager.get(level);
        StormState s = manager.createStorm(player.getX() - distance, player.getZ(), 0.0);
        s.tornadic = true;
        // Not mature yet: no tornado in this test, only the watch.
        s.phaseDuration = 100000;
        LOG.info("[autotest] tornadic supercell {} formed {} blocks west of the player", s.id, (int) distance);
    }

    private static void trySleep(ServerLevel level, String when) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        var result = player.startSleepInBed(bed);
        LOG.info("[autotest] sleep ({}): stormy={} alert={} dark={} -> {}", when,
            LocalPrecipitation.isStormyAt(level, player.blockPosition()), TornadoAlerts.outlook(player).alert(), level.isDarkOutside(),
            result.map(problem -> "refused: " + (problem.message() == null ? "(no message)" : problem.message().getString()), ok -> "asleep"));
    }

    private static void logSleep(ServerLevel level, String when) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        LOG.info("[autotest] sleep, {}: sleeping={} clock={} storms left={} alert={}", when, player.isSleeping(),
            level.getDefaultClockTime(), StormManager.get(level).storms().size(), TornadoAlerts.outlook(player).alert());
    }

    /** The sealed tunnel, the cows and the player, beside a tornado (one touches down if there is none). */
    private static void buildUndergroundTest(ServerLevel level) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        TornadoState t = serverTornado(level);
        if (t == null) {
            StormManager.get(level).createTornado(player.getX() + 60.0, player.getZ(), Math.PI, EnhancedFujita.EF3);
            t = serverTornado(level);
        }
        double speed = Math.max(1e-3, Math.hypot(t.vx, t.vz));
        double fx = t.vx / speed;
        double fz = t.vz / speed;
        double out = t.coreRadius * 2.0 + 8.0;
        BlockPos site = BlockPos.containing(t.x - fz * out + fx * 6.0, 0, t.z + fx * out + fz * 6.0);
        level.getChunkAt(site);
        int g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, site.getX(), site.getZ());
        tunnel = new BlockPos(site.getX(), g - 16, site.getZ());
        for (int dx = -7; dx <= 7; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 3; dy++) {
                    boolean inside = Math.abs(dx) <= 6 && Math.abs(dz) <= 1 && dy >= 0 && dy <= 2;
                    level.setBlock(tunnel.offset(dx, dy, dz), inside ? Blocks.AIR.defaultBlockState() : Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        }
        // A shallow passage three blocks in from the bottom of a shaft, out of sight of the sky.
        BlockPos shaft = new BlockPos(site.getX() + 12, g, site.getZ() + 8);
        for (int dy = -5; dy <= 3; dy++) {
            level.setBlock(shaft.offset(0, dy, 0), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        for (int i = 1; i <= 3; i++) {
            level.setBlock(shaft.offset(i, -5, 0), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(shaft.offset(i, -4, 0), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        // Dropped items: light, and they don't wander off on their own the way a cow does.
        itemUnder = new ItemEntity(level, tunnel.getX() - 4.5, tunnel.getY(), tunnel.getZ() + 0.5, new ItemStack(Items.OAK_PLANKS));
        itemAbove = new ItemEntity(level, site.getX() + 0.5, g, site.getZ() + 0.5, new ItemStack(Items.OAK_PLANKS));
        for (ItemEntity item : new ItemEntity[]{itemUnder, itemAbove}) {
            item.setDeltaMovement(Vec3.ZERO);
            item.setPickUpDelay(200);
            level.addFreshEntity(item);
        }
        itemUnderStart = itemUnder.position();
        itemAboveStart = itemAbove.position();
        player.setGameMode(GameType.SURVIVAL);
        player.getAbilities().invulnerable = true;
        player.getAbilities().flying = false;
        player.onUpdateAbilities();
        player.teleportTo(tunnel.getX() + 3.5, tunnel.getY(), tunnel.getZ() + 0.5);
        player.setDeltaMovement(Vec3.ZERO);
        playerUnderStart = new Vec3(tunnel.getX() + 3.5, tunnel.getY(), tunnel.getZ() + 0.5);
        StormManager manager = StormManager.get(level);
        LOG.info("[autotest] underground test: tunnel at {} ({} below the surface), wind there {} m/s and above it {} m/s",
            tunnel, g - tunnel.getY(), Math.round(manager.windSpeedAt(tunnel.getX(), tunnel.getY() + 1, tunnel.getZ())),
            Math.round(manager.windSpeedAt(site.getX(), g + 1, site.getZ())));
        LOG.info("[autotest] sky exposure: tunnel {} surface {} passage end (3 in from the shaft) {} shaft bottom {}",
            String.format("%.2f", SkyExposure.at(level, tunnel.getX(), tunnel.getY() + 1, tunnel.getZ())),
            String.format("%.2f", SkyExposure.at(level, site.getX(), g + 1, site.getZ())),
            String.format("%.2f", SkyExposure.at(level, shaft.getX() + 3, shaft.getY() - 4, shaft.getZ())),
            String.format("%.2f", SkyExposure.at(level, shaft.getX(), shaft.getY() - 4, shaft.getZ())));
    }

    private static void checkUndergroundTest(ServerLevel level) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        if (itemUnder == null) {
            return;
        }
        LOG.info("[autotest] underground test, 3 s: item in the tunnel moved {}, player in the tunnel moved {}, item on the surface moved {}",
            String.format("%.1f", itemUnder.position().distanceTo(itemUnderStart)),
            String.format("%.1f", player.position().distanceTo(playerUnderStart)),
            String.format("%.1f", itemAbove.position().distanceTo(itemAboveStart)));
        player.setGameMode(GameType.SPECTATOR);
    }

    /** Clears every particle and lets the storm emitters build them up again from nothing. */
    private static void freshStormParticles(Minecraft mc) {
        mc.particleEngine.clearParticles();
        StormEffects.reset();
    }

    private static void report(Minecraft mc, String name) {
        TornadoState t = tornado();
        StormState s = storm();
        IntegratedServer server = mc.getSingleplayerServer();
        ServerLevel level = server.overworld();
        int debris = level.getEntities(ModEntities.DEBRIS.get(), e -> true).size();
        int serverStorms = StormManager.get(level).storms().size();
        LOG.info("[autotest] {}: fps={} particles={} serverStorms={} debrisEntities={} rain={} thunder={} cloudFade={} clientStorms={}",
            name, mc.getFps(), mc.particleEngine.countParticles(), serverStorms, debris,
            String.format("%.2f", mc.level.getRainLevel(1.0F)), String.format("%.2f", mc.level.getThunderLevel(1.0F)),
            String.format("%.2f", dev.storms.client.LocalWeather.cloudFade()), dev.storms.client.ClientStormManager.storms().size());
        ServerPlayer sp = server.getPlayerList().getPlayers().get(0);
        LOG.info("[autotest]   loose items={} hailstones on the ground={} (hail at server player ({}, {}): {})",
            level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(net.minecraft.world.entity.item.ItemEntity.class),
                e -> true).size(),
            countItems(level, ModItems.HAILSTONE.get()),
            (int) sp.getX(), (int) sp.getZ(), String.format("%.2f", StormManager.get(level).hailAt(sp.getX(), sp.getZ())));
        java.util.Map<String, Integer> kinds = new java.util.TreeMap<>();
        for (net.minecraft.world.entity.item.ItemEntity item : level.getEntities(EntityType.ITEM, e -> true)) {
            kinds.merge(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).getPath()
                + (item.lifespan < 6000 ? "(tornado)" : ""), item.getItem().getCount(), Integer::sum);
        }
        if (!kinds.isEmpty()) {
            LOG.info("[autotest]   item kinds: {}", kinds.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(12).toList());
        }
        if (controller != null) {
            LOG.info("[autotest]   drawn falling: insideControlledChunk={} outside={}",
                drawnAt(mc, controller.offset(3, 0, 2)), drawnAt(mc, controller.offset(14, 0, 0)));
        }
        if (dev.storms.client.LocalWeather.snowfall() > 0.01 || dev.storms.client.LocalWeather.whiteout() > 0.01) {
            LOG.info("[autotest]   snow: snowfall={} whiteout={} fogEnd={}",
                String.format("%.2f", dev.storms.client.LocalWeather.snowfall()),
                String.format("%.2f", dev.storms.client.LocalWeather.whiteout()), lastFogEnd);
        }
        if (s != null) {
            LOG.info("[autotest]   storm id={} phase={} at ({}, {}) base={} intensity={}", s.id, s.phase,
                (int) s.x, (int) s.z, (int) s.cloudBaseY, String.format("%.2f", s.intensity));
        }
        if (t != null) {
            LOG.info("[autotest]   tornado {} stage={} vMax={} rc={} rating={} funnelBottom={} height={} at ({}, {}) ground={}",
                t.id, t.stage, String.format("%.1f", t.vMax), String.format("%.1f", t.coreRadius), t.rating(),
                String.format("%.1f", t.vortex.funnelBottom()), (int) t.height(), (int) t.x, (int) t.z, (int) t.groundY);
            logFunnel(mc, t);
        }
    }

    /** Snow in the columns within {@code r} blocks of {@code center}: how many have any, and the deepest. */
    private static String snowIn(ServerLevel level, BlockPos center, int r) {
        int columns = 0;
        int layers = 0;
        int deepest = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, center.offset(dx, 0, dz));
                BlockState state = level.getBlockState(top);
                if (state.is(Blocks.SNOW)) {
                    int n = state.getValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS);
                    columns++;
                    layers += n;
                    deepest = Math.max(deepest, n);
                }
            }
        }
        int all = (2 * r + 1) * (2 * r + 1);
        return columns + "/" + all + " columns, " + layers + " layers, deepest " + deepest;
    }

    private static void logSiren(ServerLevel level, String when) {
        if (siren == null) {
            return;
        }
        BlockState state = level.getBlockState(siren);
        if (!state.is(ModBlocks.TORNADO_SIREN.get())) {
            LOG.info("[autotest] siren ({}): gone, now {}", when, describe(level, siren));
            return;
        }
        TornadoState t = null;
        for (StormState s : StormManager.get(level).storms()) {
            if (s.tornado != null) {
                t = s.tornado;
            }
        }
        LOG.info("[autotest] siren ({}): sounding={} armed={} light={} tornado {} blocks away", when,
            state.getValue(dev.storms.block.TornadoSirenBlock.SOUNDING), state.getValue(dev.storms.block.TornadoSirenBlock.ARMED),
            level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, siren),
            t == null ? "-" : (int) Math.hypot(t.x - siren.getX(), t.z - siren.getZ()));
    }

    private static TornadoState serverTornado(ServerLevel level) {
        for (StormState s : StormManager.get(level).storms()) {
            if (s.tornado != null) {
                return s.tornado;
            }
        }
        return null;
    }

    /** Three cows on open ground in the tornado's path, a few seconds ahead of it. */
    private static Vec3 flyerStart;
    private static double flyerWind;
    private static GameType flyerMode;

    /**
     * Puts the player beside the tornado, on its right flank where the wind is strongest but out
     * of its core, a few blocks up, in survival and flying with creative-style flight.
     */
    private static void startFlyer(ServerLevel level, boolean push) {
        StormsConfig.SERVER.affectFlyingPlayers.set(push);
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        if (flyerMode == null) {
            flyerMode = player.gameMode();
        }
        TornadoState t = serverTornado(level);
        if (t == null) {
            LOG.warn("[autotest] flying test: no tornado");
            flyerStart = null;
            return;
        }
        double speed = Math.max(1e-3, Math.hypot(t.vx, t.vz));
        double fx = t.vx / speed;
        double fz = t.vz / speed;
        double out = t.coreRadius * 2.0 + 8.0;
        double x = t.x - fz * out;
        double z = t.z + fx * out;
        level.getChunkAt(BlockPos.containing(x, 0, z));
        double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z)) + 5.0;
        player.setGameMode(GameType.SURVIVAL);
        player.getAbilities().mayfly = true;
        player.getAbilities().flying = true;
        player.getAbilities().invulnerable = true;
        player.onUpdateAbilities();
        player.teleportTo(x, y, z);
        player.setDeltaMovement(Vec3.ZERO);
        flyerStart = new Vec3(x, y, z);
        flyerWind = StormManager.get(level).windSpeedAt(x, y + 1.0, z);
    }

    private static void logFlyer(ServerLevel level, String setting) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        if (flyerStart == null) {
            return;
        }
        Vec3 moved = player.position().subtract(flyerStart);
        LOG.info("[autotest] flying test, {}: wind {} m/s, moved {} blocks across and {} up in 2.5 s, still flying={}, game mode {}",
            setting, Math.round(flyerWind), String.format("%.1f", moved.horizontalDistance()), String.format("%.1f", moved.y),
            player.getAbilities().flying, player.gameMode().getName());
    }

    private static void endFlyer(ServerLevel level) {
        StormsConfig.SERVER.affectFlyingPlayers.set(true);
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        player.setGameMode(flyerMode == null ? GameType.SPECTATOR : flyerMode);
        flyerMode = null;
    }

    /** Which dimensions have storms, by default and with a modpack's settings. */
    private static void logDimensions(ServerLevel level) {
        var server = level.getServer();
        java.util.List<? extends String> saved = StormsConfig.SERVER.dimensions.get();
        for (java.util.List<String> setting : java.util.List.of(java.util.List.of("minecraft:overworld"), java.util.List.of("*"),
                java.util.List.of("minecraft:overworld", "minecraft:the_nether"), java.util.List.<String>of())) {
            StormsConfig.SERVER.dimensions.set(setting);
            StringBuilder out = new StringBuilder();
            for (var key : java.util.List.of(net.minecraft.world.level.Level.OVERWORLD, net.minecraft.world.level.Level.NETHER,
                    net.minecraft.world.level.Level.END)) {
                ServerLevel l = server.getLevel(key);
                out.append(' ').append(key.identifier().getPath()).append('=').append(l != null && StormManager.supportsStorms(l));
            }
            LOG.info("[autotest] dimensions {}:{}", setting, out);
        }
        StormsConfig.SERVER.dimensions.set(saved);
        LOG.info("[autotest] dimensions back to {}: overworld={}", saved, StormManager.supportsStorms(level));
    }

    private static BlockPos sandPatch;
    private static final int SAND_HALF = 7;

    /**
     * Lays sand, three blocks deep, over a patch of ground 20 blocks from the fault on the
     * player's side, a little way along it, where the player will be while it shakes.
     */
    private static void laySandPatch(ServerLevel level, dev.storms.sim.Earthquake q, double toFault) {
        double[] p = new double[2];
        q.tracePoint(22.0, 0, p);
        laySandPatch(level, (int) Math.floor(p[0] - Math.cos(toFault) * 20.0), (int) Math.floor(p[1] - Math.sin(toFault) * 20.0), q);
    }

    /** Lays sand, three blocks deep, over a square of ground centred on (cx, cz). */
    private static void laySandPatch(ServerLevel level, int cx, int cz, dev.storms.sim.Earthquake q) {
        int laid = 0;
        for (int x = cx - SAND_HALF; x <= cx + SAND_HALF; x++) {
            for (int z = cz - SAND_HALF; z <= cz + SAND_HALF; z++) {
                level.getChunkAt(new BlockPos(x, 0, z));
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                BlockPos at = new BlockPos(x, top, z);
                BlockState state = level.getBlockState(at);
                if (state.is(net.minecraft.tags.BlockTags.LOGS) || !state.getFluidState().isEmpty()) {
                    continue;
                }
                level.setBlock(at.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                for (int d = 0; d < 3; d++) {
                    level.setBlock(at.below(d), Blocks.SAND.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                laid++;
            }
        }
        sandPatch = new BlockPos(cx, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz), cz);
        LOG.info("[autotest] sand patch of {} columns at {}, {} blocks from the fault, intensity {} there, share {}", laid, sandPatch,
            Math.round(q.distanceToFault(cx, cz)),
            String.format("%.1f", dev.storms.sim.Earthquake.intensity(q.magnitude, q.distanceToFault(cx, cz))),
            String.format("%.2f", dev.storms.sim.Earthquake.settledSandShare(dev.storms.sim.Earthquake.intensity(q.magnitude, q.distanceToFault(cx, cz)))));
    }

    /** Looking down at the sand patch. */
    private static double[] sandView() {
        BlockPos c = sandPatch;
        if (c == null) {
            return null;
        }
        return new double[]{c.getX() - 9.0, c.getY() + 9.0, c.getZ() - 9.0, c.getX() + 0.5, c.getY(), c.getZ() + 0.5};
    }

    private static void logSandPatch(ServerLevel level, String when) {
        BlockPos c = sandPatch;
        if (c == null) {
            return;
        }
        int sand = 0;
        int shaken = 0;
        int other = 0;
        for (int x = c.getX() - SAND_HALF; x <= c.getX() + SAND_HALF; x++) {
            for (int z = c.getZ() - SAND_HALF; z <= c.getZ() + SAND_HALF; z++) {
                for (int y = c.getY() - 8; y <= c.getY() + 4; y++) {
                    BlockState state = level.getBlockState(new BlockPos(x, y, z));
                    if (state.is(Blocks.SAND)) {
                        sand++;
                    } else if (state.is(dev.storms.registry.ModBlocks.SHAKEN_SAND.get())) {
                        shaken++;
                    }
                }
            }
        }
        LOG.info("[autotest] sand patch after the {}: {} shaken sand, {} sand left", when, shaken, sand);
        if (shaken == 0) {
            LOG.warn("[autotest] no shaken sand after the {}", when);
        }
    }

    private static Vec3 waterTornado;

    /** From high up behind the shore, looking down and out to sea at the tornado. */
    private static double[] waterTornadoView() {
        Vec3 w = waterTornado;
        BlockPos c = coast;
        if (w == null || c == null) {
            return null;
        }
        double sx = Math.cos(coastSeaward);
        double sz = Math.sin(coastSeaward);
        return new double[]{c.getX() - sx * 10.0, w.y + 36.0, c.getZ() - sz * 10.0, w.x, w.y + 10.0, w.z};
    }

    private static void placeRiders(ServerLevel level) {
        RIDERS.clear();
        TornadoState t = serverTornado(level);
        if (t == null) {
            LOG.warn("[autotest] ride test: no tornado");
            return;
        }
        double sp = Math.max(1e-3, Math.hypot(t.vx, t.vz));
        double fx = t.vx / sp;
        double fz = t.vz / sp;
        for (int i = 0; i < 3; i++) {
            double ahead = sp * 3.0 + 4.0 * i;
            double side = (i - 1) * 6.0;
            BlockPos at = BlockPos.containing(t.x + fx * ahead - fz * side, 0, t.z + fz * ahead + fx * side);
            level.getChunkAt(at);
            at = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at);
            var cow = EntityType.COW.create(level, EntitySpawnReason.COMMAND);
            cow.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            cow.setPersistenceRequired();
            level.addFreshEntity(cow);
            RIDERS.add(new Rider(cow));
        }
        LOG.info("[autotest] ride test: {} cows {} blocks ahead of an {} tornado (core radius {}, cloud base {} up)", RIDERS.size(),
            (int) (sp * 3.0), t.rating(), (int) t.coreRadius, (int) t.height());
    }

    private static void trackRiders(ServerLevel level) {
        TornadoState t = serverTornado(level);
        for (Rider r : RIDERS) {
            var cow = r.cow;
            if (cow.isRemoved()) {
                continue;
            }
            double rise = cow.getY() - r.start.y;
            double axis = Double.NaN;
            if (t != null) {
                t.axisCenter(cow.getY(), AXIS_SERVER);
                axis = Math.hypot(cow.getX() - AXIS_SERVER[0], cow.getZ() - AXIS_SERVER[1]);
            }
            if (rise > r.maxRise) {
                r.maxRise = rise;
                r.axisAtTop = axis;
                r.axisAfterTop = axis;
            } else if (r.maxRise > 10 && axis > r.axisAfterTop) {
                r.axisAfterTop = axis;
            }
            r.lastY = cow.getY();
        }
    }

    /** Beside the cow that has risen highest, level with it. */
    private static double[] riderCamera(Minecraft mc) {
        Rider best = null;
        for (Rider r : RIDERS) {
            if (!r.cow.isRemoved() && (best == null || r.lastY - r.start.y > best.lastY - best.start.y)) {
                best = r;
            }
        }
        TornadoState t = tornado();
        if (best == null || t == null) {
            return lastRiderCamera;
        }
        double cy = best.lastY;
        double sp = Math.max(1e-3, t.translationSpeed());
        double cx = t.x - t.vz / sp * 90.0 - t.vx / sp * 30.0;
        double cz = t.z + t.vx / sp * 90.0 - t.vz / sp * 30.0;
        lastRiderCamera = new double[]{cx, Math.max(cy, ground(mc, cx, cz) + 3), cz, t.x, Math.max(cy, t.groundY + 5), t.z};
        return lastRiderCamera;
    }

    private static void checkRiders(ServerLevel level) {
        for (Rider r : RIDERS) {
            LOG.info("[autotest] ride test: cow rose {} blocks, {} from the axis at the top, thrown out to {}; now alive={} {} blocks from where it started",
                String.format("%.1f", r.maxRise), String.format("%.1f", r.axisAtTop), String.format("%.1f", r.axisAfterTop),
                r.cow.isAlive(), (int) r.cow.position().distanceTo(r.start));
        }
    }

    private static void buildShelterTest(ServerLevel level) {
        TornadoState t = null;
        for (StormState s : StormManager.get(level).storms()) {
            if (s.tornado != null) {
                t = s.tornado;
            }
        }
        if (t == null) {
            LOG.warn("[autotest] shelter test: no tornado");
            return;
        }
        double sp = Math.max(1e-3, Math.hypot(t.vx, t.vz));
        double fx = t.vx / sp;
        double fz = t.vz / sp;
        hutSide[0] = -fz;
        hutSide[1] = fx;
        // Far enough ahead that the tornado arrives a few seconds into the step.
        BlockPos center = BlockPos.containing(t.x + fx * sp * 5.0, 0, t.z + fz * sp * 5.0);
        level.getChunkAt(center);
        int g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX(), center.getZ());
        hut = new BlockPos(center.getX(), g, center.getZ());
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 3; dy++) {
                    boolean shell = dy == -1 || dy == 3 || Math.abs(dx) == 2 || Math.abs(dz) == 2;
                    level.setBlock(hut.offset(dx, dy, dz), shell ? obsidian : Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        }
        // Clear the open-air spot beside it too, so nothing else shelters the other cow.
        BlockPos open = BlockPos.containing(hut.getX() + hutSide[0] * 7.0, 0, hut.getZ() + hutSide[1] * 7.0);
        open = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, open);
        cowInside = EntityType.COW.create(level, EntitySpawnReason.COMMAND);
        cowOutside = EntityType.COW.create(level, EntitySpawnReason.COMMAND);
        cowInside.snapTo(hut.getX() + 0.5, hut.getY(), hut.getZ() + 0.5);
        cowOutside.snapTo(open.getX() + 0.5, open.getY(), open.getZ() + 0.5);
        cowInside.setPersistenceRequired();
        cowOutside.setPersistenceRequired();
        // Keep the hut's chunks loaded until the check: the camera only gets there a tick later,
        // and if the tornado has run on far from where it was, the cows would be unloaded first.
        shelterChunks.clear();
        for (BlockPos p : new BlockPos[]{hut, open}) {
            ChunkPos c = ChunkPos.containing(p);
            if (shelterChunks.add(c)) {
                level.setChunkForced(c.x(), c.z(), true);
            }
        }
        level.addFreshEntity(cowInside);
        level.addFreshEntity(cowOutside);
        cowInsideStart = cowInside.position();
        cowOutsideStart = cowOutside.position();
        LOG.info("[autotest] shelter test: hut at {} on the tornado's path ({} blocks ahead), open-air cow at {}", hut,
            (int) Math.hypot(hut.getX() - t.x, hut.getZ() - t.z), open);
    }

    private static void checkShelterTest(ServerLevel level) {
        if (hut == null || cowInside == null) {
            return;
        }
        int standing = 0;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 3; dy++) {
                    if (level.getBlockState(hut.offset(dx, dy, dz)).is(Blocks.OBSIDIAN)) {
                        standing++;
                    }
                }
            }
        }
        double nearest = Double.MAX_VALUE;
        for (StormState s : StormManager.get(level).storms()) {
            if (s.tornado != null) {
                nearest = Math.min(nearest, Math.hypot(s.tornado.x - hut.getX(), s.tornado.z - hut.getZ()));
            }
        }
        LOG.info("[autotest] shelter test: hut obsidian standing={}/{} tornado now {} blocks away", standing, 25 * 2 + 4 * 4 * 3,
            (int) nearest);
        LOG.info("[autotest] shelter test: cow inside alive={} moved={} still inside={}; cow outside alive={} moved={}",
            cowInside.isAlive(), String.format("%.1f", cowInside.position().distanceTo(cowInsideStart)),
            Math.abs(cowInside.getX() - hut.getX() - 0.5) < 1.6 && Math.abs(cowInside.getZ() - hut.getZ() - 0.5) < 1.6
                && cowInside.getY() < hut.getY() + 3,
            cowOutside.isAlive(), String.format("%.1f", cowOutside.position().distanceTo(cowOutsideStart)));
        for (var cow : new net.minecraft.world.entity.LivingEntity[]{cowInside, cowOutside}) {
            var source = cow.getLastDamageSource();
            LOG.info("[autotest]   shelter cow: health {} removed {} ({}), last hurt by {}", String.format("%.1f", cow.getHealth()), cow.isRemoved(),
                cow.getRemovalReason(), source == null ? "nothing" : source.getMsgId());
        }
        for (ChunkPos c : shelterChunks) {
            level.setChunkForced(c.x(), c.z(), false);
        }
        shelterChunks.clear();
    }

    private static final java.util.Set<ChunkPos> shelterChunks = new java.util.HashSet<>();

    /** What the weather renderer draws falling on a column: vanilla's choice unless the mod decides. */
    private static String drawnAt(Minecraft mc, BlockPos pos) {
        net.minecraft.world.level.biome.Biome.Precipitation p = dev.storms.client.LocalWeather.columnPrecipitation(mc.level, pos);
        return p == null ? "biome:" + mc.level.getBiome(pos).value().getPrecipitationAt(pos, mc.level.getSeaLevel()) : p.toString();
    }

    /** The funnel's radius in fifths from the ground up, and how many quads the storm meshes drew last frame. */
    private static void logFunnel(Minecraft mc, TornadoState t) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 5; i++) {
            sb.append(String.format(" %d%%: r %.1f", i * 20 + 10, t.funnelRadius(t.groundY + (i * 0.2 + 0.1) * t.height())));
        }
        LOG.info("[autotest]   funnel radius by height:{}; mesh quads last frame {}, funnel bottom {}", sb,
            dev.storms.client.render.StormMeshes.funnelQuads(), String.format("%.1f", t.vortex.funnelBottom()));
    }

    // ---- Storm shelter attributes, storm lightning, pinned storms and dimensionFrequencies

    /** While set, the current step doesn't go on until it answers true. */
    private static volatile java.util.function.BooleanSupplier holdUntil;
    /** Set by the restart test: once the world has been saved and left, open it again. */
    private static volatile boolean reopenWorld;
    private static final String SCORE = "storms_test";
    private static BlockPos windPad;
    private static final List<Mob> TEST_ZOMBIES = new ArrayList<>();
    private static final double[] ZOMBIE_RESISTANCE = {0.0, 0.5, 1.0};
    /** Where the player and the zombies were put, and where they stood once settled. */
    private static final List<Vec3> testStarts = new ArrayList<>();
    private static final List<Vec3> testAnchors = new ArrayList<>();
    private static final double[] quakePath = new double[2];
    private static final Vec3[] quakeLast = new Vec3[2];
    private static double shakeFree;
    private static double shakeSteady;
    private static double rawShakeSteady;
    private static final java.util.Map<java.util.UUID, String> BOLTS = new java.util.concurrent.ConcurrentHashMap<>();
    private static int taggedTicks;
    private static int untaggedTicks;
    private static int pinnedHurricane;
    private static int pinnedSupercell;
    private static int pinnedRainstorm;
    private static volatile boolean trackTornadoes;
    private static final java.util.Map<Integer, String> TORNADOES = new java.util.concurrent.ConcurrentHashMap<>();
    /** The furthest each pinned storm has been from its anchor while the server ticked. */
    private static final java.util.Map<Integer, Double> PIN_FURTHEST = new java.util.concurrent.ConcurrentHashMap<>();
    private static final List<Mob> CORE_ZOMBIES = new ArrayList<>();
    private static final List<Vec3> CORE_STARTS = new ArrayList<>();
    private static final double[] CORE_MOVED = new double[3];
    private static Vec3 coreClientStart;
    private static volatile boolean coreMature;
    private static BlockPos visualCoast;
    private static int boltShots;
    private static int flashShots;
    private static final java.util.Set<Integer> BOLTS_SHOT = new java.util.HashSet<>();
    private static boolean underArrived;
    private static int lightningStorm;
    private static BlockPos naturalCoast;
    private static volatile boolean trackNatural;
    private static final java.util.Set<Integer> SEEN_STORMS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final java.util.Set<Integer> SEEN_QUAKES = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static double coreClientMoved;
    private static int coreTornado;
    private static int savedMaxStorms;
    private static double savedSpawnChance;
    private static long sprintStarted;

    /**
     * Runs a command as the server and returns its result, the way a datapack's {@code execute
     * store result} sees it (0 if it failed).
     */
    private static int run(ServerLevel level, String cmd) {
        var server = level.getServer();
        var source = server.createCommandSourceStack();
        if (server.getScoreboard().getObjective(SCORE) == null) {
            server.getCommands().performPrefixedCommand(source, "scoreboard objectives add " + SCORE + " dummy");
        }
        server.getCommands().performPrefixedCommand(source, "scoreboard players set #result " + SCORE + " -1");
        server.getCommands().performPrefixedCommand(source, "execute store result score #result " + SCORE + " run " + cmd);
        var objective = server.getScoreboard().getObjective(SCORE);
        var info = server.getScoreboard().getPlayerScoreInfo(net.minecraft.world.scores.ScoreHolder.forNameOnly("#result"), objective);
        int result = info == null ? Integer.MIN_VALUE : info.value();
        LOG.info("[autotest] /{} -> {}", cmd, result);
        return result;
    }

    /** Runs a command as the player, so that what it says comes to their chat. */
    private static void runAsPlayer(ServerLevel level, String cmd) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        level.getServer().getCommands().performPrefixedCommand(player.createCommandSourceStack(), cmd);
    }

    /** Starts a /tick sprint and holds the steps until it has run its course. */
    /**
     * The shore of the deep ocean nearest {@code from}, a little inland, with every player moved
     * there and {@link #coastSeaward} set; or null.
     */
    private static BlockPos findCoast(ServerLevel level, BlockPos from) {
        // Deep ocean is only ever found in a big ocean, so its shore is a real coast.
        var found = level.findClosestBiome3d(b -> b.is(net.minecraft.tags.BiomeTags.IS_DEEP_OCEAN)
            && b.value().getPrecipitationAt(from.atY(level.getSeaLevel()), level.getSeaLevel())
                == net.minecraft.world.level.biome.Biome.Precipitation.RAIN,
            from, 6400, 32, 64);
        if (found == null) {
            LOG.warn("[autotest] no ocean within 6400 blocks");
            return null;
        }
        // Walk back from the sea toward where the search started to the shore, then a little inland.
        BlockPos sea = found.getFirst();
        double dx = from.getX() - sea.getX();
        double dz = from.getZ() - sea.getZ();
        double len = Math.hypot(dx, dz);
        dx /= len;
        dz /= len;
        double x = sea.getX();
        double z = sea.getZ();
        for (int i = 0; i < 400 && level.getBiome(BlockPos.containing(x, level.getSeaLevel(), z)).is(net.minecraft.tags.BiomeTags.IS_OCEAN); i++) {
            x += dx * 8.0;
            z += dz * 8.0;
        }
        x += dx * 24.0;
        z += dz * 24.0;
        level.getChunk((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
        BlockPos c = BlockPos.containing(x, y, z);
        coastSeaward = Math.atan2(-dz, -dx);
        for (ServerPlayer sp : level.players()) {
            sp.teleportTo(c.getX() + 0.5, y + 1, c.getZ() + 0.5);
        }
        LOG.info("[autotest] deep ocean found at {} ({} blocks away); shore at {} biome={} sea share {} bearing {} (from the walk {})",
            sea, (int) len, c, level.getBiome(c).unwrapKey().map(k -> k.identifier().toString()).orElse("?"),
            seaShare(level, c.getX(), c.getZ()), StormManager.get(level).seawardBearing(c.getX(), c.getZ()),
            String.format("%.2f", coastSeaward));
        return c;
    }

    private static void sprint(Minecraft mc, String time) {
        IntegratedServer server = mc.getSingleplayerServer();
        boolean[] seen = {false};
        sprintStarted = System.currentTimeMillis();
        command(mc, "tick sprint " + time);
        holdUntil = () -> {
            boolean sprinting = server.tickRateManager().isSprinting();
            seen[0] |= sprinting;
            if (seen[0] && !sprinting) {
                LOG.info("[autotest] /tick sprint {} took {} s", time, (System.currentTimeMillis() - sprintStarted) / 1000);
                return true;
            }
            return false;
        };
    }

    private static String describeStorms(ServerLevel level) {
        List<String> out = new ArrayList<>();
        for (StormState s : StormManager.get(level).storms()) {
            out.add(s.kind.id() + " #" + s.id + (s.pinned ? " (pinned)" : ""));
        }
        return out.isEmpty() ? "(none)" : String.join(", ", out);
    }

    /** A bare stone floor with open sky, a category 5 hurricane pinned with its eyewall to the west, and three zombies. */
    private static void buildWindTest(ServerLevel level) {
        BlockPos c = groundNear(level, 0, 240);
        level.getChunkAt(c);
        int top = level.getSeaLevel() + 2;
        for (int dx = -18; dx <= 18; dx++) {
            for (int dz = -26; dz <= 26; dz++) {
                level.getChunkAt(c.offset(dx, 0, dz));
                top = Math.max(top, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c.getX() + dx, c.getZ() + dz));
            }
        }
        for (int dx = -18; dx <= 18; dx++) {
            for (int dz = -26; dz <= 26; dz++) {
                level.setBlock(new BlockPos(c.getX() + dx, top, c.getZ() + dz), Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                for (int dy = 1; dy <= 34; dy++) {
                    level.setBlock(new BlockPos(c.getX() + dx, top + dy, c.getZ() + dz), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
        windPad = new BlockPos(c.getX(), top + 1, c.getZ());
        int id = run(level, String.format(java.util.Locale.ROOT, "storms hurricane 5 %d %d %d pinned 0", c.getX() - 110, top, c.getZ()));
        StormState s = StormManager.get(level).byId(id);
        LOG.info("[autotest] wind test: floor at {}; /storms hurricane returned {}: {} category {} eyewall radius {} pinned={} radius {} speed {}",
            windPad, id, s == null ? "no such storm" : s.kind.id() + " #" + s.id, s == null ? 0 : s.category(),
            s == null ? 0 : Math.round(s.eyewallRadius()), s != null && s.pinned, s == null ? 0 : s.pinRadius,
            s == null ? 0 : String.format("%.2f", s.speed()));
        for (Mob z : TEST_ZOMBIES) {
            z.discard();
        }
        TEST_ZOMBIES.clear();
        testStarts.clear();
        testStarts.add(new Vec3(windPad.getX() - 11.5, windPad.getY(), windPad.getZ() + 18.5));
        for (int i = 0; i < 3; i++) {
            Mob z = spawnStill(level, EntityType.ZOMBIE, windPad.offset(-4 + 8 * i, 0, 18), 180.0F);
            // A mob without AI isn't moved at all, by the wind or anything else: these keep their AI
            // but can't walk or look for the player.
            z.setNoAi(false);
            z.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).setBaseValue(0.0);
            z.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE).setBaseValue(0.0);
            z.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
            TEST_ZOMBIES.add(z);
            testStarts.add(z.position());
            run(level, "attribute " + z.getStringUUID() + " storms:wind_resistance base set " + ZOMBIE_RESISTANCE[i]);
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        player.setGameMode(GameType.SURVIVAL);
        player.getAbilities().invulnerable = true;
        player.onUpdateAbilities();
        LOG.info("[autotest] wind at the floor: {} m/s", Math.round(StormManager.get(level).windSpeedAt(windPad.getX(), windPad.getY() + 1, windPad.getZ() + 18)));
    }

    private static void resetWindTest(ServerLevel level, double playerResistance) {
        run(level, "attribute @p storms:wind_resistance base set " + playerResistance);
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        Vec3 p = testStarts.get(0);
        player.teleportTo(p.x, p.y, p.z);
        player.setDeltaMovement(Vec3.ZERO);
        for (int i = 0; i < TEST_ZOMBIES.size(); i++) {
            Mob z = TEST_ZOMBIES.get(i);
            Vec3 at = testStarts.get(i + 1);
            z.teleportTo(at.x, at.y, at.z);
            z.setDeltaMovement(Vec3.ZERO);
        }
    }

    /** Lets the player and the zombies settle for a few ticks, then measures from where they stand. */
    private static CameraRig windRig() {
        return m -> {
            if (stepTick <= 4) {
                m.player.setDeltaMovement(Vec3.ZERO);
            }
            if (stepTick == 4) {
                onServer(m, AutoTest::anchorTest);
            }
            return null;
        };
    }

    private static void anchorTest(ServerLevel level) {
        testAnchors.clear();
        testAnchors.add(level.getServer().getPlayerList().getPlayers().get(0).position());
        for (Mob z : TEST_ZOMBIES) {
            testAnchors.add(z.position());
        }
    }

    private static void logWindTest(ServerLevel level, String playerResistance) {
        if (testAnchors.size() < 4) {
            LOG.warn("[autotest] wind test: nothing measured");
            return;
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        double client = Minecraft.getInstance().player == null ? -1
            : StormShelterView.of(Minecraft.getInstance().player);
        StormManager manager = StormManager.get(level);
        for (Mob z : TEST_ZOMBIES) {
            LOG.info("[autotest]   zombie: removed={} onGround={} noAi={} at {} wind there {} m/s, sky {}, resistance {}", z.isRemoved(), z.onGround(),
                z.isNoAi(), z.blockPosition(), Math.round(manager.windSpeedAt(z.getX(), z.getY() + 1, z.getZ())),
                String.format("%.2f", SkyExposure.of(z)), dev.storms.server.StormShelter.of(z, dev.storms.registry.ModAttributes.WIND_RESISTANCE));
        }
        LOG.info("[autotest] wind resistance, 25 ticks in the eyewall: player at {} (client sees {}) moved {} blocks; zombies at 0 / 0.5 / 1 moved {} / {} / {} blocks",
            playerResistance, String.format("%.2f", client), String.format("%.1f", player.position().subtract(testAnchors.get(0)).horizontalDistance()),
            String.format("%.1f", TEST_ZOMBIES.get(0).position().subtract(testAnchors.get(1)).horizontalDistance()),
            String.format("%.1f", TEST_ZOMBIES.get(1).position().subtract(testAnchors.get(2)).horizontalDistance()),
            String.format("%.1f", TEST_ZOMBIES.get(2).position().subtract(testAnchors.get(3)).horizontalDistance()));
    }

    /** The local player's wind resistance as the client sees it. */
    private static final class StormShelterView {
        static double of(net.minecraft.world.entity.player.Player p) {
            return dev.storms.server.StormShelter.of(p, dev.storms.registry.ModAttributes.WIND_RESISTANCE);
        }
    }

    private static void endWindTest(ServerLevel level) {
        run(level, "attribute @p storms:wind_resistance base set 0");
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "storms clear");
    }

    /** A Weather Controller's own strike, in a chunk 300 blocks east of the supercell. */
    private static void controllerStrike(ServerLevel level) {
        BlockPos at = windPad.offset(48, 0, -48);
        ChunkPos chunk = ChunkPos.containing(at);
        try {
            Method strike = dev.storms.block.WeatherControllerBlock.class.getDeclaredMethod("strike", ServerLevel.class, BlockPos.class,
                net.minecraft.util.RandomSource.class);
            strike.setAccessible(true);
            strike.invoke(null, level, at, level.getRandom());
        } catch (ReflectiveOperationException e) {
            LOG.warn("[autotest] couldn't make a Weather Controller strike: {}", e.toString());
        }
        // The controller's bolt is the new one in its chunk, there the moment it was made.
        for (LightningBolt bolt : level.getEntities(EntityType.LIGHTNING_BOLT,
            b -> !BOLTS.containsKey(b.getUUID()) && ChunkPos.containing(b.blockPosition()).equals(chunk))) {
            BOLTS.put(bolt.getUUID(), bolt.entityTags().contains(StormManager.STORM_LIGHTNING_TAG) ? "controller tagged" : "controller untagged");
        }
    }

    /** An EF3 held still over the floor, and two zombies, one with a wind resistance of 1. */
    private static void startCoreTest(ServerLevel level) {
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "storms clear");
        StormState s = StormManager.get(level).createTornado(windPad.getX() + 0.5, windPad.getZ() + 0.5, 0.0, EnhancedFujita.EF3);
        coreTornado = s.id;
        holdCoreTornado(level);
        for (Mob z : CORE_ZOMBIES) {
            z.discard();
        }
        CORE_ZOMBIES.clear();
        for (int i = 0; i < 2; i++) {
            Mob z = spawnStill(level, EntityType.ZOMBIE, windPad.offset(-12 + 24 * i, 0, -20), 0.0F);
            z.setNoAi(false);
            z.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).setBaseValue(0.0);
            z.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE).setBaseValue(0.0);
            z.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
            run(level, "effect give " + z.getStringUUID() + " minecraft:resistance infinite 255 true");
            run(level, "attribute " + z.getStringUUID() + " storms:wind_resistance base set " + (i == 0 ? 1 : 0));
            CORE_ZOMBIES.add(z);
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        player.teleportTo(windPad.getX() + 0.5, windPad.getY(), windPad.getZ() - 22.5);
        run(level, "attribute @p storms:wind_resistance base set 1");
    }

    private static void holdCoreTornado(ServerLevel level) {
        StormState s = StormManager.get(level).byId(coreTornado);
        coreMature = s != null && s.tornado != null && s.tornado.stage == dev.storms.sim.TornadoStage.MATURE;
        if (s != null) {
            s.vx = 0;
            s.vz = 0;
            if (s.tornado != null) {
                s.tornado.vx = 0;
                s.tornado.vz = 0;
            }
        }
    }

    /** Puts the player and the zombies on the tornado's axis. */
    private static void placeInCore(ServerLevel level) {
        StormState s = StormManager.get(level).byId(coreTornado);
        TornadoState t = s == null ? null : s.tornado;
        if (t == null) {
            LOG.warn("[autotest] core test: no tornado");
            return;
        }
        t.axisCenter(windPad.getY() + 1.0, AXIS_SERVER);
        double ax = AXIS_SERVER[0];
        double az = AXIS_SERVER[1];
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        player.teleportTo(ax, windPad.getY(), az);
        player.setDeltaMovement(Vec3.ZERO);
        for (int i = 0; i < CORE_ZOMBIES.size(); i++) {
            Mob z = CORE_ZOMBIES.get(i);
            z.teleportTo(ax - 1.5 + 3.0 * i, windPad.getY(), az + 1.5);
            z.setDeltaMovement(Vec3.ZERO);
        }
        coreClientStart = null;
        coreClientMoved = 0;
        java.util.Arrays.fill(CORE_MOVED, 0);
        LOG.info("[autotest] core test: {} {} at ({}, {}), core radius {}, the player and the zombies within 2 blocks of its axis",
            t.peakRating(), t.stage, Math.round(ax), Math.round(az), Math.round(t.coreRadius));
    }

    private static void anchorCore(ServerLevel level) {
        CORE_STARTS.clear();
        CORE_STARTS.add(level.getServer().getPlayerList().getPlayers().get(0).position());
        for (Mob z : CORE_ZOMBIES) {
            CORE_STARTS.add(z.position());
        }
    }

    private static void trackCore(ServerLevel level) {
        if (CORE_STARTS.size() < 3) {
            return;
        }
        CORE_MOVED[0] = Math.max(CORE_MOVED[0], level.getServer().getPlayerList().getPlayers().get(0).position().distanceTo(CORE_STARTS.get(0)));
        for (int i = 0; i < CORE_ZOMBIES.size(); i++) {
            CORE_MOVED[i + 1] = Math.max(CORE_MOVED[i + 1], CORE_ZOMBIES.get(i).position().distanceTo(CORE_STARTS.get(i + 1)));
        }
    }

    private static void endCoreTest(ServerLevel level) {
        LOG.info("[autotest] in an EF3's core for 55 ticks: player at 1 moved at most {} blocks (on its own client {}), zombie at 1 {} blocks, "
                + "zombie at 0 {} blocks (rose {})",
            String.format("%.2f", CORE_MOVED[0]), String.format("%.2f", coreClientMoved), String.format("%.2f", CORE_MOVED[1]),
            String.format("%.1f", CORE_MOVED[2]), CORE_STARTS.size() < 3 ? "?" : String.format("%.1f", CORE_ZOMBIES.get(1).getY() - CORE_STARTS.get(2).y));
        for (Mob z : CORE_ZOMBIES) {
            z.discard();
        }
        CORE_ZOMBIES.clear();
        run(level, "attribute @p storms:wind_resistance base set 0");
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "storms clear");
    }

    private static void startQuakeTest(ServerLevel level) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        player.teleportTo(windPad.getX() + 0.5, windPad.getY(), windPad.getZ() + 0.5);
        player.setDeltaMovement(Vec3.ZERO);
        run(level, "attribute @p storms:quake_resistance base set 0");
        for (int i = 0; i < 2; i++) {
            Mob z = TEST_ZOMBIES.get(i * 2);
            z.teleportTo(windPad.getX() - 3.5 + 7 * i, windPad.getY(), windPad.getZ() - 4.5);
            z.setDeltaMovement(Vec3.ZERO);
            run(level, "attribute " + z.getStringUUID() + " storms:wind_resistance base set 0");
            run(level, "attribute " + z.getStringUUID() + " storms:quake_resistance base set " + (i == 0 ? 0 : 1));
            quakePath[i] = 0;
            quakeLast[i] = z.position();
        }
        shakeFree = 0;
        shakeSteady = 0;
        rawShakeSteady = 0;
        run(level, String.format(java.util.Locale.ROOT, "storms earthquake 6.0 %d %d %d", windPad.getX() + 70, windPad.getY(), windPad.getZ()));
    }

    /** Through the quake: the view's shake as the client draws it, and how far the zombies are jostled. */
    private static CameraRig quakeRig() {
        return m -> {
            double shake = dev.storms.client.ClientQuakes.cameraShake();
            if (stepTick < 50) {
                shakeFree = Math.max(shakeFree, shake);
            } else if (stepTick >= 55) {
                shakeSteady = Math.max(shakeSteady, shake);
                rawShakeSteady = Math.max(rawShakeSteady, rawShake());
            }
            if (stepTick == 50) {
                command(m, "attribute @p storms:quake_resistance base set 1");
            }
            onServer(m, level -> {
                for (int i = 0; i < 2; i++) {
                    Mob z = TEST_ZOMBIES.get(i * 2);
                    quakePath[i] += z.position().distanceTo(quakeLast[i]);
                    quakeLast[i] = z.position();
                }
            });
            return null;
        };
    }

    private static double rawShake() {
        try {
            Field f = dev.storms.client.ClientQuakes.class.getDeclaredField("shake");
            f.setAccessible(true);
            return f.getDouble(null);
        } catch (ReflectiveOperationException e) {
            return -1;
        }
    }

    private static void endQuakeTest(ServerLevel level) {
        LOG.info("[autotest] quake resistance: view shake {} with resistance 0, {} with resistance 1 (the quake itself shaking {} then); "
                + "zombies jostled {} blocks with resistance 0, {} with resistance 1",
            String.format("%.3f", shakeFree), String.format("%.3f", shakeSteady), String.format("%.3f", rawShakeSteady),
            String.format("%.2f", quakePath[0]), String.format("%.2f", quakePath[1]));
        run(level, "attribute @p storms:quake_resistance base set 0");
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "storms clear");
    }

    private static void startSightTest(ServerLevel level) {
        for (Mob z : TEST_ZOMBIES) {
            z.discard();
        }
        TEST_ZOMBIES.clear();
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        player.setGameMode(GameType.SPECTATOR);
        run(level, "attribute @p storms:storm_sight base set 0");
        // Standing still, it faces north-east: put the floor in the thick dust just behind its wall.
        int id = run(level, String.format(java.util.Locale.ROOT, "storms sandstorm %d %d %d pinned 0", windPad.getX() - 55, windPad.getY(),
            windPad.getZ() + 55));
        StormState s = StormManager.get(level).byId(id);
        if (s != null) {
            s.phase = StormPhase.MATURE;
            s.phaseTicks = 0;
            s.phaseDuration = 20000;
            s.intensity = 1.0;
        }
    }

    /** On the floor in the dust, looking along it; logs how far off the fog closes in. */
    private static CameraRig sightRig(String sight) {
        return m -> {
            if (stepTick == 0 || windPad == null) {
                return null;
            }
            double[] cam = {windPad.getX() + 0.5, windPad.getY() + 1.8, windPad.getZ() + 20.5, windPad.getX() + 0.5, windPad.getY() + 4.0,
                windPad.getZ() - 60.0};
            if (stepTick == 70) {
                LOG.info("[autotest] storm sight {}: fog ends {} blocks off, dust overhead {}", sight, lastFogEnd,
                    String.format("%.2f", ClientStormManager.storms().stream().mapToDouble(st -> st.dustAt(cam[0], cam[2])).max().orElse(0)));
            }
            return cam;
        };
    }

    private static void startLightningTest(ServerLevel level) {
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "storms clear");
        BOLTS.clear();
        taggedTicks = 0;
        untaggedTicks = 0;
        int id = run(level, String.format(java.util.Locale.ROOT, "storms supercell %d %d %d pinned 0", windPad.getX(), windPad.getY(), windPad.getZ()));
        lightningStorm = id;
        StormState s = StormManager.get(level).byId(id);
        if (s != null) {
            s.phase = StormPhase.MATURE;
            s.phaseTicks = 0;
            s.phaseDuration = 20000;
            s.intensity = 1.0;
            s.precipitation = 1.5;
            s.tornadic = false;
        }
    }

    private static void watchLightning(ServerLevel level) {
        for (LightningBolt bolt : level.getEntities(EntityType.LIGHTNING_BOLT, e -> true)) {
            BOLTS.putIfAbsent(bolt.getUUID(), bolt.entityTags().contains(StormManager.STORM_LIGHTNING_TAG) ? "tagged" : "untagged");
        }
        var server = level.getServer();
        var source = server.createCommandSourceStack();
        if (server.getScoreboard().getObjective(SCORE) == null) {
            server.getCommands().performPrefixedCommand(source, "scoreboard objectives add " + SCORE + " dummy");
        }
        server.getCommands().performPrefixedCommand(source, "execute store success score #tagged " + SCORE
            + " if entity @e[type=minecraft:lightning_bolt,tag=storms.storm_lightning]");
        server.getCommands().performPrefixedCommand(source, "execute store success score #untagged " + SCORE
            + " if entity @e[type=minecraft:lightning_bolt,tag=!storms.storm_lightning]");
        var objective = server.getScoreboard().getObjective(SCORE);
        var tagged = server.getScoreboard().getPlayerScoreInfo(net.minecraft.world.scores.ScoreHolder.forNameOnly("#tagged"), objective);
        var untagged = server.getScoreboard().getPlayerScoreInfo(net.minecraft.world.scores.ScoreHolder.forNameOnly("#untagged"), objective);
        taggedTicks += tagged != null && tagged.value() > 0 ? 1 : 0;
        untaggedTicks += untagged != null && untagged.value() > 0 ? 1 : 0;
    }

    private static void logLightning(ServerLevel level) {
        java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
        for (String v : BOLTS.values()) {
            counts.merge(v, 1, Integer::sum);
        }
        StormState s = StormManager.get(level).byId(lightningStorm);
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        LOG.info("[autotest] lightning tag: bolts seen {}; ticks when execute found a tagged bolt {}, an untagged one {} "
                + "(the supercell: {} intensity {} precipitation {} at ({}, {}); the player at ({}, {}))",
            counts, taggedTicks, untaggedTicks, s == null ? "gone" : s.phase, s == null ? 0 : String.format("%.2f", s.intensity),
            s == null ? 0 : String.format("%.2f", s.precipitation), s == null ? 0 : (int) s.x, s == null ? 0 : (int) s.z,
            (int) player.getX(), (int) player.getZ());
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "storms clear");
    }

    private static void createPinnedStorms(ServerLevel level) {
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "storms clear");
        TORNADOES.clear();
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        player.setGameMode(GameType.SPECTATOR);
        player.teleportTo(windPad.getX() + 0.5, windPad.getY() + 20, windPad.getZ() + 0.5);
        int y = windPad.getY();
        pinnedHurricane = run(level, String.format(java.util.Locale.ROOT, "storms hurricane 5 %d %d %d pinned 0", windPad.getX(), y, windPad.getZ()));
        pinnedSupercell = run(level, String.format(java.util.Locale.ROOT, "storms supercell %d %d %d pinned 150 EF4",
            windPad.getX() + 600, y, windPad.getZ()));
        pinnedRainstorm = run(level, String.format(java.util.Locale.ROOT, "storms rainstorm %d %d %d pinned 50", windPad.getX() - 500, y, windPad.getZ()));
        logPinned(level, "just pinned");
        runAsPlayer(level, "storms list");
    }

    private static void logPinned(ServerLevel level, String when) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        StormManager manager = StormManager.get(level);
        for (int id : new int[]{pinnedHurricane, pinnedSupercell, pinnedRainstorm}) {
            StormState s = manager.byId(id);
            if (s == null) {
                LOG.info("[autotest] {}: storm #{} is gone", when, id);
                continue;
            }
            LOG.info("[autotest] {}: {} #{} pinned={} anchor ({}, {}) radius {} lowest {} phase {} age {} {} blocks from its anchor "
                    + "(furthest so far {}), category {}, tornadoes so far {}, tornado now {}, tornadic={}",
                when, s.kind.id(), s.id, s.pinned, (int) s.anchorX, (int) s.anchorZ, s.pinRadius, s.lowestRating, s.phase, s.age,
                Math.round(Math.hypot(s.x - s.anchorX, s.z - s.anchorZ)), Math.round(PIN_FURTHEST.getOrDefault(id, 0.0)),
                s.isHurricane() ? s.category() : "-", s.tornadoCount,
                s.tornado == null ? "none" : s.tornado.peakRating() + " " + s.tornado.stage, s.tornadic);
        }
        java.util.Map<String, Integer> ratings = new java.util.TreeMap<>();
        for (String r : TORNADOES.values()) {
            ratings.merge(r, 1, Integer::sum);
        }
        LOG.info("[autotest] {}: tornadoes seen from the pinned supercell {}; alert at the player {}; all storms {}", when, ratings,
            TornadoAlerts.outlook(player).alert(), describeStorms(level));
    }

    @SubscribeEvent
    public static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        if (ENABLED && NO_ITEMS && event.getServer().getTickCount() % 5 == 0) {
            // Iris 1.11.4 with Complementary crashes drawing dropped items (vanilla's item_cutout
            // pipeline lacks the overlay sampler its program wants), so shader-pack runs clear them.
            for (ServerLevel level : event.getServer().getAllLevels()) {
                for (net.minecraft.world.entity.Entity e : level.getAllEntities()) {
                    if (e instanceof net.minecraft.world.entity.item.ItemEntity) {
                        e.discard();
                    }
                }
            }
        }
        if (ENABLED && trackNatural) {
            for (StormState s : StormManager.get(event.getServer().overworld()).storms()) {
                SEEN_STORMS.add(s.id);
            }
            for (var q : dev.storms.server.QuakeManager.get(event.getServer().overworld()).quakes()) {
                SEEN_QUAKES.add(q.id);
            }
        }
        if (!ENABLED || !trackTornadoes) {
            return;
        }
        StormManager manager = StormManager.existing(event.getServer().overworld());
        StormState s = manager == null ? null : manager.byId(pinnedSupercell);
        if (s != null && s.tornado != null && s.tornado.stage == dev.storms.sim.TornadoStage.MATURE) {
            TORNADOES.putIfAbsent(s.tornado.id, s.tornado.peakRating().name());
        }
        for (int id : new int[]{pinnedHurricane, pinnedSupercell, pinnedRainstorm}) {
            StormState p = manager == null ? null : manager.byId(id);
            if (p != null && p.pinned) {
                PIN_FURTHEST.merge(id, Math.hypot(p.x - p.anchorX, p.z - p.anchorZ), Math::max);
            }
        }
    }

    /** A storm saved by 1.10.0 (no pin fields) loads unpinned, and saves again without them. */
    private static void checkOldSave(ServerLevel level) {
        net.minecraft.nbt.CompoundTag storm = new net.minecraft.nbt.CompoundTag();
        storm.putInt("id", 7);
        storm.putString("kind", "hurricane");
        storm.putDouble("x", 10);
        storm.putDouble("z", 20);
        storm.putDouble("max_wind", 75);
        storm.putBoolean("tornadic", false);
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        list.add(storm);
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putInt("next_id", 8);
        tag.put("storms", list);
        @SuppressWarnings("deprecation")
        var codec = dev.storms.server.StormSavedData.TYPE.codec();
        var data = codec.parse(net.minecraft.nbt.NbtOps.INSTANCE, tag).getOrThrow();
        var again = codec.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, data).getOrThrow();
        LOG.info("[autotest] a 1.10.0 save loads and saves again as {}", again);
    }

    private static void unpinTest(ServerLevel level) {
        StormManager manager = StormManager.get(level);
        int first = run(level, "storms unpin " + pinnedHurricane);
        StormState h = manager.byId(pinnedHurricane);
        LOG.info("[autotest] unpinned hurricane #{}: the command returned {}, pinned now {}", pinnedHurricane, first, h != null && h.pinned);
        int again = run(level, "storms unpin " + pinnedHurricane);
        int missing = run(level, "storms unpin 99999");
        LOG.info("[autotest] /storms unpin again returned {}, for a storm that doesn't exist {}", again, missing);
        runAsPlayer(level, "storms list");
        // Keep it near the player, who watches it weaken over land.
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        if (h != null) {
            player.teleportTo(h.x, player.getY(), h.z);
        }
    }

    private static void startNaturalPinned(ServerLevel level) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayers().get(0);
        player.setGameMode(GameType.CREATIVE);
        savedMaxStorms = StormsConfig.SERVER.maxStormsPerDimension.get();
        savedSpawnChance = StormsConfig.SERVER.spawnChanceClear.get();
        StormsConfig.SERVER.maxStormsPerDimension.set(2);
        StormsConfig.SERVER.spawnChanceClear.set(1.0);
        int x = (int) player.getX();
        int y = (int) player.getY();
        int z = (int) player.getZ();
        run(level, String.format(java.util.Locale.ROOT, "storms supercell %d %d %d pinned 0", x + 900, y, z));
        run(level, String.format(java.util.Locale.ROOT, "storms supercell %d %d %d pinned 0", x - 900, y, z));
        run(level, String.format(java.util.Locale.ROOT, "storms rainstorm %d %d %d pinned 0", x, y, z + 900));
        run(level, String.format(java.util.Locale.ROOT, "storms rainstorm %d %d %d pinned 0", x, y, z - 900));
        run(level, String.format(java.util.Locale.ROOT, "storms hurricane 1 %d %d %d pinned 0", x + 900, y, z + 900));
        LOG.info("[autotest] natural spawning with pinned storms: maxStormsPerDimension 2, storms {}", describeStorms(level));
    }

    private static void endNatural(ServerLevel level, String when) {
        int natural = 0;
        int naturalRain = 0;
        for (StormState s : StormManager.get(level).storms()) {
            natural += s.pinned ? 0 : 1;
            naturalRain += !s.pinned && s.isRainstorm() ? 1 : 0;
        }
        // Rain storms have a cap of their own, so up to twice maxStormsPerDimension may come.
        LOG.info("[autotest] natural storms after 30 seconds at full chance {}: {} new ({} rain storms, {} others; each capped at {}); all storms {}",
            when, natural, naturalRain, natural - naturalRain, StormsConfig.SERVER.maxStormsPerDimension.get(), describeStorms(level));
        if (savedMaxStorms > 0) {
            StormsConfig.SERVER.maxStormsPerDimension.set(savedMaxStorms);
            StormsConfig.SERVER.spawnChanceClear.set(savedSpawnChance);
            savedMaxStorms = 0;
        }
    }

    /** A category 2 hurricane pinned 400 blocks out to sea, and natural hurricanes at full chance. */
    private static void startNaturalHurricane(ServerLevel level) {
        if (naturalCoast == null) {
            LOG.warn("[autotest] natural hurricane test: no coast");
            return;
        }
        naturalChance = StormsConfig.SERVER.spawnChanceClear.get();
        hurricaneFrequency = StormsConfig.SERVER.hurricaneFrequency.get();
        StormsConfig.SERVER.spawnChanceClear.set(1.0);
        StormsConfig.SERVER.hurricaneFrequency.set(10.0);
        int x = (int) (naturalCoast.getX() + Math.cos(coastSeaward) * 400.0);
        int z = (int) (naturalCoast.getZ() + Math.sin(coastSeaward) * 400.0);
        int id = run(level, String.format(java.util.Locale.ROOT, "storms hurricane 2 %d %d %d pinned 0", x, level.getSeaLevel(), z));
        LOG.info("[autotest] natural hurricanes beside a pinned one: hurricane #{} pinned at ({}, {}), over the sea={}", id, x, z,
            StormManager.get(level).environment().overWater(x, z));
    }

    private static void endNaturalHurricane(ServerLevel level) {
        StormsConfig.SERVER.spawnChanceClear.set(naturalChance);
        StormsConfig.SERVER.hurricaneFrequency.set(hurricaneFrequency);
        int pinned = 0;
        int natural = 0;
        for (StormState s : StormManager.get(level).storms()) {
            if (s.isHurricane()) {
                pinned += s.pinned ? 1 : 0;
                natural += s.pinned ? 0 : 1;
            }
        }
        LOG.info("[autotest] natural hurricanes after 30 seconds at full chance beside a pinned one: {} natural, {} pinned; all storms {}",
            natural, pinned, describeStorms(level));
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "storms clear");
    }

    private static void controllerWithPinned(ServerLevel level) {
        if (controller == null) {
            LOG.warn("[autotest] controller with pinned storms: no controller");
            return;
        }
        var server = level.getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "storms clear");
        int y = controller.getY();
        run(level, String.format(java.util.Locale.ROOT, "storms supercell %d %d %d pinned 0", controller.getX() + 600, y, controller.getZ()));
        run(level, String.format(java.util.Locale.ROOT, "storms rainstorm %d %d %d pinned 0", controller.getX() - 600, y, controller.getZ()));
        StormManager manager = StormManager.get(level);
        LOG.info("[autotest] controller with pinned storms: maxStormsPerDimension {}, storms {} ({} unpinned)",
            StormsConfig.SERVER.maxStormsPerDimension.get(), describeStorms(level), manager.unpinnedCount());
        // A tornado (through callTornado), a supercell (through call), then a rain storm that the
        // two unpinned storms now there should turn away.
        callFromController(level, controller, CalledStorm.TORNADO, CalledStorm.SUPERCELL, CalledStorm.RAINSTORM);
        LOG.info("[autotest] controller with pinned storms, after calling: storms {} ({} unpinned)", describeStorms(level),
            manager.unpinnedCount());
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "storms clear");
    }

    /** A category 4 hurricane pinned out at sea off the coast, its eyewall's winds on the shore. */
    private static void startStormySea(ServerLevel level) {
        if (visualCoast == null) {
            LOG.warn("[autotest] stormy sea: no coast");
            return;
        }
        int x = (int) (visualCoast.getX() + Math.cos(coastSeaward) * 125.0);
        int z = (int) (visualCoast.getZ() + Math.sin(coastSeaward) * 125.0);
        int id = run(level, String.format(java.util.Locale.ROOT, "storms hurricane 4 %d %d %d pinned 0", x, level.getSeaLevel(), z));
        StormState s = StormManager.get(level).byId(id);
        LOG.info("[autotest] stormy sea: hurricane #{} pinned at ({}, {}), eyewall radius {}, wind on the shore {} m/s", id, x, z,
            s == null ? "?" : Math.round(s.eyewallRadius()),
            Math.round(StormManager.get(level).windSpeedAt(visualCoast.getX(), level.getSeaLevel() + 3, visualCoast.getZ())));
    }

    /**
     * On the shore, looking out to sea: from {@code back} blocks inland of the coast and
     * {@code up} above the sea, at a point {@code ahead} blocks out, {@code lift} blocks up.
     */
    private static BlockPos fireCam;
    private static BlockPos fireSite;
    private static BlockPos charredPile;
    private static net.minecraft.world.entity.animal.cow.Cow hotCow;

    /** A forest, with a clearing to watch it burn from 60 blocks off. */
    private static void findFireSite(ServerLevel level) {
        BlockPos from = level.getServer().getPlayerList().getPlayers().get(0).blockPosition();
        var found = level.findClosestBiome3d(b -> b.is(net.minecraft.world.level.biome.Biomes.FOREST)
            || b.is(net.minecraft.world.level.biome.Biomes.BIRCH_FOREST), from, 6400, 32, 64);
        if (found == null) {
            LOG.warn("[autotest] no forest within 6400 blocks");
            return;
        }
        BlockPos f = found.getFirst();
        int camX = f.getX() - 60;
        int camZ = f.getZ();
        level.getChunk(camX >> 4, camZ >> 4);
        level.getChunk(f.getX() >> 4, f.getZ() >> 4);
        fireCam = new BlockPos(camX, level.getHeight(Heightmap.Types.MOTION_BLOCKING, camX, camZ), camZ);
        fireSite = new BlockPos(f.getX(), level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, f.getX(), f.getZ()), f.getZ());
        for (ServerPlayer sp : level.players()) {
            sp.teleportTo(camX + 0.5, fireCam.getY() + 16, camZ + 0.5);
        }
        LOG.info("[autotest] forest found at {} ({} blocks away), biome {}", fireSite, (int) Math.sqrt(from.distSqr(fireSite)),
            level.getBiome(fireSite).unwrapKey().map(k -> k.identifier().toString()).orElse("?"));
    }

    /** Sets the forest alight along a line across the view, and lets it spread fast. */
    private static void startFire(ServerLevel level) {
        if (fireSite == null) {
            return;
        }
        StormsConfig.SERVER.firestormSpread.set(2.5);
        int id = run(level, String.format(java.util.Locale.ROOT, "storms firestorm %d %d %d", fireSite.getX(), fireSite.getY(), fireSite.getZ()));
        int lit = 0;
        for (int i = -4; i <= 4; i++) {
            if (dev.storms.server.FireManager.get(level).ignite(fireSite.getX() - 10, fireSite.getZ() + i * 8) != null) {
                lit++;
            }
        }
        var fires = dev.storms.server.FireManager.get(level).fires();
        LOG.info("[autotest] /storms firestorm returned {}; {} more patches lit; fires {}, burning cells {}", id, lit, fires.size(),
            fires.isEmpty() ? 0 : fires.get(0).burning().size());
    }

    private static void logFire(Minecraft m, String when) {
        IntegratedServer server = m.getSingleplayerServer();
        server.execute(() -> {
            ServerLevel level = server.overworld();
            var fires = dev.storms.server.FireManager.get(level).fires();
            int burning = 0;
            int smoking = 0;
            int burned = 0;
            for (var f : fires) {
                burning += f.burning().size();
                smoking += f.smoking().size();
                burned += f.burnedCount();
            }
            LOG.info("[autotest] {}: {} fires, {} cells burning, {} smoking, {} burned out", when, fires.size(), burning, smoking, burned);
        });
        LOG.info("[autotest] {} (client): {} quads of fire and smoke, {} burning cells within 100 blocks, haze {}", when,
            dev.storms.client.render.StormMeshes.fireQuads(),
            fireSite == null ? 0 : dev.storms.client.ClientFires.burningNear(fireSite.getX(), fireSite.getZ(), 100.0),
            String.format("%.2f", dev.storms.client.ClientFires.haze()));
    }

    /** From above the clearing, looking at the fire (raised by {@code lift} to take in the smoke above it). */
    private static double[] fireView(Minecraft m, double up, double lift) {
        if (fireCam == null || fireSite == null) {
            return null;
        }
        return new double[]{fireCam.getX() + 0.5, fireCam.getY() + up, fireCam.getZ() + 0.5, fireSite.getX() + 0.5, fireSite.getY() + 4.0 + lift,
            fireSite.getZ() + 0.5};
    }

    /** Well back from the fire and up, to see the plumes rise from it in the rain. */
    private static double[] douseView(Minecraft m) {
        if (fireCam == null || fireSite == null) {
            return null;
        }
        double dx = fireCam.getX() - fireSite.getX();
        double dz = fireCam.getZ() - fireSite.getZ();
        double len = Math.max(1.0, Math.hypot(dx, dz));
        double x = fireSite.getX() + dx / len * 140.0;
        double z = fireSite.getZ() + dz / len * 140.0;
        return new double[]{x, fireSite.getY() + 40.0, z, fireSite.getX() + 0.5, fireSite.getY() + 45.0, fireSite.getZ() + 0.5};
    }

    /** From a long way off and low down, at night, across the trees. */
    private static double[] farFireView(Minecraft m) {
        if (fireCam == null || fireSite == null) {
            return null;
        }
        double dx = fireCam.getX() - fireSite.getX();
        double dz = fireCam.getZ() - fireSite.getZ();
        double len = Math.max(1.0, Math.hypot(dx, dz));
        double x = fireSite.getX() + dx / len * 120.0;
        double z = fireSite.getZ() + dz / len * 120.0;
        double y = Math.max(m.level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z)) + 3.0,
            fireSite.getY() + 12.0);
        return new double[]{x, y, z, fireSite.getX() + 0.5, fireSite.getY() + 14.0, fireSite.getZ() + 0.5};
    }

    /** Down in the smoke, downwind of the fire, looking back at it. */
    private static double[] smokeView(Minecraft m) {
        var fires = dev.storms.client.ClientFires.fires();
        if (fireSite == null || fires.isEmpty()) {
            return fireView(m, 16.0, 0.0);
        }
        var f = fires.get(0);
        double ws = Math.max(0.1, Math.hypot(f.windX(), f.windZ()));
        double x = fireSite.getX() + f.windX() / ws * 70.0;
        double z = fireSite.getZ() + f.windZ() / ws * 70.0;
        double y = ground(m, x, z) + 2.5;
        return new double[]{x, y, z, fireSite.getX() + 0.5, fireSite.getY() + 12.0, fireSite.getZ() + 0.5};
    }

    /**
     * Counts the trunks the fire left charred and smouldering, and builds a pile of smouldering
     * logs to photograph, with a cow standing on one to see that it hurts.
     */
    private static void charredLogs(ServerLevel level) {
        if (fireSite == null || fireCam == null) {
            return;
        }
        int charred = 0;
        int hot = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = -60; x <= 60; x++) {
            for (int z = -60; z <= 60; z++) {
                for (int y = -6; y <= 24; y++) {
                    p.set(fireSite.getX() + x, fireSite.getY() + y, fireSite.getZ() + z);
                    var st = level.getBlockState(p);
                    if (st.is(dev.storms.registry.ModBlocks.CHARRED_LOG.get())) {
                        charred++;
                        if (st.getValue(dev.storms.block.CharredLogBlock.SMOULDERING)) {
                            hot++;
                        }
                    }
                }
            }
        }
        LOG.info("[autotest] the fire left {} charred logs, {} still smouldering", charred, hot);
        // In the burn, where the trees are gone.
        int x0 = fireSite.getX() - 6;
        int z0 = fireSite.getZ() + 2;
        int y0 = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x0, z0);
        charredPile = new BlockPos(x0, y0, z0);
        var hotLog = dev.storms.registry.ModBlocks.CHARRED_LOG.get().defaultBlockState().setValue(dev.storms.block.CharredLogBlock.SMOULDERING, true);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 0; dy < 3; dy++) {
                    level.setBlock(new BlockPos(x0 + dx, y0 + dy, z0 + dz), Blocks.AIR.defaultBlockState(), 3);
                }
                level.setBlock(new BlockPos(x0 + dx, y0 - 1, z0 + dz), hotLog.setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS,
                    dz == 0 ? net.minecraft.core.Direction.Axis.Y : net.minecraft.core.Direction.Axis.X), 3);
            }
        }
        level.setBlock(new BlockPos(x0, y0, z0 + 1), hotLog.setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS,
            net.minecraft.core.Direction.Axis.Z), 3);
        level.setBlock(new BlockPos(x0 + 1, y0, z0 - 1), hotLog, 3);
        level.setBlock(new BlockPos(x0 + 1, y0 + 1, z0 - 1), hotLog, 3);
        // A cow penned on a smouldering log (with its wits about it: a mob without AI feels nothing
        // underfoot, as on magma).
        int cx = x0 + 4;
        int cz = z0;
        int cy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 0; dy < 3; dy++) {
                    level.setBlock(new BlockPos(cx + dx, cy + dy, cz + dz), dx == 0 && dz == 0 ? Blocks.AIR.defaultBlockState()
                        : Blocks.BARRIER.defaultBlockState(), 3);
                }
            }
        }
        level.setBlock(new BlockPos(cx, cy - 1, cz), hotLog, 3);
        hotCow = net.minecraft.world.entity.EntityType.COW.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (hotCow != null) {
            hotCow.snapTo(cx + 0.5, cy, cz + 0.5, 0, 0);
            level.addFreshEntity(hotCow);
        }
    }

    private static void checkHotFloor(ServerLevel level) {
        if (hotCow == null) {
            return;
        }
        LOG.info("[autotest] a cow standing on a smouldering log for 6 seconds: health {} of {}, on fire {}, last hurt by {}",
            String.format("%.1f", hotCow.getHealth()), String.format("%.1f", hotCow.getMaxHealth()), hotCow.isOnFire(),
            hotCow.getLastDamageSource() == null ? "nothing" : hotCow.getLastDamageSource().getMsgId());
        hotCow.discard();
        hotCow = null;
    }

    private static BlockPos volcanoSite;
    private static BlockPos volcanoCam;
    private static final List<net.minecraft.world.level.ChunkPos> VOLCANO_CHUNKS = new ArrayList<>();

    /** Flat land with woods about, and the chunks around it held loaded for the mountain to rise in. */
    private static void findVolcanoSite(ServerLevel level) {
        BlockPos from = level.getServer().getPlayerList().getPlayers().get(0).blockPosition();
        var found = level.findClosestBiome3d(b -> b.is(net.minecraft.world.level.biome.Biomes.PLAINS), from.offset(400, 0, 0), 6400, 32, 64);
        if (found == null) {
            LOG.warn("[autotest] no plains within 6400 blocks");
            return;
        }
        BlockPos p = found.getFirst();
        level.getChunk(p.getX() >> 4, p.getZ() >> 4);
        volcanoSite = new BlockPos(p.getX(), level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ()), p.getZ());
        int cx = volcanoSite.getX() - 135;
        int cz = volcanoSite.getZ() - 40;
        level.getChunk(cx >> 4, cz >> 4);
        volcanoCam = new BlockPos(cx, level.getHeight(Heightmap.Types.MOTION_BLOCKING, cx, cz), cz);
        for (int dx = -9; dx <= 9; dx++) {
            for (int dz = -9; dz <= 9; dz++) {
                var c = new net.minecraft.world.level.ChunkPos((volcanoSite.getX() >> 4) + dx, (volcanoSite.getZ() >> 4) + dz);
                level.setChunkForced(c.x(), c.z(), true);
                VOLCANO_CHUNKS.add(c);
            }
        }
        for (ServerPlayer sp : level.players()) {
            sp.teleportTo(cx + 0.5, volcanoCam.getY() + 30, cz + 0.5);
        }
        LOG.info("[autotest] plains found at {} ({} blocks away), biome {}; camera at {}", volcanoSite, (int) Math.sqrt(from.distSqr(volcanoSite)),
            level.getBiome(volcanoSite).unwrapKey().map(k -> k.identifier().toString()).orElse("?"), volcanoCam);
    }

    private static void startVolcano(ServerLevel level) {
        if (volcanoSite == null) {
            return;
        }
        int loaded = 0;
        for (var c : VOLCANO_CHUNKS) {
            if (level.getChunkSource().hasChunk(c.x(), c.z())) {
                loaded++;
            }
        }
        int id = run(level, String.format(java.util.Locale.ROOT, "storms volcano %d %d %d", volcanoSite.getX(), volcanoSite.getY(), volcanoSite.getZ()));
        LOG.info("[autotest] {} of {} chunks loaded around the site; /storms volcano returned {}; volcanoes {}", loaded, VOLCANO_CHUNKS.size(),
            id, dev.storms.server.VolcanoManager.get(level).volcanoes().size());
    }

    private static void logVolcano(Minecraft m, String when) {
        IntegratedServer server = m.getSingleplayerServer();
        server.execute(() -> {
            ServerLevel level = server.overworld();
            for (var v : dev.storms.server.VolcanoManager.get(level).volcanoes()) {
                StringBuilder flows = new StringBuilder();
                for (var f : v.flows) {
                    flows.append(String.format(java.util.Locale.ROOT, " [%d/%d%s]", (int) f.front, f.count, f.reachedWater ? " sea" : ""));
                }
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(v.x + v.calderaRadius + 3.0),
                    (int) Math.floor(v.z));
                var fires = dev.storms.server.FireManager.get(level).fires();
                int burning = 0;
                for (var f : fires) {
                    burning += f.burning().size();
                }
                LOG.info("[autotest] volcano {}: phase {} {} ticks, growth {}, rim now at y {} (summit {}, base {}), eruption {}, column {}, "
                        + "ash cloud {}, flows{}, pyroclastic {}, fires {} ({} cells burning)", when, v.phase, v.phaseTicks,
                    String.format("%.2f", v.growth()), top, v.summitY, v.baseY, String.format("%.2f", v.eruption()), (int) v.columnHeight(),
                    (int) v.ashCloudRadius(), flows, v.pyroclastic.size(), fires.size(), burning);
            }
        });
        StringBuilder cf = new StringBuilder();
        for (var v : dev.storms.client.ClientVolcanoes.volcanoes()) {
            for (var f : v.flows) {
                cf.append(String.format(java.util.Locale.ROOT, " [front %.1f of %d, stopped %d, heat at front %.2f]", f.front, f.count, f.stoppedFor,
                    f.heat(Math.max(0, (int) f.front - 3))));
            }
        }
        LOG.info("[autotest] volcano {} (client flows):{}", when, cf);
        LOG.info("[autotest] volcano {} (client): {} volcanoes, {} quads of lava, {} of smoke and ash, tremor {}, haze {}", when,
            dev.storms.client.ClientVolcanoes.volcanoes().size(), dev.storms.client.render.StormMeshes.lavaQuads(),
            dev.storms.client.render.StormMeshes.fireQuads(), String.format("%.2f", dev.storms.client.ClientVolcanoes.tremor()),
            String.format("%.2f", dev.storms.client.ClientVolcanoes.haze()));
    }

    private static double[] volcanoView(Minecraft m, double lift) {
        if (volcanoSite == null || volcanoCam == null) {
            return null;
        }
        return new double[]{volcanoCam.getX() + 0.5, volcanoCam.getY() + 30.0, volcanoCam.getZ() + 0.5, volcanoSite.getX() + 0.5,
            volcanoSite.getY() + 30.0 + lift, volcanoSite.getZ() + 0.5};
    }

    /** A screenshot and a report on the simulated coast. */
    private static Consumer<Minecraft> coastShot(String name) {
        return m -> {
            Screenshot.grab(m.gameDirectory, name + ".png", m.getMainRenderTarget(), 1, msg -> LOG.info("[autotest] {}", msg.getString()));
            onServer(m, level -> {
                coastReport(level, name);
                if (siteCellar != null) {
                    LOG.info("[autotest] {}: cellar column {}, floor {}", name,
                        dev.storms.server.FloodManager.get(level).describeColumn(siteCellar.getX(), siteCellar.getZ()),
                        level.getBlockState(siteCellar.below()));
                }
            });
        };
    }

    /** What the simulated tsunami is doing round the coast, on both sides. */
    private static void coastReport(ServerLevel level, String when) {
        var fm = dev.storms.server.FloodManager.get(level);
        var cc = dev.storms.client.ClientCoast.coast();
        String water = "none";
        if (cc != null && coast != null) {
            int i = cc.water.column(coast.getX() + 0.5);
            int j = cc.water.row(coast.getZ() + 0.5);
            double sx = Math.cos(coastSeaward);
            double sz = Math.sin(coastSeaward);
            StringBuilder sb = new StringBuilder();
            for (int k = -40; k <= 40; k += 10) {
                double x = coast.getX() + 0.5 + sx * k;
                double z = coast.getZ() + 0.5 + sz * k;
                double s = cc.water.surfaceAt(x, z);
                sb.append(String.format(" %d:%s", k, Double.isNaN(s) ? "dry" : String.format("%.1f", s - level.getSeaLevel())));
            }
            water = "tick " + cc.water.ticks() + ", sea vs its level along the shore (seaward +)" + sb;
        }
        LOG.info("[autotest] coast {}: server coasts {}, flood water {}, sea drawn back {} blocks; client coast {}, water drawn {} quads ({}); "
                + "leaks {} ({} jets); {}",
            when, fm.coastCount(), fm.floodedBlocks(), fm.loweredBlocks(), cc != null, dev.storms.client.render.StormMeshes.coastQuads(),
            dev.storms.client.render.StormMeshes.coastUncovered(), dev.storms.client.ClientLeaks.leaks().size(),
            dev.storms.client.render.StormMeshes.leakQuads(), water + "; spray " + dev.storms.client.render.StormMeshes.coastSprays());
    }

    /** Flood water standing above the sea surface over deep sea, within 120 blocks of a point. */
    private static int floodOverOpenSea(ServerLevel level, BlockPos at) {
        int sea = level.getSeaLevel();
        int n = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -120; dx <= 120; dx += 2) {
            for (int dz = -120; dz <= 120; dz += 2) {
                int x = at.getX() + dx;
                int z = at.getZ() + dz;
                p.set(x, sea - 7, z);
                if (!level.getFluidState(p).isSource()) {
                    continue;
                }
                p.set(x, sea - 1, z);
                if (!level.getFluidState(p).is(net.minecraft.tags.FluidTags.WATER)) {
                    continue;
                }
                for (int y = sea; y < sea + 30; y++) {
                    p.set(x, y, z);
                    if (dev.storms.server.FloodManager.isFloodWater(level, p)) {
                        if (n++ == 0) {
                            LOG.info("[autotest]   e.g. flood water over the sea at {}, the surface below {}, depth {}", p.immutable(),
                                level.getBlockState(new BlockPos(x, sea - 1, z)), level.getBlockState(new BlockPos(x, sea - 7, z)));
                        }
                    }
                }
            }
        }
        return n;
    }

    /** Above the caldera's rim, looking down across the lava lake at the fountain. */
    private static double[] calderaView(Minecraft m) {
        var vs = dev.storms.client.ClientVolcanoes.volcanoes();
        if (vs.isEmpty()) {
            return volcanoView(m, 40.0);
        }
        var v = vs.get(0);
        double lake = v.lakeY();
        double back = v.calderaRadius * 2.2 + 25.0;
        double dx = volcanoCam == null ? 1.0 : volcanoCam.getX() - v.x;
        double dz = volcanoCam == null ? 0.0 : volcanoCam.getZ() - v.z;
        double d = Math.max(1e-3, Math.hypot(dx, dz));
        if (stepTick == 40) {
            LOG.info("[autotest] caldera view: lake at y {}, caldera radius {}, eruption {}, spatter and bombs in flight {}, fire quads {}",
                (int) lake, (int) v.calderaRadius, String.format("%.2f", v.eruption()), dev.storms.client.particle.LavaBombParticle.live().size(),
                dev.storms.client.render.StormMeshes.fireQuads());
        }
        return new double[]{v.x + dx / d * back, lake + back * 0.95, v.z + dz / d * back, v.x, lake + 8.0, v.z};
    }

    /** Beside the front of the longest lava flow, looking at it. */
    private static double[] lavaView(Minecraft m) {
        var vs = dev.storms.client.ClientVolcanoes.volcanoes();
        if (vs.isEmpty()) {
            return volcanoView(m, 40.0);
        }
        var v = vs.get(0);
        dev.storms.sim.Volcano.LavaFlow best = null;
        for (var f : v.flows) {
            if (best == null || f.front > best.front) {
                best = f;
            }
        }
        if (best == null || best.front < 4) {
            return volcanoView(m, 40.0);
        }
        int i = (int) best.front;
        int j = Math.max(0, i - 14);
        double tx = best.xs[i] - best.xs[j];
        double tz = best.zs[i] - best.zs[j];
        double len = Math.max(1e-3, Math.hypot(tx, tz));
        // Off to one side and ahead of the front, looking back up the flow.
        double x = best.xs[i] + tx / len * 9.0 - tz / len * 10.0;
        double z = best.zs[i] + tz / len * 9.0 + tx / len * 10.0;
        double y = Math.max(m.level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z)), best.ys[i]) + 7.0;
        return new double[]{x, y, z, best.xs[j], best.ys[j], best.zs[j]};
    }

    private static dev.storms.sim.Volcano.LavaFlow longestFlow() {
        var vs = dev.storms.client.ClientVolcanoes.volcanoes();
        dev.storms.sim.Volcano.LavaFlow best = null;
        if (!vs.isEmpty()) {
            for (var f : vs.get(0).flows) {
                if (best == null || f.front > best.front) {
                    best = f;
                }
            }
        }
        return best;
    }

    /** Along the longest flow: where the server traced it, and the ground the client sees there. */
    private static void logLavaHeights(Minecraft m) {
        var f = longestFlow();
        if (f == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < f.front; i += 6) {
            int bx = (int) Math.floor(f.xs[i]);
            int bz = (int) Math.floor(f.zs[i]);
            sb.append(String.format(java.util.Locale.ROOT, " %d:%.0f/%d/%d", i, f.ys[i],
                m.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz), m.level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz)));
        }
        LOG.info("[autotest] lava flow heights (point: traced/client no-leaves/client motion-blocking):{}", sb);
    }

    /** Above the middle of the longest flow, looking down onto it at a slant. */
    private static double[] lavaAboveView(Minecraft m) {
        var f = longestFlow();
        if (f == null || f.front < 10) {
            return volcanoView(m, 40.0);
        }
        int i = (int) (f.front * 0.6);
        int j = Math.min(f.count - 1, i + 8);
        double tx = f.xs[j] - f.xs[i];
        double tz = f.zs[j] - f.zs[i];
        double len = Math.max(1e-3, Math.hypot(tx, tz));
        double x = f.xs[i] - tz / len * 12.0 - tx / len * 6.0;
        double z = f.zs[i] + tx / len * 12.0 - tz / len * 6.0;
        double y = Math.max(f.ys[i], m.level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z))) + 12.0;
        return new double[]{x, y, z, f.xs[i] + tx / len * 6.0, f.ys[i] - 2.0, f.zs[i] + tz / len * 6.0};
    }

    /** Down on the ground under the ash cloud, downwind of the volcano, looking back at it. */
    private static double[] ashView(Minecraft m) {
        var vs = dev.storms.client.ClientVolcanoes.volcanoes();
        if (vs.isEmpty() || volcanoSite == null) {
            return volcanoView(m, 40.0);
        }
        var v = vs.get(0);
        double[] w = dev.storms.client.ClientVolcanoes.wind(0);
        double ws = Math.max(0.1, Math.hypot(w[0], w[1]));
        double x = v.x + w[0] / ws * 130.0;
        double z = v.z + w[1] / ws * 130.0;
        double y = ground(m, x, z) + 14.0;
        return new double[]{x, y, z, v.x, v.summitY + 20.0, v.z};
    }

    /** A pyroclastic flow down the side facing the camera. */
    private static void startPyroclastic(ServerLevel level) {
        for (var v : dev.storms.server.VolcanoManager.get(level).volcanoes()) {
            double a = volcanoCam == null ? 0.0 : Math.atan2(volcanoCam.getZ() - v.z, volcanoCam.getX() - v.x);
            v.pyroclastic.add(new dev.storms.sim.Volcano.Pyroclastic(a + 0.5, v.age, 0.8, 150.0, 0.35));
            LOG.info("[autotest] a pyroclastic flow sent down the side toward the camera");
        }
    }

    /** What the volcano did to the land: rock laid, ash fallen, magma, woods burned. */
    private static void volcanoReport(ServerLevel level) {
        if (volcanoSite == null) {
            return;
        }
        int magma = 0;
        int rock = 0;
        int ash = 0;
        int charred = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = -150; x <= 150; x += 1) {
            for (int z = -150; z <= 150; z += 1) {
                int bx = volcanoSite.getX() + x;
                int bz = volcanoSite.getZ() + z;
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                for (int y = top - 2; y <= top; y++) {
                    p.set(bx, y, bz);
                    var st = level.getBlockState(p);
                    if (st.is(Blocks.MAGMA_BLOCK)) {
                        magma++;
                    } else if (st.is(Blocks.BLACKSTONE) || st.is(Blocks.BASALT)) {
                        rock++;
                    } else if (st.is(dev.storms.registry.ModBlocks.VOLCANIC_ASH.get())) {
                        ash++;
                    } else if (st.is(dev.storms.registry.ModBlocks.CHARRED_LOG.get())) {
                        charred++;
                    }
                }
            }
        }
        LOG.info("[autotest] the volcano left within 150 blocks: {} magma, {} blackstone and basalt, {} ash layers, {} charred logs",
            magma, rock, ash, charred);
        for (var c : VOLCANO_CHUNKS) {
            level.setChunkForced(c.x(), c.z(), false);
        }
        VOLCANO_CHUNKS.clear();
    }

    private static BlockPos hazardSite;
    private static net.minecraft.world.entity.animal.cow.Cow meteorCow;
    private static final List<net.minecraft.world.level.ChunkPos> HAZARD_CHUNKS = new ArrayList<>();

    /** The nearest place of a kind, with the chunks around it held loaded, and the player taken there. */
    private static BlockPos findHazardSite(ServerLevel level, java.util.function.Predicate<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>> biome,
                                           int offsetX, int chunks, double back) {
        BlockPos from = level.getServer().getPlayerList().getPlayers().get(0).blockPosition().offset(offsetX, 0, 0);
        var found = level.findClosestBiome3d(biome::test, from, 6400, 32, 64);
        if (found == null) {
            LOG.warn("[autotest] no such place within 6400 blocks");
            return null;
        }
        BlockPos p = found.getFirst();
        level.getChunk(p.getX() >> 4, p.getZ() >> 4);
        for (var c : HAZARD_CHUNKS) {
            level.setChunkForced(c.x(), c.z(), false);
        }
        HAZARD_CHUNKS.clear();
        for (int dx = -chunks; dx <= chunks; dx++) {
            for (int dz = -chunks; dz <= chunks; dz++) {
                var c = new net.minecraft.world.level.ChunkPos((p.getX() >> 4) + dx, (p.getZ() >> 4) + dz);
                level.setChunkForced(c.x(), c.z(), true);
                HAZARD_CHUNKS.add(c);
            }
        }
        BlockPos site = new BlockPos(p.getX(), level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ()), p.getZ());
        for (ServerPlayer sp : level.players()) {
            sp.teleportTo(p.getX() + 0.5, site.getY() + 30, p.getZ() - back + 0.5);
        }
        LOG.info("[autotest] site found at {} ({} blocks away), biome {}", site, (int) Math.sqrt(from.distSqr(site)),
            level.getBiome(site).unwrapKey().map(k -> k.identifier().toString()).orElse("?"));
        return site;
    }

    /** From well back to the south of the site and up, looking toward it. */
    private static double[] siteView(Minecraft m, double side, double lift) {
        if (hazardSite == null) {
            return null;
        }
        double x = hazardSite.getX() + side + 0.5;
        double z = hazardSite.getZ() - 125.0;
        double y = Math.max(ground(m, x, z), hazardSite.getY()) + 25.0;
        return new double[]{x, y, z, hazardSite.getX() + side + 0.5, hazardSite.getY() + 10.0 + lift, hazardSite.getZ() + 0.5};
    }

    /** A cow out in the open 60 blocks from the big meteor, to see what its blast does. */
    private static void meteorCow(ServerLevel level) {
        if (hazardSite == null) {
            return;
        }
        meteorCow = net.minecraft.world.entity.EntityType.COW.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (meteorCow != null) {
            int x = hazardSite.getX() + 60;
            int z = hazardSite.getZ();
            meteorCow.snapTo(x + 0.5, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z + 0.5, 0, 0);
            level.addFreshEntity(meteorCow);
        }
    }

    private static void logHazards(Minecraft m, String when) {
        IntegratedServer server = m.getSingleplayerServer();
        server.execute(() -> {
            ServerLevel level = server.overworld();
            var h = dev.storms.server.HazardManager.get(level);
            StringBuilder sb = new StringBuilder();
            for (var met : h.meteors()) {
                sb.append(String.format(java.util.Locale.ROOT, " [meteor %.1f age %d%s%s]", met.size, met.age, met.ocean ? " sea" : "",
                    met.fragment ? " fragment" : ""));
            }
            for (var s : h.slides()) {
                sb.append(String.format(java.util.Locale.ROOT, " [%s front %.1f of %d, from y %.0f to %.0f, stopped %d]", s.kind, s.front, s.count,
                    s.ys[0], s.ys[s.count - 1], s.stoppedFor));
            }
            for (var hole : h.sinkholes()) {
                sb.append(String.format(java.util.Locale.ROOT, " [sinkhole %s age %d]", hole.phase(), hole.age));
            }
            LOG.info("[autotest] hazards {}:{}; quakes {}, fires {}", when, sb, dev.storms.server.QuakeManager.get(level).quakes().size(),
                dev.storms.server.FireManager.get(level).fires().size());
        });
        LOG.info("[autotest] hazards {} (client): {} quads, flash {}, shake {}, dust {}", when, dev.storms.client.render.StormMeshes.hazardQuads(),
            String.format("%.2f", dev.storms.client.ClientHazards.flash()), String.format("%.2f", dev.storms.client.ClientHazards.shake()),
            String.format("%.2f", dev.storms.client.ClientHazards.dust()));
    }

    /** How deep and wide the big meteor's crater is, what's at its bottom, and how the cow fared. */
    private static void meteorReport(ServerLevel level) {
        if (hazardSite == null) {
            return;
        }
        int x0 = hazardSite.getX();
        int z0 = hazardSite.getZ();
        int bottom = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x0, z0);
        int width = 0;
        for (int r = 0; r < 120; r++) {
            if (level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x0 + r, z0) < hazardSite.getY() - 2) {
                width = r;
            }
        }
        int meteorite = 0;
        int hot = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                for (int dy = -8; dy <= 2; dy++) {
                    p.set(x0 + dx, bottom + dy, z0 + dz);
                    var st = level.getBlockState(p);
                    if (st.is(dev.storms.registry.ModBlocks.METEORITE.get())) {
                        meteorite++;
                        if (st.getValue(dev.storms.block.MeteoriteBlock.HOT)) {
                            hot++;
                        }
                    }
                }
            }
        }
        LOG.info("[autotest] the big meteor's crater: floor at y {} ({} below the land at {}), {} blocks out to its rim along x; "
                + "{} meteorite blocks, {} hot; the cow 60 blocks off: {}", bottom, hazardSite.getY() - bottom, hazardSite.getY(), width,
            meteorite, hot, meteorCow == null ? "none" : String.format("health %.1f, alive %s, at %.0f blocks", meteorCow.getHealth(),
                meteorCow.isAlive(), Math.hypot(meteorCow.getX() - x0, meteorCow.getZ() - z0)));
    }

    /**
     * A steep earthen hill on the plains to bring down: a face falling 28 blocks over 22, grassed
     * over, its top at the site, running east. Some trees on its slope.
     */
    private static void buildSteepHill(ServerLevel level) {
        if (hazardSite == null) {
            return;
        }
        int base = hazardSite.getY();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -8; dx <= 26; dx++) {
            for (int dz = -12; dz <= 12; dz++) {
                double fall = dx < 0 ? 0.0 : dx / 22.0;
                int h = (int) Math.round(28.0 * Math.max(0.0, 1.0 - fall) * (1.0 - Math.pow(Math.abs(dz) / 13.0, 4)));
                int x = hazardSite.getX() + dx;
                int z = hazardSite.getZ() + dz;
                int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                for (int y = ground; y < base + h; y++) {
                    p.set(x, y, z);
                    level.setBlock(p, y == base + h - 1 ? Blocks.GRASS_BLOCK.defaultBlockState()
                        : y > base + h - 4 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState(), 2);
                }
                if (dx > 2 && dx < 18 && (dx * 7 + dz * 13) % 23 == 0) {
                    p.set(x, base + h, z);
                    level.setBlock(p, Blocks.OAK_LOG.defaultBlockState(), 2);
                    p.set(x, base + h + 1, z);
                    level.setBlock(p, Blocks.OAK_LOG.defaultBlockState(), 2);
                    p.set(x, base + h + 2, z);
                    level.setBlock(p, Blocks.OAK_LEAVES.defaultBlockState(), 2);
                }
            }
        }
        hazardSite = new BlockPos(hazardSite.getX() + 2, base + 28, hazardSite.getZ());
        LOG.info("[autotest] built a steep hill to bring down, its top at {}", hazardSite);
    }

    private static void startSlide(ServerLevel level, dev.storms.sim.Slide.Kind kind) {
        if (hazardSite == null) {
            return;
        }
        int id = run(level, String.format(java.util.Locale.ROOT, "storms %s %d %d %d", kind.name().toLowerCase(java.util.Locale.ROOT),
            hazardSite.getX(), hazardSite.getY(), hazardSite.getZ()));
        var slides = dev.storms.server.HazardManager.get(level).slides();
        if (slides.isEmpty()) {
            LOG.info("[autotest] {} returned {}: none started", kind, id);
            return;
        }
        var s = slides.get(slides.size() - 1);
        LOG.info("[autotest] {} started: {} blocks of path from ({}, {}, {}) down to y {}, width {}", kind, s.count, (int) s.xs[0], (int) s.ys[0],
            (int) s.zs[0], (int) s.ys[s.count - 1], String.format("%.1f", s.width));
    }

    /** Off to the side of the slide's path, up high, looking across at the middle of it. */
    private static double[] slideView(Minecraft m) {
        var slides = dev.storms.client.ClientHazards.slides();
        if (slides.isEmpty()) {
            return siteView(m, 0.0, 20.0);
        }
        var s = slides.get(0);
        // From the side of the upper part of its path, watching the front as it comes down.
        int mid = Math.min(s.count - 1, Math.max(8, s.count / 4));
        int a = Math.max(0, mid - 8);
        int b = Math.min(s.count - 1, mid + 8);
        double tx = s.xs[b] - s.xs[a];
        double tz = s.zs[b] - s.zs[a];
        double len = Math.max(1e-3, Math.hypot(tx, tz));
        double x = s.xs[mid] - tz / len * 45.0;
        double z = s.zs[mid] + tx / len * 45.0;
        double y = Math.max(m.level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z)), s.ys[mid]) + 14.0;
        int f = Math.min(s.count - 1, (int) s.front);
        return new double[]{x, y, z, s.xs[f], s.ys[f], s.zs[f]};
    }

    private static void sinkholeReport(ServerLevel level) {
        if (hazardSite == null) {
            return;
        }
        int bottom = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, hazardSite.getX(), hazardSite.getZ());
        int across = 0;
        for (int r = -30; r <= 30; r++) {
            if (level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, hazardSite.getX() + r, hazardSite.getZ()) < hazardSite.getY() - 3) {
                across++;
            }
        }
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(hazardSite.getX(), bottom, hazardSite.getZ());
        LOG.info("[autotest] the sinkhole: {} deep at its middle, {} blocks across along x, water at its bottom {}",
            hazardSite.getY() - bottom, across, level.getFluidState(p.below()).is(net.minecraft.tags.FluidTags.WATER));
    }

    private static void volcanoUnderIsland(ServerLevel level) {
        dev.storms.server.VolcanoManager.get(level).clear();
        BlockPos from = level.getServer().getPlayerList().getPlayers().get(0).blockPosition();
        var found = level.findClosestBiome3d(b -> b.is(net.minecraft.world.level.biome.Biomes.PLAINS), from.offset(-900, 0, 0), 6400, 32, 64);
        if (found == null) {
            LOG.warn("[autotest] no plains for the island test");
            return;
        }
        BlockPos p = found.getFirst();
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                level.getChunk((p.getX() >> 4) + dx, (p.getZ() >> 4) + dz);
            }
        }
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ());
        int islandY = ground + 45;
        BlockPos.MutableBlockPos b = new BlockPos.MutableBlockPos();
        // A floating island 40 across and 8 thick, open air beneath it, vines hanging down.
        for (int dx = -20; dx <= 20; dx++) {
            for (int dz = -20; dz <= 20; dz++) {
                if (dx * dx + dz * dz > 400) {
                    continue;
                }
                int thick = 8 - (int) Math.round(Math.sqrt(dx * dx + dz * dz) / 4.0);
                for (int y = islandY - thick; y <= islandY; y++) {
                    b.set(p.getX() + dx, y, p.getZ() + dz);
                    level.setBlock(b, y == islandY ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.STONE.defaultBlockState(), 2);
                }
                if ((dx + dz * 3) % 5 == 0) {
                    for (int y = islandY - thick - 1; y > islandY - thick - 5; y--) {
                        b.set(p.getX() + dx, y, p.getZ() + dz);
                        level.setBlock(b, Blocks.VINE.defaultBlockState(), 2);
                    }
                }
            }
        }
        var vm = dev.storms.server.VolcanoManager.get(level);
        LOG.info("[autotest] island built: heightmap at its middle {}, at its edge {}, beyond it {}; the volcano's ground there {}, {}, {}; "
                + "chunk loaded {}", level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ()),
            level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX() + 18, p.getZ()),
            level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX() + 26, p.getZ()), vm.groundAt(p.getX(), p.getZ()),
            vm.groundAt(p.getX() + 18, p.getZ()), vm.groundAt(p.getX() + 26, p.getZ()),
            level.getChunkSource().getChunkNow((p.getX() + 26) >> 4, p.getZ() >> 4) != null);
        var v = vm.start(p.getX() + 0.5, p.getZ() + 0.5);
        if (v == null) {
            LOG.info("[autotest] volcano under an island: none started");
        } else {
            int vx = (int) Math.floor(v.x);
            int vz = (int) Math.floor(v.z);
            LOG.info("[autotest] volcano under an island at y {} over ground at y {}: it {} at ({}, {}), {} blocks from the island's middle, "
                    + "base y {}, summit y {}; heightmap there {}, block under it {}", islandY + 1, ground,
                v.builds ? "raises its own mountain" : "erupts from a mountain", vx, vz, (int) Math.hypot(vx - p.getX(), vz - p.getZ()),
                v.baseY, v.summitY, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, vx, vz),
                level.getBlockState(new BlockPos(vx, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, vx, vz) - 1, vz)));
        }
        dev.storms.server.VolcanoManager.get(level).clear();
        dev.storms.server.QuakeManager.get(level).clear();
    }

    private static double[] seaView(Minecraft m, double back, double up, double ahead, double lift) {
        BlockPos c = visualCoast;
        if (c == null) {
            return null;
        }
        double sea = m.level.getSeaLevel();
        double cx = c.getX() + 0.5 - Math.cos(coastSeaward) * back;
        double cz = c.getZ() + 0.5 - Math.sin(coastSeaward) * back;
        double cy = Math.max(ground(m, cx, cz), sea) + up;
        return new double[]{cx, cy, cz, c.getX() + Math.cos(coastSeaward) * ahead, sea + lift, c.getZ() + Math.sin(coastSeaward) * ahead};
    }

    /** A supercell pinned out at sea, fully grown and full of lightning, for the lightning photos. */
    private static void startLightningPhoto(ServerLevel level) {
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(), "storms clear");
        if (visualCoast == null) {
            return;
        }
        int x = (int) (visualCoast.getX() + Math.cos(coastSeaward) * 190.0);
        int z = (int) (visualCoast.getZ() + Math.sin(coastSeaward) * 190.0);
        int id = run(level, String.format(java.util.Locale.ROOT, "storms supercell %d %d %d pinned 0", x, level.getSeaLevel(), z));
        StormState s = StormManager.get(level).byId(id);
        if (s != null) {
            s.phase = StormPhase.MATURE;
            s.phaseTicks = 0;
            s.phaseDuration = 40000;
            s.intensity = 1.0;
            s.precipitation = 1.5;
            s.tornadic = false;
        }
    }

    /** Where to strike next: out to sea in front of the camera, a little to one side or the other. */
    private static Vec3 boltTarget(Minecraft m, int n) {
        BlockPos c = visualCoast;
        if (c == null) {
            return null;
        }
        // Within the client's entity range, or the bolt is never sent to it.
        double along = 45.0 + 12.0 * n;
        double side = (n - 2) * 30.0;
        double x = c.getX() + Math.cos(coastSeaward) * along - Math.sin(coastSeaward) * side;
        double z = c.getZ() + Math.sin(coastSeaward) * along + Math.cos(coastSeaward) * side;
        return new Vec3(x, m.level.getSeaLevel(), z);
    }

    /**
     * Photographs lightning as it strikes: right after a frame that drew a lit bolt (a stroke
     * can come and go between two frames when the frame rate is low, as on the test machine).
     */
    private static void grabOnBolt(Minecraft m) {
        int drawn = dev.storms.client.render.StormLightningRenderer.drawn();
        if (drawn > boltsDrawnSeen && boltShots < 4) {
            boltShots++;
            Screenshot.grab(m.gameDirectory, "storms_27c_lightning_" + boltShots + ".png", m.getMainRenderTarget(), 1,
                msg -> LOG.info("[autotest] {}", msg.getString()));
            LOG.info("[autotest] photographed lightning striking; bolts {}", dev.storms.client.render.StormLightningRenderer.counts());
        }
        boltsDrawnSeen = drawn;
        for (net.minecraft.world.entity.Entity e : m.level.entitiesForRendering()) {
            if (e instanceof LightningBolt && BOLTS_SHOT.add(e.getId())) {
                LOG.info("[autotest] lightning striking at ({}, {}), {} blocks from the camera", Math.round(e.getX()), Math.round(e.getZ()),
                    Math.round(e.position().distanceTo(m.gameRenderer.getMainCamera().position())));
            }
        }
    }

    private static int boltsDrawnSeen;

    private static void startFrequencyZero(ServerLevel level) {
        savedMaxStorms = StormsConfig.SERVER.maxStormsPerDimension.get();
        savedSpawnChance = StormsConfig.SERVER.spawnChanceClear.get();
        earthquakeFrequency = StormsConfig.SERVER.earthquakeFrequency.get();
        StormsConfig.SERVER.spawnChanceClear.set(1.0);
        StormsConfig.SERVER.earthquakeFrequency.set(100.0);
        StormsConfig.SERVER.dimensionFrequencies.set(List.of("minecraft:overworld 0"));
        LOG.info("[autotest] dimensionFrequencies {}: the overworld's multiplier is {}", StormsConfig.SERVER.dimensionFrequencies.get(),
            dev.storms.server.StormDimensions.frequency(level));
    }
}
