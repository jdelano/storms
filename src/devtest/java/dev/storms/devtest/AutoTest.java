package dev.storms.devtest;

import com.mojang.logging.LogUtils;
import dev.storms.Storms;
import dev.storms.client.ClientStormManager;
import dev.storms.registry.ModEntities;
import dev.storms.server.StormManager;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoState;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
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
            m -> command(m, "execute positioned " + gx + " " + ground(m, gx, gz) + " " + gz + " run storms tornado EF4 ~ ~ ~-260"),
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
