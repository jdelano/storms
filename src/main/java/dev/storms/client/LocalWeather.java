package dev.storms.client;

import dev.storms.StormsConfig;
import dev.storms.physics.Noise;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoState;
import dev.storms.sim.WindField;
import dev.storms.weather.ChunkWeather;
import dev.storms.weather.WeatherMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * What the weather is like where the player is standing.
 *
 * <p>Vanilla weather is global, but a supercell is a few kilometres across: outside it the sky can
 * be clear. While a storm is near, the client's rain and thunder levels are raised to match the
 * storm's precipitation and cloud cover at the camera, which darkens the sky and fog, brings rain
 * and its sounds, and dims daylight. The server's own weather always shows through underneath.
 * This class also thickens the fog inside a tornado's debris cloud and shakes the camera in
 * violent winds.
 *
 * <p>Weather controllers work the same way on a smaller scale: near a chunk held in rain or a
 * thunderstorm the rain and thunder levels rise, and inside a chunk held clear they fall. Rain is
 * then drawn only over the columns where it is falling (see {@link #isDryColumn}), so from a clear
 * chunk in a storm you can watch the rain come down just past its edge.
 *
 * <p>The flat vanilla cloud layer fades out while a storm is in view. Supercells grow in air that
 * is mostly clear, and the layer would otherwise cut through the storm's tower, whose soft
 * sprites can't hide clouds that are drawn after them.
 */
public final class LocalWeather {
    private static final WindField FIELD = new WindField();
    private static final double[] WIND = new double[3];

    private static ClientLevel trackedLevel;
    private static float serverRain;
    private static float serverThunder;
    private static float writtenRain = -1;
    private static float writtenThunder = -1;
    private static float rain;
    private static float thunder;
    /** Rain and thunder from nearby chunks held by weather controllers. */
    private static float controlledRain;
    private static float controlledThunder;
    /** 0..1 how far the camera is inside a chunk held clear. */
    private static float clear;
    /** The rain level outside controlled chunks (the server's weather and storms). */
    private static float ambientRain;
    /** How far outside a controlled chunk its weather still reaches the camera, in blocks. */
    private static final double CONTROL_REACH = 10.0;
    private static double windSpeed;
    private static double dust;
    private static double rumble;
    private static double shake;
    private static double cloudFade;
    /** Brown-grey of a debris cloud seen from inside. */
    private static final float[] DUST_COLOR = {0.4F, 0.35F, 0.3F};

    private LocalWeather() {
    }

    public static double windSpeed() {
        return windSpeed;
    }

    /** How far the vanilla cloud layer is faded out, from 0 (not at all) to 1 (gone). */
    public static double cloudFade() {
        return cloudFade;
    }

    /**
     * The world's own rain level, 0..1, as the server sets it: without the storms and controlled
     * chunks near the camera that this class blends into the level's rain level.
     */
    public static float worldRain(ClientLevel level) {
        if (level != trackedLevel || writtenRain < 0) {
            return level.getRainLevel(1.0F);
        }
        // A level the server changed since we last wrote it holds the server's value.
        return level.rainLevel != writtenRain ? level.rainLevel : serverRain;
    }

    /** The world's own thunder level, 0..1, like {@link #worldRain}; as in vanilla, no thunder without rain. */
    public static float worldThunder(ClientLevel level) {
        if (level != trackedLevel || writtenThunder < 0) {
            return level.getThunderLevel(1.0F);
        }
        float thunderLevel = level.thunderLevel != writtenThunder ? level.thunderLevel : serverThunder;
        return thunderLevel * worldRain(level);
    }

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level != trackedLevel) {
            trackedLevel = level;
            writtenRain = -1;
            writtenThunder = -1;
            rain = 0;
            thunder = 0;
            controlledRain = 0;
            controlledThunder = 0;
            clear = 0;
            ambientRain = 0;
            if (level != null) {
                serverRain = level.rainLevel;
                serverThunder = level.thunderLevel;
            }
        }
        if (level == null) {
            return;
        }
        Vec3 cam = mc.gameRenderer.getMainCamera().position();
        double targetRain = 0;
        double targetThunder = 0;
        double nearestDust = 0;
        double nearestRumble = 0;
        double targetCloudFade = 0;
        double range = StormsConfig.CLIENT.renderDistance.get();
        for (StormState s : ClientStormManager.storms()) {
            double ds = Math.hypot(s.x - cam.x, s.z - cam.z) - s.radius;
            double grown = Noise.smoothstep(0.05, 0.35, s.intensity);
            targetCloudFade = Math.max(targetCloudFade, grown * (1.0 - Noise.smoothstep(range, range + 500.0, ds)));
            double coverage = s.coverageAt(cam.x, cam.z);
            targetRain = Math.max(targetRain, Math.max(s.rainAt(cam.x, cam.z), 0.22 * coverage));
            targetThunder = Math.max(targetThunder, coverage * Noise.clamp(s.intensity * 1.2, 0.0, 1.0));
            TornadoState t = s.tornado;
            if (t != null) {
                double d = Math.hypot(t.x - cam.x, t.z - cam.z);
                double cloud = Math.max(10.0, t.coreRadius * 2.2) * Noise.smoothstep(18.0, 60.0, t.vMax);
                double low = 1.0 - Noise.smoothstep(25.0, 60.0, cam.y - t.groundY);
                if (cloud > 0) {
                    double inside = 1.0 - Noise.smoothstep(cloud * 0.45, cloud * 1.35, d);
                    if (inside * low > nearestDust) {
                        nearestDust = inside * low;
                    }
                }
                // Ground-shaking roar felt within a few hundred metres of a strong tornado.
                double strength = Noise.smoothstep(30.0, 90.0, t.vMax);
                nearestRumble = Math.max(nearestRumble, strength / (1.0 + (d / (40.0 + t.coreRadius * 3.0)) * (d / (40.0 + t.coreRadius * 3.0))));
            }
        }
        rain += (float) ((targetRain - rain) * 0.03);
        thunder += (float) ((targetThunder - thunder) * 0.02);
        tickControllers(level, cam);
        dust += (nearestDust - dust) * 0.15;
        rumble += (nearestRumble - rumble) * 0.1;
        cloudFade += (targetCloudFade - cloudFade) * 0.02;

        if (!ClientStormManager.storms().isEmpty()) {
            FIELD.sample(ClientStormManager.storms(), cam.x, cam.y, cam.z, WIND);
            windSpeed = Math.sqrt(WIND[0] * WIND[0] + WIND[1] * WIND[1] + WIND[2] * WIND[2]);
        } else {
            windSpeed *= 0.9;
        }
        double targetShake = Noise.smoothstep(28.0, 85.0, windSpeed) + 0.35 * rumble;
        shake += (targetShake - shake) * 0.2;

        boolean active = StormsConfig.CLIENT.localWeather.get() || controlledRain > 0.001F || clear > 0.001F;
        if (active) {
            applyWeather(level, StormsConfig.CLIENT.localWeather.get());
        } else if (writtenRain >= 0) {
            level.setRainLevel(serverRain);
            level.setThunderLevel(serverThunder);
            writtenRain = -1;
            writtenThunder = -1;
            ambientRain = serverRain;
        } else {
            ambientRain = level.rainLevel;
        }
    }

    /** Eases the weather of controlled chunks around the camera in and out. */
    private static void tickControllers(ClientLevel level, Vec3 cam) {
        float targetRain = 0;
        float targetThunder = 0;
        float targetClear = 0;
        int camChunkX = BlockPos.containing(cam).getX() >> 4;
        int camChunkZ = BlockPos.containing(cam).getZ() >> 4;
        for (int cx = camChunkX - 1; cx <= camChunkX + 1; cx++) {
            for (int cz = camChunkZ - 1; cz <= camChunkZ + 1; cz++) {
                ChunkWeather weather = ChunkWeather.at(level, cx << 4, cz << 4);
                if (weather == null) {
                    continue;
                }
                double dx = Math.max(0.0, Math.max((cx << 4) - cam.x, cam.x - ((cx << 4) + 16)));
                double dz = Math.max(0.0, Math.max((cz << 4) - cam.z, cam.z - ((cz << 4) + 16)));
                float reach = (float) (1.0 - Noise.smoothstep(0.0, CONTROL_REACH, Math.sqrt(dx * dx + dz * dz)));
                switch (weather.mode()) {
                    case CLEAR -> targetClear = Math.max(targetClear, reach);
                    case RAIN -> targetRain = Math.max(targetRain, reach);
                    case THUNDER -> {
                        targetRain = Math.max(targetRain, reach);
                        targetThunder = Math.max(targetThunder, reach);
                    }
                    default -> {
                    }
                }
            }
        }
        controlledRain += (targetRain - controlledRain) * 0.05F;
        controlledThunder += (targetThunder - controlledThunder) * 0.05F;
        clear += (targetClear - clear) * 0.05F;
    }

    /**
     * Whether no rain should be drawn over a column, even though it is raining near the camera:
     * the column is in a chunk held clear, or the only rain around falls on controlled chunks and
     * this column isn't in one.
     */
    public static boolean isDryColumn(Level level, BlockPos pos) {
        ChunkWeather weather = ChunkWeather.at(level, pos.getX(), pos.getZ());
        if (weather != null) {
            return weather.mode() == WeatherMode.CLEAR;
        }
        return ambientRain < 0.01F && controlledRain > 0.001F;
    }

    /**
     * Writes the weather at the camera into the client level: the most of the server's weather,
     * nearby storms (when {@code storms} is on) and nearby controlled chunks, eased off inside a
     * chunk held clear.
     */
    private static void applyWeather(ClientLevel level, boolean storms) {
        // The server sets these through packets; anything we didn't write ourselves came from it.
        if (level.rainLevel != writtenRain) {
            serverRain = level.rainLevel;
        }
        if (level.thunderLevel != writtenThunder) {
            serverThunder = level.thunderLevel;
        }
        float stormRain = storms ? rain : 0.0F;
        float stormThunder = storms ? thunder : 0.0F;
        ambientRain = Math.max(serverRain, stormRain);
        // Inside a clear chunk the sky brightens, but the rain beyond its edge stays visible.
        float r = Math.max(ambientRain, controlledRain) * (1.0F - 0.6F * clear);
        // Vanilla multiplies the thunder level by the rain level; compensate so a dark storm base
        // still darkens the sky over the rain-free updraft area.
        float th = Math.max(serverThunder, r > 0.01F ? Math.min(1.0F, stormThunder / Math.max(r, 0.35F)) : 0.0F);
        th = Math.max(th, controlledThunder) * (1.0F - clear);
        level.oRainLevel = level.rainLevel;
        level.rainLevel = r;
        level.oThunderLevel = level.thunderLevel;
        level.thunderLevel = th;
        writtenRain = r;
        writtenThunder = th;
    }

    /** Fades the vanilla cloud layer while a storm is in view. */
    public static void onExtractLevel(ExtractLevelRenderStateEvent event) {
        if (cloudFade < 0.005) {
            return;
        }
        LevelRenderState state = event.getRenderState();
        int color = state.cloudColor;
        int alpha = Math.round(ARGB.alpha(color) * (float) (1.0 - cloudFade));
        state.cloudColor = ARGB.color(alpha, color);
    }

    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (dust < 0.01 || event.getType() != FogType.ATMOSPHERIC) {
            return;
        }
        float far = event.getFarPlaneDistance();
        float near = event.getNearPlaneDistance();
        float d = (float) dust;
        event.setFarPlaneDistance(Noise.lerpF(far, 14.0F, d));
        event.setNearPlaneDistance(Noise.lerpF(near, -6.0F, d));
    }

    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        if (dust < 0.01) {
            return;
        }
        float d = (float) Math.min(1.0, dust * 1.2);
        event.setRed(Noise.lerpF(event.getRed(), DUST_COLOR[0], d));
        event.setGreen(Noise.lerpF(event.getGreen(), DUST_COLOR[1], d));
        event.setBlue(Noise.lerpF(event.getBlue(), DUST_COLOR[2], d));
    }

    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (shake < 0.01 || !StormsConfig.CLIENT.cameraShake.get()) {
            return;
        }
        double time = (ClientStormManager.clientTicks() + event.getPartialTick()) / 20.0;
        double amp = shake * 1.6;
        event.setYaw(event.getYaw() + (float) (amp * Noise.fractal(11, time * 7.0)));
        event.setPitch(event.getPitch() + (float) (amp * Noise.fractal(12, time * 7.5)));
        event.setRoll(event.getRoll() + (float) (amp * 0.6 * Noise.fractal(13, time * 5.0)));
    }
}
