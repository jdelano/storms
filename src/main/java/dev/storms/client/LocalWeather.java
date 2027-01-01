package dev.storms.client;

import dev.storms.StormsConfig;
import dev.storms.physics.Noise;
import dev.storms.registry.ModAttributes;
import dev.storms.server.SkyExposure;
import dev.storms.server.StormShelter;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoState;
import dev.storms.sim.WindField;
import dev.storms.weather.ChunkWeather;
import dev.storms.weather.WeatherMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jspecify.annotations.Nullable;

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
 * then drawn only over the columns where it is falling (see {@link #columnPrecipitation}), so from a clear
 * chunk in a storm you can watch the rain come down just past its edge.
 *
 * <p>A blizzard snows instead of raining, wherever it goes, and its heavy, wind-driven snow
 * closes the fog in to a few blocks: a whiteout. A chunk held in a snowstorm does the same while
 * the camera is in or near it. Under a roof, out of the wind, the view clears.
 *
 * <p>A sand storm brings no rain, but inside its wall of dust the fog closes in and turns brown,
 * dark at the wall and lighter further back: a brownout. Fine dust gets in everywhere, so a roof
 * only thins it.
 *
 * <p>In a hurricane's eyewall and its heaviest bands the rain comes down in sheets, driven by
 * the gale, and the fog closes in to a few dozen blocks of grey. In the eye the sky clears.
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
    /** 0..1 how much of the wind reaches the camera from the open sky. */
    private static double windOpen = 1.0;
    private static double dust;
    private static double rumble;
    private static double shake;
    private static double cloudFade;
    /** 0..1 blizzard snow rate at the camera. */
    private static float blizzardSnow;
    /** 0..1 how far the camera is inside or near a chunk held in a snowstorm. */
    private static float controlledSnow;
    /** 0..1 how open to the sky the camera is: sheltered places don't white out. */
    private static double exposure = 1.0;
    /** 0..1 how much blowing snow hides the view. */
    private static double whiteout;
    /** How far you can see in the thickest whiteout, in blocks. */
    private static final float WHITEOUT_VIEW = 14.0F;
    /** 0..1 dust from a sand storm at the camera, before shelter. */
    private static double sandDust;
    /** 0..1 how much blowing sand and dust hides the view. */
    private static double brownout;
    /** How far you can see in the thickest dust, in blocks. */
    private static final float BROWNOUT_VIEW = 16.0F;
    /** 0..1 hurricane rain at the camera, out in the open. */
    private static double hurricaneRain;
    /** 0..1 how much a hurricane's driving rain hides the view. */
    private static double deluge;
    /** How far you can see in a hurricane's heaviest rain, in blocks. */
    private static final float DELUGE_VIEW = 40.0F;
    /** How far you can see in the thickest of a fire's smoke, in blocks. */
    private static final float SMOKE_VIEW = 28.0F;
    /** How far you can see in the thickest of a volcano's ash, in blocks. */
    private static final float ASH_VIEW = 36.0F;
    /** Brown-grey of a debris cloud seen from inside. */
    private static final float[] DUST_COLOR = {0.4F, 0.35F, 0.3F};

    private LocalWeather() {
    }

    public static double windSpeed() {
        return windSpeed;
    }

    /** The wind at the camera from nearby storms, m/s (x, y, z). Don't modify it. */
    public static double[] wind() {
        return WIND;
    }

    /** 0..1 how much blowing snow hides the view at the camera. */
    public static double whiteout() {
        return whiteout;
    }

    /** 0..1 blizzard snow at the camera, from a blizzard or a chunk held in a snowstorm. */
    public static double snowfall() {
        return Math.max(blizzardSnow, controlledSnow) * exposure;
    }

    /** 0..1 how much blowing sand hides the view at the camera. */
    public static double brownout() {
        return brownout;
    }

    /** 0..1 how much a hurricane's driving rain hides the view at the camera. */
    public static double deluge() {
        return deluge;
    }

    /** 0..1 sand storm dust at the camera, out in the open. */
    public static double sandDust() {
        return sandDust;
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
            controlledSnow = 0;
            blizzardSnow = 0;
            whiteout = 0;
            sandDust = 0;
            brownout = 0;
            hurricaneRain = 0;
            deluge = 0;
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
        double targetSnow = 0;
        double targetSand = 0;
        double targetHurricane = 0;
        double range = StormsConfig.CLIENT.renderDistance.get();
        for (StormState s : ClientStormManager.storms()) {
            double ds = Math.hypot(s.x - cam.x, s.z - cam.z) - s.radius;
            double grown = Noise.smoothstep(0.05, 0.35, s.intensity);
            targetCloudFade = Math.max(targetCloudFade, grown * (1.0 - Noise.smoothstep(range, range + 500.0, ds)));
            if (s.isSandstorm()) {
                // Dust, not rain: it thins out toward the top of the wall.
                double low = 1.0 - Noise.smoothstep(s.cloudBaseY - 35.0, s.cloudBaseY + 5.0, cam.y);
                targetSand = Math.max(targetSand, s.dustAt(cam.x, cam.z) * low);
                continue;
            }
            double coverage = s.coverageAt(cam.x, cam.z);
            double precipitation = s.rainAt(cam.x, cam.z);
            targetRain = Math.max(targetRain, Math.max(precipitation, 0.22 * coverage));
            if (s.isBlizzard()) {
                // A blizzard's sky is a flat grey, never the near-black of a thunderstorm.
                targetSnow = Math.max(targetSnow, precipitation);
                targetThunder = Math.max(targetThunder, 0.25 * coverage * Noise.clamp(s.intensity, 0.0, 1.0));
                continue;
            }
            if (s.isHurricane()) {
                // Dark under the overcast and the eyewall; bright and clear in the eye.
                targetThunder = Math.max(targetThunder, 0.85 * coverage * Noise.clamp(s.intensity * 1.2, 0.0, 1.0));
                targetHurricane = Math.max(targetHurricane, precipitation);
                continue;
            }
            if (s.isRainstorm()) {
                // Grey and gloomy, but never the near-black under a supercell; darker if it thunders.
                targetThunder = Math.max(targetThunder, (s.thundery() ? 0.6 : 0.35) * coverage * Noise.clamp(s.intensity, 0.0, 1.0));
                continue;
            }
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
        blizzardSnow += (float) ((targetSnow - blizzardSnow) * 0.03);
        // The wall arrives all at once: the dust thickens fast and clears slowly.
        sandDust += (targetSand - sandDust) * (targetSand > sandDust ? 0.08 : 0.03);
        hurricaneRain += (targetHurricane - hurricaneRain) * 0.04;
        tickControllers(level, cam);
        tickWhiteout(level, cam);
        dust += (nearestDust - dust) * 0.15;
        rumble += (nearestRumble - rumble) * 0.1;
        // Minecraft's own clouds are hidden above a volcano's ash cloud, and a wildfire's smoke.
        targetCloudFade = Math.max(targetCloudFade, Math.min(1.0, Math.max(Math.max(ClientVolcanoes.gloom() * 1.5, ClientVolcanoes.cloudFade()),
            Math.max(ClientFires.haze(), ClientFires.skyGlow() * 2.0))));
        cloudFade += (targetCloudFade - cloudFade) * 0.02;

        if (!ClientStormManager.storms().isEmpty()) {
            FIELD.sample(ClientStormManager.storms(), cam.x, cam.y, cam.z, WIND);
            // Out of the wind's reach underground it is heard and felt as little as it pushes.
            double open = SkyExposure.at(level, Mth.floor(cam.x), Mth.floor(cam.y), Mth.floor(cam.z));
            windOpen += (open - windOpen) * 0.1;
            windSpeed = windOpen * Math.sqrt(WIND[0] * WIND[0] + WIND[1] * WIND[1] + WIND[2] * WIND[2]);
        } else {
            windSpeed *= 0.9;
            WIND[0] *= 0.9;
            WIND[1] *= 0.9;
            WIND[2] *= 0.9;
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
        float targetSnow = 0;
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
                    case SNOW -> {
                        targetRain = Math.max(targetRain, reach);
                        targetThunder = Math.max(targetThunder, 0.25F * reach);
                        targetSnow = Math.max(targetSnow, reach);
                    }
                    default -> {
                    }
                }
            }
        }
        controlledRain += (targetRain - controlledRain) * 0.05F;
        controlledThunder += (targetThunder - controlledThunder) * 0.05F;
        clear += (targetClear - clear) * 0.05F;
        controlledSnow += (targetSnow - controlledSnow) * 0.05F;
    }

    /** Eases the whiteout in and out with the snow at the camera and how sheltered it is. */
    private static void tickWhiteout(ClientLevel level, Vec3 cam) {
        BlockPos pos = BlockPos.containing(cam);
        double sky = level.getBrightness(LightLayer.SKY, pos);
        exposure += (Noise.smoothstep(5.0, 14.0, sky) - exposure) * 0.1;
        double snow = Math.max(Noise.smoothstep(0.1, 0.8, blizzardSnow), 0.9 * controlledSnow) * (1.0F - clear);
        double target = snow * exposure;
        whiteout += (target - whiteout) * 0.05;
        // Dust drifts indoors too, so a roof only thins it.
        double sand = Noise.smoothstep(0.05, 0.75, sandDust) * (1.0F - clear) * (0.4 + 0.6 * exposure);
        brownout += (sand - brownout) * 0.06;
        // Out in the open the rain drives straight into your face; under a roof you can see out.
        double sheets = Noise.smoothstep(0.45, 0.95, hurricaneRain) * (1.0F - clear) * (0.25 + 0.75 * exposure);
        deluge += (sheets - deluge) * 0.05;
    }

    /**
     * What to draw falling on a column near the camera, or null to leave it to vanilla. Nothing
     * falls in a chunk held clear, nor outside controlled chunks when theirs is the only rain
     * around. Snow falls in a chunk held in a snowstorm and under a blizzard, whatever the biome.
     */
    public static Biome.@Nullable Precipitation columnPrecipitation(Level level, BlockPos pos) {
        ChunkWeather weather = ChunkWeather.at(level, pos.getX(), pos.getZ());
        if (weather != null) {
            return switch (weather.mode()) {
                case CLEAR -> Biome.Precipitation.NONE;
                case SNOW -> Biome.Precipitation.SNOW;
                default -> null;
            };
        }
        if (ambientRain < 0.01F && controlledRain > 0.001F) {
            return Biome.Precipitation.NONE;
        }
        // A blizzard's snow field spans hundreds of blocks, so whether it snows at the camera
        // stands for every column drawn around it.
        return blizzardSnow > 0.03F ? Biome.Precipitation.SNOW : null;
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
        if (event.getType() != FogType.ATMOSPHERIC) {
            return;
        }
        FogData fog = event.getFogData();
        float far = event.getFarPlaneDistance();
        float near = event.getNearPlaneDistance();
        float skyEnd = fog.skyEnd;
        float cloudEnd = fog.cloudEnd;
        closeInFog(event);
        if (underDrawnWater()) {
            // Under a tsunami's muddy water: you can hardly see your hand.
            event.setNearPlaneDistance(0.0F);
            event.setFarPlaneDistance(6.0F);
            fog.skyEnd = 6.0F;
            fog.cloudEnd = 6.0F;
            return;
        }
        // Storm sight clears the view back toward what it was without the storm.
        float sight = (float) stormSight();
        if (sight > 0.0F) {
            event.setFarPlaneDistance(Noise.lerpF(event.getFarPlaneDistance(), far, sight));
            event.setNearPlaneDistance(Noise.lerpF(event.getNearPlaneDistance(), near, sight));
            fog.skyEnd = Noise.lerpF(fog.skyEnd, skyEnd, sight);
            fog.cloudEnd = Noise.lerpF(fog.cloudEnd, cloudEnd, sight);
        }
    }

    /** Whether the camera is under a tsunami's drawn water. */
    private static boolean underDrawnWater() {
        net.minecraft.world.phys.Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().position();
        return ClientCoast.underWater(cam.x, cam.y, cam.z) > 0.05;
    }

    /** The local player's storm sight, 0..1. */
    private static double stormSight() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? 0.0 : StormShelter.of(mc.player, ModAttributes.STORM_SIGHT);
    }

    /** Closes the fog in for blowing snow, dust, a hurricane's rain or a tornado's debris cloud. */
    private static void closeInFog(ViewportEvent.RenderFog event) {
        if (whiteout >= 0.01) {
            // Snow hides the land and the sky alike, and the storm's clouds above it.
            float w = (float) whiteout;
            FogData fog = event.getFogData();
            event.setFarPlaneDistance(closeIn(event.getFarPlaneDistance(), WHITEOUT_VIEW, w));
            event.setNearPlaneDistance(Math.min(event.getNearPlaneDistance(), Noise.lerpF(event.getNearPlaneDistance(), -2.0F, w)));
            fog.skyEnd = closeIn(fog.skyEnd, WHITEOUT_VIEW * 1.5F, w);
            fog.cloudEnd = closeIn(fog.cloudEnd, WHITEOUT_VIEW * 2.0F, w);
        }
        if (brownout >= 0.01) {
            float b = (float) brownout;
            FogData fog = event.getFogData();
            event.setFarPlaneDistance(closeIn(event.getFarPlaneDistance(), BROWNOUT_VIEW, b));
            event.setNearPlaneDistance(Math.min(event.getNearPlaneDistance(), Noise.lerpF(event.getNearPlaneDistance(), -4.0F, b)));
            fog.skyEnd = closeIn(fog.skyEnd, BROWNOUT_VIEW * 1.5F, b);
            fog.cloudEnd = closeIn(fog.cloudEnd, BROWNOUT_VIEW * 2.0F, b);
        }
        if (deluge >= 0.01) {
            float d = (float) deluge;
            FogData fog = event.getFogData();
            event.setFarPlaneDistance(closeIn(event.getFarPlaneDistance(), DELUGE_VIEW, d));
            fog.skyEnd = closeIn(fog.skyEnd, DELUGE_VIEW * 2.0F, d);
            fog.cloudEnd = closeIn(fog.cloudEnd, DELUGE_VIEW * 3.0F, d);
        }
        double hazardDust = ClientHazards.dust();
        if (hazardDust >= 0.01) {
            // The dust thrown up by an impact or a slide.
            float s = (float) hazardDust;
            FogData fog = event.getFogData();
            event.setFarPlaneDistance(closeIn(event.getFarPlaneDistance(), 30.0F, s));
            fog.skyEnd = closeIn(fog.skyEnd, 60.0F, s);
        }
        double ashAir = ClientVolcanoes.haze();
        if (ashAir >= 0.01) {
            // Under a volcano's ash cloud: a gloom you can see only a few dozen blocks into.
            float s = (float) ashAir;
            FogData fog = event.getFogData();
            event.setFarPlaneDistance(closeIn(event.getFarPlaneDistance(), ASH_VIEW, s));
            event.setNearPlaneDistance(Math.min(event.getNearPlaneDistance(), Noise.lerpF(event.getNearPlaneDistance(), 0.0F, s)));
            fog.skyEnd = closeIn(fog.skyEnd, ASH_VIEW * 2.0F, s);
            fog.cloudEnd = closeIn(fog.cloudEnd, ASH_VIEW * 3.0F, s);
        }
        double fireSky = ClientFires.skyGlow();
        if (fireSky >= 0.02) {
            // A big fire fills the air around with smoke: the land fades into its glow.
            float s = (float) fireSky * 0.6F;
            event.setFarPlaneDistance(closeIn(event.getFarPlaneDistance(), 120.0F, s));
            FogData fog = event.getFogData();
            fog.skyEnd = closeIn(fog.skyEnd, 200.0F, s);
        }
        double smoke = ClientFires.haze();
        if (smoke >= 0.01) {
            // Smoke: the land fades into a brown haze a few dozen blocks off, and the sky with it.
            float s = (float) smoke;
            FogData fog = event.getFogData();
            event.setFarPlaneDistance(closeIn(event.getFarPlaneDistance(), SMOKE_VIEW, s));
            event.setNearPlaneDistance(Math.min(event.getNearPlaneDistance(), Noise.lerpF(event.getNearPlaneDistance(), 0.0F, s)));
            fog.skyEnd = closeIn(fog.skyEnd, SMOKE_VIEW * 1.5F, s);
            fog.cloudEnd = closeIn(fog.cloudEnd, SMOKE_VIEW * 2.0F, s);
        }
        if (dust < 0.01) {
            return;
        }
        float far = event.getFarPlaneDistance();
        float near = event.getNearPlaneDistance();
        float d = (float) dust;
        event.setFarPlaneDistance(Noise.lerpF(far, 14.0F, d));
        event.setNearPlaneDistance(Noise.lerpF(near, -6.0F, d));
    }

    /**
     * Brings a fog distance in toward {@code to} as {@code w} goes from 0 to 1. The blend is
     * geometric, so a far fog (hundreds of blocks) still closes in to a few dozen well before
     * the thickest snow: visibility falls off the way it does in snow that grows heavier.
     */
    private static float closeIn(float from, float to, float w) {
        if (from <= to) {
            return from;
        }
        return (float) Math.exp(Noise.lerpF((float) Math.log(from), (float) Math.log(to), w));
    }

    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        float red = event.getRed();
        float green = event.getGreen();
        float blue = event.getBlue();
        tintFog(event);
        if (underDrawnWater()) {
            event.setRed(0.2F);
            event.setGreen(0.17F);
            event.setBlue(0.11F);
            return;
        }
        float sight = (float) stormSight();
        if (sight > 0.0F) {
            event.setRed(Noise.lerpF(event.getRed(), red, sight));
            event.setGreen(Noise.lerpF(event.getGreen(), green, sight));
            event.setBlue(Noise.lerpF(event.getBlue(), blue, sight));
        }
    }

    /** Tints the fog for blowing snow, dust, a hurricane's rain or a tornado's debris cloud. */
    private static void tintFog(ViewportEvent.ComputeFogColor event) {
        if (whiteout >= 0.01) {
            // Blowing snow scatters the light into a flat, bluish white, as bright as the day allows.
            float brightest = Math.max(event.getRed(), Math.max(event.getGreen(), event.getBlue()));
            float grey = Math.min(0.9F, brightest * 1.6F + 0.05F);
            float w = (float) Math.min(1.0, whiteout * 1.3);
            event.setRed(Noise.lerpF(event.getRed(), grey * 0.95F, w));
            event.setGreen(Noise.lerpF(event.getGreen(), grey * 0.97F, w));
            event.setBlue(Noise.lerpF(event.getBlue(), grey, w));
        }
        if (brownout >= 0.01) {
            // Sunlight through dust: tan at the edges, a deep orange-brown inside the wall, and
            // only as bright as the day allows.
            float brightest = Math.max(event.getRed(), Math.max(event.getGreen(), event.getBlue()));
            float light = Math.min(1.0F, brightest * 1.25F + 0.06F);
            float b = (float) Math.min(1.0, brownout * 1.3);
            float thick = (float) Noise.smoothstep(0.3, 0.95, sandDust);
            float red = Noise.lerpF(0.82F, 0.58F, thick) * light;
            float green = Noise.lerpF(0.64F, 0.37F, thick) * light;
            float blue = Noise.lerpF(0.42F, 0.19F, thick) * light;
            event.setRed(Noise.lerpF(event.getRed(), red, b));
            event.setGreen(Noise.lerpF(event.getGreen(), green, b));
            event.setBlue(Noise.lerpF(event.getBlue(), blue, b));
        }
        if (deluge >= 0.01) {
            // Rain and spray: a cold blue-grey, as dim as the storm makes the day.
            float brightest = Math.max(event.getRed(), Math.max(event.getGreen(), event.getBlue()));
            float light = Math.min(0.75F, brightest * 1.1F + 0.05F);
            float d = (float) Math.min(1.0, deluge * 1.2);
            event.setRed(Noise.lerpF(event.getRed(), 0.58F * light, d));
            event.setGreen(Noise.lerpF(event.getGreen(), 0.62F * light, d));
            event.setBlue(Noise.lerpF(event.getBlue(), 0.68F * light, d));
        }
        double hazardDust = ClientHazards.dust();
        if (hazardDust >= 0.01) {
            float brightest = Math.max(event.getRed(), Math.max(event.getGreen(), event.getBlue()));
            float light = Math.min(0.8F, brightest * 0.9F + 0.04F);
            float g = (float) Math.min(1.0, hazardDust * 1.2);
            event.setRed(Noise.lerpF(event.getRed(), 0.62F * light, g));
            event.setGreen(Noise.lerpF(event.getGreen(), 0.56F * light, g));
            event.setBlue(Noise.lerpF(event.getBlue(), 0.5F * light, g));
        }
        double gloom = Math.max(ClientVolcanoes.gloom(), ClientVolcanoes.haze());
        if (gloom >= 0.01) {
            // Daylight through a volcano's ash: a dim, dirty grey-brown, near dark under the thick of it.
            float brightest = Math.max(event.getRed(), Math.max(event.getGreen(), event.getBlue()));
            float light = Math.min(0.6F, brightest * 0.55F + 0.03F) * (1.0F - 0.6F * (float) ClientVolcanoes.gloom());
            float g = (float) Math.min(1.0, gloom * 1.3);
            event.setRed(Noise.lerpF(event.getRed(), 0.5F * light, g));
            event.setGreen(Noise.lerpF(event.getGreen(), 0.45F * light, g));
            event.setBlue(Noise.lerpF(event.getBlue(), 0.4F * light, g));
        }
        double fireSky = ClientFires.skyGlow();
        if (fireSky >= 0.01) {
            // A big fire lights the smoky air orange-red for miles around, most of all at night,
            // when it's the only light there is. By day its glow is lost in the sunlight. How dark
            // it is goes by the sky, not the fog's colour, which ash or smoke may already have dimmed.
            net.minecraft.client.multiplayer.ClientLevel lvl = net.minecraft.client.Minecraft.getInstance().level;
            float dark = lvl == null ? 0.0F : Math.min(1.0F, lvl.getSkyDarken() / 11.0F);
            float g = (float) fireSky * (0.06F + 0.94F * dark * dark);
            event.setRed(Math.min(1.0F, Noise.lerpF(event.getRed(), 0.85F, g * 0.75F)));
            event.setGreen(Noise.lerpF(event.getGreen(), 0.28F, g * 0.75F));
            event.setBlue(Noise.lerpF(event.getBlue(), 0.06F, g * 0.75F));
        }
        double smoke = ClientFires.haze();
        if (smoke >= 0.01) {
            // Smoke filters the daylight to a dim orange-brown, lit redder by flames nearby.
            float brightest = Math.max(event.getRed(), Math.max(event.getGreen(), event.getBlue()));
            float light = Math.min(0.85F, brightest * 0.9F + 0.04F);
            // The flames' light shows in the smoke most when it's dark; by day the sun drowns it.
            net.minecraft.client.multiplayer.ClientLevel lvl = net.minecraft.client.Minecraft.getInstance().level;
            float dark = lvl == null ? 0.0F : Math.min(1.0F, lvl.getSkyDarken() / 11.0F);
            float fire = (float) ClientFires.glow() * (0.25F + 0.75F * dark);
            float s = (float) Math.min(1.0, smoke * 1.3);
            event.setRed(Noise.lerpF(event.getRed(), Math.min(1.0F, 0.56F * light + 0.45F * fire), s));
            event.setGreen(Noise.lerpF(event.getGreen(), 0.46F * light + 0.14F * fire, s));
            event.setBlue(Noise.lerpF(event.getBlue(), 0.37F * light + 0.03F * fire, s));
        }
        if (dust < 0.01) {
            return;
        }
        float d = (float) Math.min(1.0, dust * 1.2);
        event.setRed(Noise.lerpF(event.getRed(), DUST_COLOR[0], d));
        event.setGreen(Noise.lerpF(event.getGreen(), DUST_COLOR[1], d));
        event.setBlue(Noise.lerpF(event.getBlue(), DUST_COLOR[2], d));
    }

    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        double quake = ClientQuakes.cameraShake();
        if ((shake < 0.01 && quake < 0.01) || !StormsConfig.CLIENT.cameraShake.get()) {
            return;
        }
        double time = (ClientStormManager.clientTicks() + event.getPartialTick()) / 20.0;
        double amp = shake * 1.6;
        double yaw = amp * Noise.fractal(11, time * 7.0);
        double pitch = amp * Noise.fractal(12, time * 7.5);
        double roll = amp * 0.6 * Noise.fractal(13, time * 5.0);
        if (quake >= 0.01) {
            // An earthquake jolts: quick, jerky shaking on top of a slower sway of the ground.
            double q = quake * 4.0;
            yaw += q * (0.45 * Noise.fractal(21, time * 11.0) + 0.25 * Noise.smooth(24, time * 1.7));
            pitch += q * (0.7 * Noise.fractal(22, time * 13.0) + 0.2 * Noise.smooth(25, time * 2.1));
            roll += q * (0.55 * Noise.fractal(23, time * 9.0) + 0.3 * Noise.smooth(26, time * 1.3));
        }
        event.setYaw(event.getYaw() + (float) yaw);
        event.setPitch(event.getPitch() + (float) pitch);
        event.setRoll(event.getRoll() + (float) roll);
    }
}
