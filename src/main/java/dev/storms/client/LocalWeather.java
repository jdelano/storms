package dev.storms.client;

import dev.storms.StormsConfig;
import dev.storms.physics.Noise;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoState;
import dev.storms.sim.WindField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.util.ARGB;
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

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level != trackedLevel) {
            trackedLevel = level;
            writtenRain = -1;
            writtenThunder = -1;
            rain = 0;
            thunder = 0;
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

        if (StormsConfig.CLIENT.localWeather.get()) {
            applyWeather(level);
        } else if (writtenRain >= 0) {
            level.setRainLevel(serverRain);
            level.setThunderLevel(serverThunder);
            writtenRain = -1;
            writtenThunder = -1;
        }
    }

    /** Writes max(server weather, local storm weather) into the client level. */
    private static void applyWeather(ClientLevel level) {
        // The server sets these through packets; anything we didn't write ourselves came from it.
        if (level.rainLevel != writtenRain) {
            serverRain = level.rainLevel;
        }
        if (level.thunderLevel != writtenThunder) {
            serverThunder = level.thunderLevel;
        }
        float r = Math.max(serverRain, rain);
        // Vanilla multiplies the thunder level by the rain level; compensate so a dark storm base
        // still darkens the sky over the rain-free updraft area.
        float th = Math.max(serverThunder, r > 0.01F ? Math.min(1.0F, thunder / Math.max(r, 0.35F)) : 0.0F);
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
