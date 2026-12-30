package dev.storms.client.render;

import dev.storms.StormsConfig;
import dev.storms.client.ClientStormManager;
import dev.storms.physics.Noise;
import dev.storms.sim.StormState;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * The light of lightning in the storm clouds. Every stroke lights up the cloud around where it
 * leaves the base, and between strokes a thunderstorm flickers with lightning inside the cloud,
 * now and then running along its underside as crawlers, each followed by thunder as long after
 * it as sound takes to arrive. The cloud sprites and the funnel ask {@link #glowAt} how brightly
 * they're lit.
 */
public final class LightningFlashes {
    private static final double SOUND_SPEED = 343.0;
    private static final double RANGE = 900.0;

    /** One flash: a light in the cloud, and for a crawler its channel along the base. */
    static final class Flash {
        double x;
        double y;
        double z;
        double radius;
        float strength;
        /** How brightly it's lit this frame, 0..1. */
        float current;
        long seed;
        double start;
        double length;
        /** Set for strokes: their bolt sets {@link #current}, and the flash goes when the bolt does. */
        int bolt = -1;
        double lastSeen;
        BoltShape crawler;
        double crawlerCos;
        double crawlerSin;
    }

    private record Thunder(double at, double x, double y, double z, float volume, float pitch) {
    }

    private static final List<Flash> FLASHES = new ArrayList<>();
    private static final Map<Integer, Flash> BY_BOLT = new HashMap<>();
    private static final List<Thunder> THUNDER = new ArrayList<>();
    private static double now;
    private static boolean any;

    private LightningFlashes() {
    }

    public static void clear() {
        FLASHES.clear();
        BY_BOLT.clear();
        THUNDER.clear();
        any = false;
    }

    /** Whether any flash is lighting the clouds now: if not, nothing need ask {@link #glowAt}. */
    public static boolean any() {
        return any;
    }

    static List<Flash> flashes() {
        return FLASHES;
    }

    /** How brightly the brightest flash inside a cloud (not a stroke's) is lit now, and whether it's a crawler (for tests). */
    public static float brightestInCloud(boolean crawlersOnly) {
        float best = 0.0F;
        for (Flash f : FLASHES) {
            if (f.bolt < 0 && (!crawlersOnly || f.crawler != null)) {
                best = Math.max(best, f.current);
            }
        }
        return best;
    }

    /** A stroke's bolt reports how brightly it's lit, each frame it's drawn. */
    static void bolt(int id, double x, double y, double z, double cloudBase, float brightness) {
        Flash f = BY_BOLT.get(id);
        if (f == null) {
            f = new Flash();
            f.bolt = id;
            f.x = x;
            f.y = cloudBase - 4.0;
            f.z = z;
            f.radius = 170.0;
            f.strength = 1.3F;
            BY_BOLT.put(id, f);
            FLASHES.add(f);
        }
        f.current = brightness;
        f.lastSeen = now;
        any = true;
    }

    /**
     * Lightning in a volcano's ash column: the grinding ash charges it, and short branching bolts
     * flicker through the plume, with a sharp crackle of thunder.
     */
    public static void volcanic(double x, double y, double z, double length, RandomSource random) {
        double seconds = ClientStormManager.clientTicks() / 20.0;
        Flash f = new Flash();
        f.x = x;
        f.y = y;
        f.z = z;
        f.radius = 70.0;
        f.strength = 1.1F;
        f.seed = random.nextLong();
        f.start = seconds;
        f.length = 0.12 + random.nextDouble() * 0.3;
        f.crawler = BoltShape.crawler(f.seed, length);
        double yaw = random.nextDouble() * Math.PI * 2.0;
        f.crawlerCos = Math.cos(yaw);
        f.crawlerSin = Math.sin(yaw);
        FLASHES.add(f);
        any = true;
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().position();
        double d = Math.sqrt((x - cam.x) * (x - cam.x) + (y - cam.y) * (y - cam.y) + (z - cam.z) * (z - cam.z));
        float volume = (float) Noise.clamp(1.0 - d / 600.0, 0.05, 0.6);
        THUNDER.add(new Thunder(seconds + d / SOUND_SPEED, x, y, z, volume, (float) (0.9 + 0.3 * random.nextDouble())));
    }

    /** Once a tick: start lightning inside the storms near the camera, and sound the thunder that's due. */
    public static void tick(Minecraft mc) {
        if (mc.level == null || mc.isPaused()) {
            return;
        }
        Vec3 cam = mc.gameRenderer.getMainCamera().position();
        RandomSource random = mc.level.getRandom();
        double seconds = ClientStormManager.clientTicks() / 20.0;
        if (StormsConfig.SERVER.lightning.get()) {
            for (StormState s : ClientStormManager.storms()) {
                if (!s.thundery() || s.intensity < 0.35 || s.isBlizzard() || s.isSandstorm()) {
                    continue;
                }
                double d = Math.hypot(s.x - cam.x, s.z - cam.z) - s.radius;
                if (d > RANGE) {
                    continue;
                }
                double rate = 0.045 * s.intensity * s.intensity * (s.isRainstorm() ? 0.5 : 1.0);
                if (random.nextDouble() < rate) {
                    startInCloud(s, seconds, random, cam);
                }
            }
        }
        Iterator<Thunder> it = THUNDER.iterator();
        while (it.hasNext()) {
            Thunder t = it.next();
            if (t.at <= seconds) {
                mc.getSoundManager().play(new SimpleSoundInstance(SoundEvents.LIGHTNING_BOLT_THUNDER.location(), SoundSource.WEATHER, t.volume,
                    t.pitch, random, false, 0, SoundInstance.Attenuation.NONE, t.x, t.y, t.z, false));
                it.remove();
            }
        }
    }

    private static void startInCloud(StormState s, double seconds, RandomSource random, Vec3 cam) {
        double[] p = new double[2];
        double scale = s.radius / 220.0;
        if (s.isHurricane()) {
            double ang = random.nextDouble() * Math.PI * 2.0;
            double r = s.radius * Math.sqrt(random.nextDouble());
            p[0] = s.x + Math.cos(ang) * r;
            p[1] = s.z + Math.sin(ang) * r;
        } else {
            s.stormPoint((40.0 + random.nextGaussian() * 80.0) * scale, (30.0 + random.nextGaussian() * 80.0) * scale, p);
        }
        Flash f = new Flash();
        f.x = p[0];
        f.z = p[1];
        f.y = s.cloudBaseY + 6.0 + random.nextDouble() * 70.0;
        f.radius = 90.0 + random.nextDouble() * 80.0;
        f.strength = (float) (0.6 + 0.6 * random.nextDouble());
        f.seed = random.nextLong();
        f.start = seconds;
        f.length = 0.25 + random.nextDouble() * 0.55;
        if (random.nextDouble() < 0.35) {
            // A crawler, running along just under the cloud base.
            f.y = s.cloudBaseY - 1.5;
            f.crawler = BoltShape.crawler(f.seed, 70.0 + random.nextDouble() * 170.0);
            double yaw = random.nextDouble() * Math.PI * 2.0;
            f.crawlerCos = Math.cos(yaw);
            f.crawlerSin = Math.sin(yaw);
            f.strength *= 1.2F;
        }
        FLASHES.add(f);
        double d = Math.sqrt((f.x - cam.x) * (f.x - cam.x) + (f.y - cam.y) * (f.y - cam.y) + (f.z - cam.z) * (f.z - cam.z));
        float volume = (float) Noise.clamp(1.1 - d / 700.0, 0.08, 0.8) * (f.crawler != null ? 1.0F : 0.6F);
        THUNDER.add(new Thunder(seconds + d / SOUND_SPEED, f.x, f.y, f.z, volume, (float) (0.55 + 0.3 * random.nextDouble())));
    }

    /** Once a frame: how brightly each flash is lit, and which are over. */
    public static void frame(double seconds) {
        now = seconds;
        any = false;
        Iterator<Flash> it = FLASHES.iterator();
        while (it.hasNext()) {
            Flash f = it.next();
            if (f.bolt >= 0) {
                // A stroke's light fades fast once its bolt stops reporting.
                double since = seconds - f.lastSeen;
                if (since > 0.15) {
                    f.current *= 0.5F;
                }
                if (since > 1.0) {
                    BY_BOLT.remove(f.bolt);
                    it.remove();
                    continue;
                }
            } else {
                double t = seconds - f.start;
                if (t > f.length + 0.4) {
                    it.remove();
                    continue;
                }
                f.current = flicker(f.seed, t, f.length);
            }
            any |= f.current > 0.01F;
        }
    }

    /**
     * A flash flickers: a few pulses at random moments within its length, each a sudden burst
     * that dies away in a few hundredths of a second.
     */
    static float flicker(long seed, double t, double length) {
        if (t < 0.0) {
            return 0.0F;
        }
        double sum = 0.0;
        int pulses = 2 + (int) ((seed >>> 8) & 3);
        for (int k = 0; k < pulses; k++) {
            double at = k == 0 ? 0.0 : length * 0.85 * Noise.hash(seed, k) * 0.5 + length * 0.425;
            double amp = k == 0 ? 1.0 : 0.45 + 0.4 * (Noise.hash(seed, k + 9) * 0.5 + 0.5);
            double dt = t - at;
            if (dt >= 0.0) {
                sum += amp * Math.exp(-dt / 0.07);
            }
        }
        return (float) Math.min(1.0, sum);
    }

    /** How brightly the flashes light a point in the cloud now: 0 for not at all, up to about 2. */
    public static float glowAt(double x, double y, double z) {
        if (!any) {
            return 0.0F;
        }
        float sum = 0.0F;
        for (Flash f : FLASHES) {
            if (f.current <= 0.01F) {
                continue;
            }
            double dx = x - f.x;
            double dy = (y - f.y) * 1.4;
            double dz = z - f.z;
            double d2 = (dx * dx + dy * dy + dz * dz) / (f.radius * f.radius);
            if (d2 >= 1.0) {
                continue;
            }
            double fall = 1.0 - d2;
            sum += (float) (f.strength * f.current * fall * fall);
        }
        return Math.min(2.0F, sum);
    }
}
