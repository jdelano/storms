package dev.storms.devtest;

import com.mojang.logging.LogUtils;
import dev.storms.Storms;
import dev.storms.client.ClientQuakes;
import dev.storms.client.ClientStormManager;
import dev.storms.registry.ModAttributes;
import dev.storms.server.StormShelter;
import dev.storms.sim.StormState;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.slf4j.Logger;

/**
 * The player's side of the storm shelter attributes on a dedicated server, run with {@code
 * ./gradlew runAutotestRemote} while {@code ./gradlew runServer} is up (the player must be an
 * operator there): the wind on a player with a wind resistance of 1, 0.5 and 0, the view's shake
 * with a quake resistance of 0 and 1, and the fog in a sand storm with a storm sight of 0 and 1.
 * Everything goes through commands, as a player on a server would do it. Inert unless {@code
 * -Dstorms.autotest.remote=true}.
 */
@EventBusSubscriber(modid = Storms.MODID, value = Dist.CLIENT)
public final class RemoteAutoTest {
    private static final Logger LOG = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("storms.autotest.remote");

    private record Step(String name, int ticks, Consumer<Minecraft> setup, Consumer<Minecraft> during) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static int joinedTicks;
    private static int stepIndex = -1;
    private static int stepTick;
    private static int padX;
    private static int padY;
    private static int padZ;
    private static Vec3 anchor;
    private static int arrived = -1;
    private static double early;
    private static double shakeFree;
    private static double shakeSteady;
    private static double rawSteady;
    private static String lastFogEnd = "?";
    /** Commands waiting to go: a server kicks a player who sends more than about ten at once. */
    private static final java.util.ArrayDeque<String> QUEUE = new java.util.ArrayDeque<>();
    /** The server's count against chat spam, as this client reckons it: +20 a command, -1 a tick, kicked above 200. */
    private static int throttle;

    private RemoteAutoTest() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onFog(ViewportEvent.RenderFog event) {
        if (ENABLED && event.getType() == net.minecraft.world.level.material.FogType.ATMOSPHERIC) {
            lastFogEnd = String.format(Locale.ROOT, "%.0f", event.getFarPlaneDistance());
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (!ENABLED) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.getConnection() == null) {
            return;
        }
        if (mc.getSingleplayerServer() != null) {
            LOG.warn("[remote] this test is for a dedicated server");
            return;
        }
        joinedTicks++;
        if (joinedTicks == 100) {
            start(mc);
        }
        throttle = Math.max(0, throttle - 1);
        while (!QUEUE.isEmpty() && throttle + 20 <= 160) {
            mc.player.connection.sendCommand(QUEUE.poll());
            throttle += 20;
        }
        if (!QUEUE.isEmpty()) {
            // The step waits until everything it asked for has gone.
            return;
        }
        if (stepIndex < 0 || stepIndex >= STEPS.size()) {
            return;
        }
        Step step = STEPS.get(stepIndex);
        if (stepTick == 0) {
            LOG.info("[remote] step '{}'", step.name());
            if (step.setup() != null) {
                step.setup().accept(mc);
            }
        }
        if (step.during() != null) {
            step.during().accept(mc);
        }
        stepTick++;
        if (stepTick >= step.ticks()) {
            stepIndex++;
            stepTick = 0;
            if (stepIndex >= STEPS.size()) {
                LOG.info("[remote] done");
                mc.stop();
            }
        }
    }

    private static void command(Minecraft mc, String cmd) {
        QUEUE.add(cmd);
    }

    private static void start(Minecraft mc) {
        LOG.info("[remote] on the server as {} at {}", mc.player.getName().getString(), mc.player.position());
        mc.options.hideGui = true;
        int cx = (int) Math.floor(mc.player.getX());
        int cz = (int) Math.floor(mc.player.getZ());
        int highest = 66;
        for (int dx = -18; dx <= 18; dx++) {
            for (int dz = -26; dz <= 26; dz++) {
                highest = Math.max(highest, mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx + dx, cz + dz));
            }
        }
        int top = highest;
        padX = cx;
        padY = top + 1;
        padZ = cz;
        STEPS.add(new Step("remote_00_setup", 60, m -> {
            for (String c : new String[]{"gamemode survival", "effect give @s minecraft:resistance infinite 255 true", "time set 6000",
                "gamerule advance_time false", "gamerule advance_weather false", "weather clear", "gamerule spawn_mobs false", "storms clear"}) {
                command(m, c);
            }
            command(m, String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:smooth_stone", cx - 18, top, cz - 26, cx + 18, top, cz + 26));
            for (int layer = 0; layer < 3; layer++) {
                command(m, String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", cx - 18, top + 1 + layer * 12, cz - 26, cx + 18,
                    top + 12 + layer * 12, cz + 26));
            }
            command(m, String.format(Locale.ROOT, "tp @s %d %d %d", cx, top + 1, cz));
        }, null));
        // A category 5 hurricane pinned where it stands, its eyewall just west of the floor.
        STEPS.add(new Step("remote_01_hurricane", 40, m -> command(m, String.format(Locale.ROOT, "storms hurricane 5 %d %d %d pinned 0",
            cx - 110, top, cz)), null));
        for (String resistance : new String[]{"1", "0.5", "0"}) {
            // In the south-east corner: the wind carries the player north and west, across the floor.
            Vec3 target = new Vec3(padX + 12.5, padY, padZ + 22.5);
            STEPS.add(new Step("remote_02_wind_" + resistance, 120, m -> {
                anchor = null;
                arrived = -1;
                command(m, "attribute @s storms:wind_resistance base set " + resistance);
                command(m, String.format(Locale.ROOT, "tp @s %.1f %d %.1f", target.x, padY, target.z));
            }, m -> {
                // Wait for the teleport to come back from the server, settle for 5 ticks, then 25 ticks in the wind.
                if (arrived < 0 && m.player.position().subtract(target).horizontalDistance() < 1.0) {
                    arrived = stepTick;
                }
                if (arrived < 0 || stepTick <= arrived + 5) {
                    m.player.setDeltaMovement(Vec3.ZERO);
                }
                if (arrived >= 0 && stepTick == arrived + 5) {
                    anchor = m.player.position();
                }
                if (arrived >= 0 && stepTick == arrived + 15 && anchor != null) {
                    early = m.player.position().subtract(anchor).horizontalDistance();
                }
                if (arrived >= 0 && stepTick == arrived + 30 && anchor != null) {
                    StormState s = ClientStormManager.storms().stream().findFirst().orElse(null);
                    Vec3 moved = m.player.position().subtract(anchor);
                    LOG.info("[remote] wind resistance {} (the client sees {}): moved {} blocks in 10 ticks and {} blocks in 25 ticks "
                            + "({} east, {} south); storms here {}, wind {} m/s (the teleport took {} ticks)", resistance,
                        String.format(Locale.ROOT, "%.2f", StormShelter.of(m.player, ModAttributes.WIND_RESISTANCE)),
                        String.format(Locale.ROOT, "%.1f", early), String.format(Locale.ROOT, "%.1f", moved.horizontalDistance()),
                        String.format(Locale.ROOT, "%.1f", moved.x), String.format(Locale.ROOT, "%.1f", moved.z),
                        ClientStormManager.storms().size(), s == null ? "-" : Math.round(s.hurricaneWind()), arrived);
                }
                if (stepTick == 119 && arrived < 0) {
                    LOG.warn("[remote] wind resistance {}: the teleport never arrived", resistance);
                }
            }));
        }
        // An earthquake: the view shakes with a quake resistance of 0, and not with 1.
        STEPS.add(new Step("remote_03_quake", 100, m -> {
            command(m, "attribute @s storms:wind_resistance base set 0");
            command(m, "storms clear");
            command(m, "attribute @s storms:quake_resistance base set 0");
            command(m, String.format(Locale.ROOT, "tp @s %d %d %d", padX, padY, padZ));
            command(m, String.format(Locale.ROOT, "storms earthquake 6.0 %d %d %d", padX + 70, padY, padZ));
            shakeFree = 0;
            shakeSteady = 0;
            rawSteady = 0;
        }, m -> {
            double shake = ClientQuakes.cameraShake();
            if (stepTick < 50) {
                shakeFree = Math.max(shakeFree, shake);
            } else if (stepTick >= 55) {
                shakeSteady = Math.max(shakeSteady, shake);
                rawSteady = Math.max(rawSteady, rawShake());
            }
            if (stepTick == 50) {
                command(m, "attribute @s storms:quake_resistance base set 1");
            }
            if (stepTick == 99) {
                LOG.info("[remote] quake resistance: view shake {} with resistance 0, {} with resistance 1 (the quake itself shaking {} then)",
                    String.format(Locale.ROOT, "%.3f", shakeFree), String.format(Locale.ROOT, "%.3f", shakeSteady),
                    String.format(Locale.ROOT, "%.3f", rawSteady));
            }
        }));
        // A sand storm pinned over the floor: it takes half a minute to build up, then the dust
        // closes in, and with a storm sight of 1 it doesn't.
        STEPS.add(new Step("remote_04_sandstorm", 700, m -> {
            command(m, "attribute @s storms:quake_resistance base set 0");
            command(m, "storms clear");
            command(m, "gamemode spectator");
            command(m, String.format(Locale.ROOT, "storms sandstorm %d %d %d pinned 0", padX - 55, padY, padZ + 55));
            command(m, String.format(Locale.ROOT, "tp @s %.1f %.1f %.1f facing %d %d %d", padX + 0.5, padY + 0.2, padZ + 20.5, padX, padY + 2,
                padZ - 60));
        }, null));
        for (String sight : new String[]{"0", "1"}) {
            STEPS.add(new Step("remote_05_sight_" + sight, 80, m -> command(m, "attribute @s storms:storm_sight base set " + sight), m -> {
                if (stepTick == 79) {
                    StormState s = ClientStormManager.storms().stream().findFirst().orElse(null);
                    LOG.info("[remote] storm sight {} (the client sees {}): fog ends {} blocks off, dust here {}", sight,
                        String.format(Locale.ROOT, "%.2f", StormShelter.of(m.player, ModAttributes.STORM_SIGHT)), lastFogEnd,
                        s == null ? "-" : String.format(Locale.ROOT, "%.2f", s.dustAt(m.player.getX(), m.player.getZ())));
                    Screenshot.grab(m.gameDirectory, "remote_sight_" + sight + ".png", m.getMainRenderTarget(), 1,
                        msg -> LOG.info("[remote] {}", msg.getString()));
                }
            }));
        }
        STEPS.add(new Step("remote_06_done", 20, m -> {
            command(m, "attribute @s storms:storm_sight base set 0");
            command(m, "storms clear");
        }, null));
        stepIndex = 0;
        stepTick = 0;
    }

    private static double rawShake() {
        try {
            Field f = ClientQuakes.class.getDeclaredField("shake");
            f.setAccessible(true);
            return f.getDouble(null);
        } catch (ReflectiveOperationException e) {
            return -1;
        }
    }
}
