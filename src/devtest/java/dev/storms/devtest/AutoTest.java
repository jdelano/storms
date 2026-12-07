package dev.storms.devtest;

import com.mojang.logging.LogUtils;
import dev.storms.Storms;
import dev.storms.block.WeatherControllerBlock;
import dev.storms.client.ClientStormManager;
import dev.storms.client.screen.WeatherControllerScreen;
import dev.storms.entity.ChargedEnderMan;
import dev.storms.menu.WeatherControllerMenu;
import dev.storms.mixin.CreeperAccessor;
import dev.storms.registry.ModBlocks;
import dev.storms.registry.ModEntities;
import dev.storms.registry.ModItems;
import dev.storms.server.StormManager;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoState;
import dev.storms.weather.ChunkWeather;
import dev.storms.weather.LocalPrecipitation;
import dev.storms.weather.WeatherMode;
import java.io.IOException;
import java.lang.reflect.Field;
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
import net.minecraft.core.registries.Registries;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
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
    /** Where the weather controller under test stands. */
    private static BlockPos controller;
    private static int stormsBeforeCall;
    private static Creeper testCreeper;
    private static EnderMan testEnderman;

    private AutoTest() {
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
            return rig.place(m);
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

    /** Where on screen (in GUI pixels) a weather card, or the tornado button, is. */
    private static double[] controlAt(WeatherControllerScreen screen, int card) {
        int left = (screen.width - 210) / 2;
        int top = (screen.height - 158) / 2;
        if (card == WeatherControllerMenu.CALL_TORNADO) {
            return new double[]{left + 105, top + 158 - 18};
        }
        return new double[]{left + 8 + card * 50 + 23, top + 20 + 28};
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

    /** Clicks a card or the tornado button, as the player would. */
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
                command(m, String.format("fill %d %d %d %d %d %d minecraft:oak_planks hollow", bx - 16, by, bz - 4, bx + 16, by + 4, bz + 4));
                command(m, String.format("fill %d %d %d %d %d %d minecraft:spruce_slab", bx - 16, by + 5, bz - 4, bx + 16, by + 5, bz + 4));
                command(m, "execute positioned " + gx + " " + ground(m, gx, gz) + " " + gz + " run storms tornado EF4 ~ ~ ~-260");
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
        STEPS.add(new Step("storms_03_side_far", 120, null, side(230, 8, 0.4)));
        STEPS.add(new Step("storms_04_side_near", 100, null, side(80, 4, 0.35)));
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
                LOG.info("[autotest] remnants after the tornado: twistedTimber={} hailstones={}",
                    countItems(level, ModItems.TWISTED_TIMBER.get()), countItems(level, ModItems.HAILSTONE.get()));
                for (String id : new String[]{"storm_core", "weather_controller"}) {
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
        STEPS.add(new Step("storms_17_controller_gui_click", 40, m -> {
            click(m, WeatherMode.RAIN.ordinal());
            click(m, WeatherControllerMenu.CALL_TORNADO);
        }, controllerCloseUp(2.5, 3.0)));
        STEPS.add(new Step("storms_18_controller_gui_check", 20, m -> {
            onServer(m, level -> {
                logController(level, "after clicking Rain and the tornado button once");
                stormsBeforeCall = StormManager.get(level).storms().size();
            });
            click(m, WeatherControllerMenu.CALL_TORNADO);
        }, null));
        STEPS.add(new Step("storms_19_called_tornado", 320, m -> {
            onServer(m, level -> {
                logController(level, "after the second click");
                LOG.info("[autotest] tornado called: {} (storms before={}, after={})",
                    StormManager.get(level).storms().size() > stormsBeforeCall, stormsBeforeCall, StormManager.get(level).storms().size());
                setControllerMode(level, WeatherMode.CLEAR);
            });
            m.player.closeContainer();
            command(m, "gamemode spectator @a");
        }, m -> {
            if (controller == null || nearestTornado() == null) {
                return null;
            }
            TornadoState t = nearestTornado();
            double cx = controller.getX() + 0.5;
            double cz = controller.getZ() + 0.5;
            double cy = Math.max(ground(m, cx, cz), controller.getY()) + 14;
            double ly = t.groundY + t.height() * 0.35;
            t.axisCenter(ly, AXIS);
            return new double[]{cx, cy, cz, AXIS[0], ly, AXIS[1]};
        }));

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
        stepIndex = 0;
        stepTick = 0;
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
        LOG.info("[autotest]   remnants on the ground: twistedTimber={} hailstones={} (hail at server player ({}, {}): {})",
            countItems(level, ModItems.TWISTED_TIMBER.get()), countItems(level, ModItems.HAILSTONE.get()),
            (int) sp.getX(), (int) sp.getZ(), String.format("%.2f", StormManager.get(level).hailAt(sp.getX(), sp.getZ())));
        if (controller != null) {
            LOG.info("[autotest]   rain drawn: insideControlledChunk={} outside={}",
                !dev.storms.client.LocalWeather.isDryColumn(mc.level, controller.offset(3, 0, 2)),
                !dev.storms.client.LocalWeather.isDryColumn(mc.level, controller.offset(14, 0, 0)));
        }
        if (s != null) {
            LOG.info("[autotest]   storm id={} phase={} at ({}, {}) base={} intensity={}", s.id, s.phase,
                (int) s.x, (int) s.z, (int) s.cloudBaseY, String.format("%.2f", s.intensity));
        }
        if (t != null) {
            LOG.info("[autotest]   tornado {} stage={} vMax={} rc={} rating={} funnelBottom={} height={} at ({}, {}) ground={}",
                t.id, t.stage, String.format("%.1f", t.vMax), String.format("%.1f", t.coreRadius), t.rating(),
                String.format("%.1f", t.vortex.funnelBottom()), (int) t.height(), (int) t.x, (int) t.z, (int) t.groundY);
        }
    }
}
