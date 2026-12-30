package dev.storms.client;

import dev.storms.Storms;
import dev.storms.StormsConfig;
import dev.storms.physics.Noise;
import dev.storms.registry.ModAttributes;
import dev.storms.server.SkyExposure;
import dev.storms.server.StormShelter;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import org.joml.Matrix3x2fStack;
import org.joml.Vector3fc;

/**
 * Rain on the screen, as on a windshield. Out in the rain, drops land on the view, more when
 * facing into the wind or looking up. They gather and run together, and once one is heavy enough
 * it runs down (or sideways, or even up, in a strong wind), wobbling as it goes and leaving a
 * trail of little drops behind it. Out of the rain they slowly dry off; under water they're
 * gone at once. Positions are fractions of the screen, so the drops stay put when the camera
 * turns.
 */
public final class ScreenRain {
    private static final Identifier[] DROPS = {
        Identifier.fromNamespaceAndPath(Storms.MODID, "textures/gui/raindrop_0.png"),
        Identifier.fromNamespaceAndPath(Storms.MODID, "textures/gui/raindrop_1.png"),
        Identifier.fromNamespaceAndPath(Storms.MODID, "textures/gui/raindrop_2.png"),
    };
    private static final Identifier RUNNING = Identifier.fromNamespaceAndPath(Storms.MODID, "textures/gui/raindrop_running.png");
    private static final int MAX_DROPS = 140;
    /** A drop this big (a fraction of the screen's height) is too heavy to stay put. */
    private static final float RUN_SIZE = 0.05F;

    private static final class Drop {
        float x;
        float y;
        float size;
        float vx;
        float vy;
        int age;
        int life;
        int texture;
        boolean running;
        float wobble;
        int trailTimer;
    }

    private static final List<Drop> DROPS_ON_SCREEN = new ArrayList<>();
    private static float wet;
    private static float windRight;
    private static float windUp;

    private ScreenRain() {
    }

    public static void clear() {
        DROPS_ON_SCREEN.clear();
        wet = 0.0F;
    }

    /** Once a tick: drops land, gather and run, and dry off. */
    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || mc.isPaused()) {
            return;
        }
        Camera camera = mc.gameRenderer.getMainCamera();
        if (!StormsConfig.CLIENT.screenRaindrops.get() || !mc.options.getCameraType().isFirstPerson()
            || camera.getFluidInCamera() != net.minecraft.world.level.material.FogType.NONE) {
            DROPS_ON_SCREEN.clear();
            return;
        }
        RandomSource random = level.getRandom();
        float rain = rainOnCamera(level, camera);
        wet += (rain - wet) * 0.05F;

        // Which way the wind sweeps across the view: its component along the camera's right and up.
        double[] wind = LocalWeather.wind();
        Vector3fc left = camera.leftVector();
        Vector3fc up = camera.upVector();
        Vector3fc look = camera.forwardVector();
        windRight = (float) -(wind[0] * left.x() + wind[1] * left.y() + wind[2] * left.z());
        windUp = (float) (wind[0] * up.x() + wind[1] * up.y() + wind[2] * up.z());
        double speed = Math.sqrt(wind[0] * wind[0] + wind[1] * wind[1] + wind[2] * wind[2]);
        // Facing into the wind, or up into the falling rain, more drops hit.
        double into = speed < 0.5 ? 0.0 : -(wind[0] * look.x() + wind[2] * look.z()) / speed;
        double facing = 0.35 + 0.65 * Math.max(0.0, into) * Noise.smoothstep(2.0, 18.0, speed) + 0.8 * Math.max(0.0, look.y());
        double sight = 1.0 - StormShelter.of(mc.player, ModAttributes.STORM_SIGHT);
        double rate = rain * facing * sight * 1.1;
        int n = (int) rate + (random.nextDouble() < rate - Math.floor(rate) ? 1 : 0);
        for (int i = 0; i < n && DROPS_ON_SCREEN.size() < MAX_DROPS; i++) {
            land(random);
        }

        for (int i = DROPS_ON_SCREEN.size() - 1; i >= 0; i--) {
            Drop d = DROPS_ON_SCREEN.get(i);
            d.age++;
            if (d.running) {
                run(d, random);
            } else if (d.size >= RUN_SIZE && random.nextDouble() < 0.06) {
                d.running = true;
            }
            // Out of the rain the glass dries; small drops go first.
            boolean gone = d.age > d.life || d.x < -0.1F || d.x > 1.1F || d.y < -0.1F || d.y > 1.1F || d.size < 0.002F;
            if (wet < 0.05F && random.nextDouble() < 0.012 / Math.max(0.3, d.size / 0.012)) {
                gone = true;
            }
            if (gone) {
                DROPS_ON_SCREEN.remove(i);
            }
        }
    }

    /** A new drop lands; if it lands on another, they run together. */
    private static void land(RandomSource random) {
        float x = random.nextFloat();
        float y = random.nextFloat();
        float size = 0.012F + 0.03F * (float) Math.pow(random.nextFloat(), 2.2);
        for (Drop d : DROPS_ON_SCREEN) {
            float dx = (d.x - x) * 1.7F;
            float dy = d.y - y;
            float reach = (d.size + size) * 0.5F;
            if (!d.running && dx * dx + dy * dy < reach * reach) {
                d.size = (float) Math.sqrt(d.size * d.size + size * size);
                return;
            }
        }
        Drop d = new Drop();
        d.x = x;
        d.y = y;
        d.size = size;
        d.life = 400 + random.nextInt(500);
        d.texture = random.nextInt(DROPS.length);
        d.wobble = random.nextFloat() * 10.0F;
        DROPS_ON_SCREEN.add(d);
    }

    /** A heavy drop runs: down the glass, pushed along by the wind, wobbling, leaving droplets behind. */
    private static void run(Drop d, RandomSource random) {
        float gravity = 0.0006F + 0.022F * d.size;
        float targetX = windRight * 0.00045F + (float) Math.sin(d.age * 0.35 + d.wobble) * 0.0009F;
        float targetY = gravity - windUp * 0.0004F;
        d.vx += (targetX - d.vx) * 0.25F;
        d.vy += (targetY - d.vy) * 0.25F;
        d.x += d.vx;
        d.y += d.vy;
        d.size *= 0.9985F;
        // Now and then it leaves a little drop behind, and picks up any it runs into.
        if (++d.trailTimer > 3 + random.nextInt(4) && DROPS_ON_SCREEN.size() < MAX_DROPS) {
            d.trailTimer = 0;
            Drop t = new Drop();
            t.x = d.x - d.vx * 2.0F;
            t.y = d.y - d.vy * 2.0F;
            t.size = d.size * (0.18F + 0.12F * random.nextFloat());
            d.size *= 0.995F;
            t.life = 120 + random.nextInt(200);
            t.texture = random.nextInt(DROPS.length);
            DROPS_ON_SCREEN.add(t);
        }
        for (Drop o : DROPS_ON_SCREEN) {
            if (o == d || o.running || o.size > d.size) {
                continue;
            }
            float dx = (o.x - d.x) * 1.7F;
            float dy = o.y - d.y;
            float reach = (o.size + d.size) * 0.5F;
            if (dx * dx + dy * dy < reach * reach && o.age > 8) {
                d.size = (float) Math.sqrt(d.size * d.size + o.size * o.size * 0.6F);
                o.size = 0.0F;
            }
        }
    }

    /** How hard rain is falling on the camera: 0 under a roof or out of the rain, up to 1. */
    private static float rainOnCamera(ClientLevel level, Camera camera) {
        BlockPos pos = BlockPos.containing(camera.position());
        if (SkyExposure.at(level, pos.getX(), pos.getY(), pos.getZ()) < 0.5 || !level.canSeeSky(pos)) {
            return 0.0F;
        }
        Biome.Precipitation p = LocalWeather.columnPrecipitation(level, pos);
        if (p == null) {
            p = level.getBiome(pos).value().getPrecipitationAt(pos, level.getSeaLevel());
        }
        if (p != Biome.Precipitation.RAIN) {
            return 0.0F;
        }
        return Mth.clamp(level.getRainLevel(1.0F) + 0.6F * (float) LocalWeather.deluge(), 0.0F, 1.0F);
    }

    /** Draws the drops, over the world and under the hotbar. */
    public static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        if (DROPS_ON_SCREEN.isEmpty()) {
            return;
        }
        int w = graphics.guiWidth();
        int h = graphics.guiHeight();
        Matrix3x2fStack pose = graphics.pose();
        for (Drop d : DROPS_ON_SCREEN) {
            float px = d.size * h;
            if (px < 0.5F) {
                continue;
            }
            float fadeIn = Math.min(1.0F, d.age / 3.0F);
            float fadeOut = Mth.clamp((d.life - d.age) / 60.0F, 0.0F, 1.0F);
            int alpha = (int) (255 * fadeIn * fadeOut);
            if (alpha <= 4) {
                continue;
            }
            int color = (alpha << 24) | 0xFFFFFF;
            pose.pushMatrix();
            pose.translate(d.x * w, d.y * h);
            if (d.running) {
                // Drawn out along the way it's running.
                float ang = (float) Math.atan2(d.vy, d.vx) - (float) (Math.PI / 2.0);
                pose.rotate(ang);
                float speed = (float) Math.hypot(d.vx, d.vy);
                float stretch = 1.0F + Math.min(1.2F, speed * 220.0F);
                pose.scale(px / 32.0F, px * stretch / 64.0F);
                graphics.blit(RenderPipelines.GUI_TEXTURED, RUNNING, -16, -48, 0.0F, 0.0F, 32, 64, 32, 64, color);
            } else {
                pose.scale(px / 64.0F, px / 64.0F);
                graphics.blit(RenderPipelines.GUI_TEXTURED, DROPS[d.texture], -32, -32, 0.0F, 0.0F, 64, 64, 64, 64, color);
            }
            pose.popMatrix();
        }
    }

    /** How many drops are on the screen now (for tests). */
    public static int count() {
        return DROPS_ON_SCREEN.size();
    }
}
