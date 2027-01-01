package dev.storms.client.render;

import dev.storms.physics.Noise;
import dev.storms.sim.Tsunami;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * A tsunami's front as a wave, far out at sea on its way in: a long, straight band of water square
 * across the way it travels, as a tsunami from a far-off earthquake comes in (a wall, not a ring),
 * as wide as can be seen from the camera. In cross-section it rises from the swollen sea behind it
 * to a crest that curls over and pitches forward, its face falling steeply to a churning foot of
 * white water, with a sheet of foam racing out ahead of it and spray torn off the crest. It's drawn
 * only over the open sea, where the world is drawn, until it reaches the coast round the player,
 * where the simulated water takes over. The water and foam are drawn by the shader (core/wave.fsh).
 */
final class TsunamiMesh {
    /** Parts, as the shader reads them. */
    static final int BODY = 0;
    static final int SPRAY = 1;
    static final int FOAM = 2;

    /** Along the front, a sample every this many blocks. */
    private static final double SPACING = 3.0;
    private static final int MAX_SAMPLES = 260;
    private static final double VIEW = 360.0;

    /**
     * The cross-section, as {along, up} in units of the wave's height (along is forward from the
     * crest), and the shader's profile coordinate at each point: 0 at the back, 1 at the foot.
     */
    private static final double[][] PROFILE = {
        {-3.6, -0.06, 0.0},
        {-2.2, 0.32, 0.14},
        {-1.1, 0.7, 0.28},
        {-0.45, 0.95, 0.4},
        {0.0, 1.0, 0.48},
        {0.32, 0.94, 0.55},
        {0.5, 0.76, 0.61},
        {0.42, 0.56, 0.67},
        {0.36, 0.34, 0.78},
        {0.48, 0.12, 0.9},
        {0.7, 0.0, 1.0},
    };

    /**
     * Heights along the front, worked out once a tick. The front is a straight line square across
     * the way the wave travels (from its source toward the camera), as a tsunami from a far-off
     * earthquake comes in: a wall, not a ring.
     */
    private static final class Samples {
        long tick = Long.MIN_VALUE;
        double front;
        /** The way the wave travels, and square across it. */
        double ux;
        double uz;
        int n;
        final double[] height = new double[MAX_SAMPLES + 1];
        final double[] base = new double[MAX_SAMPLES + 1];
        final double[] stopAt = new double[MAX_SAMPLES + 1];
    }

    private final Map<Integer, Samples> samples = new HashMap<>();

    void forget() {
        samples.clear();
    }

    void retain(java.util.Collection<Integer> ids) {
        samples.keySet().removeIf(key -> !ids.contains(key / 8));
    }

    /**
     * Adds the tsunami's front to {@code out}, relative to the camera.
     *
     * @param tick client ticks, to know when to march the land again
     * @param lead how far the front has come since the last tick, blocks
     * @param flow seconds, for the foam streaming down the face
     */
    void build(MeshBuffer out, ClientLevel level, Tsunami t, double camX, double camY, double camZ, long tick, double lead, double flow) {
        // A band for each wave of the train, where its front is: not the train's leading edge,
        // where the sea is only drawing back, but each crest coming in behind it.
        for (int k = 0; k < Tsunami.waves(); k++) {
            buildWave(out, level, t, k, camX, camY, camZ, tick, t.crestDistance(k) + lead, flow);
        }
    }

    private void buildWave(MeshBuffer out, ClientLevel level, Tsunami t, int wave, double camX, double camY, double camZ, long tick,
                           double front, double flow) {
        double dCam = Math.hypot(camX - t.x, camZ - t.z);
        if (front < 8.0 || Math.abs(dCam - front) > VIEW + 60.0) {
            return;
        }
        int sea = level.getSeaLevel();
        Samples s = samples.computeIfAbsent(t.id * 8 + wave, id -> new Samples());
        if (s.tick != tick) {
            sample(s, level, t, camX, camZ, front, sea, Tsunami.waveShare(wave));
            s.tick = tick;
        }
        int n = s.n;
        if (n < 2) {
            return;
        }
        double flowCoord = (flow * 0.9) % 4000.0;
        // The band, one strip per pair of samples, one quad per segment of the cross-section.
        for (int k = 0; k < n; k++) {
            if (s.height[k] <= 0.0 && s.height[k + 1] <= 0.0) {
                continue;
            }
            for (int j = 0; j + 1 < PROFILE.length; j++) {
                corner(out, t, s, k, j, front, sea, camX, camY, camZ, flowCoord);
                corner(out, t, s, k + 1, j, front, sea, camX, camY, camZ, flowCoord);
                corner(out, t, s, k + 1, j + 1, front, sea, camX, camY, camZ, flowCoord);
                corner(out, t, s, k, j + 1, front, sea, camX, camY, camZ, flowCoord);
            }
            sprayAndFoam(out, t, s, k, front, sea, camX, camY, camZ, flowCoord);
        }
    }

    /** Across the front, blocks from its middle (in line with the camera), for sample k. */
    private static double lateral(Samples s, int k) {
        return -VIEW + 2.0 * VIEW * k / s.n;
    }

    private void sample(Samples s, ClientLevel level, Tsunami t, double camX, double camZ, double front, int sea, double share) {
        s.front = front;
        double toCamera = Math.max(1.0, Math.hypot(camX - t.x, camZ - t.z));
        s.ux = (camX - t.x) / toCamera;
        s.uz = (camZ - t.z) / toCamera;
        double drawn = (net.minecraft.client.Minecraft.getInstance().options.getEffectiveRenderDistance() - 1) * 16.0;
        int n = (int) Noise.clamp(2.0 * VIEW / SPACING, 2, MAX_SAMPLES);
        s.n = n;
        double h = t.heightAt(toCamera) * Tsunami.DEEP_SHARE * share;
        // As the front nears the stretch of coast worked out round the player, the whole of it
        // sinks away, evenly along its length, as the water worked out there rises to take over
        // (cut off only where it crossed in, it seemed to part and go round the player).
        double handover = 1.0;
        dev.storms.sim.CoastWater coast = dev.storms.client.ClientCoast.coast();
        if (coast != null) {
            double cx = coast.water.originX + dev.storms.sim.CoastWater.SPAN * 0.5;
            double cz = coast.water.originZ + dev.storms.sim.CoastWater.SPAN * 0.5;
            double edge = (cx - t.x) * s.ux + (cz - t.z) * s.uz - dev.storms.sim.CoastWater.SPAN * 0.5;
            // It carries on a way in, while the water worked out there rises out of its eased-off
            // edge to take over, the two fronts in the same place.
            handover = 1.0 - Noise.smoothstep(edge + 10.0, edge + 40.0, front);
        }
        for (int k = 0; k <= n; k++) {
            double lat = lateral(s, k);
            double px = t.x + s.ux * front - s.uz * lat;
            double pz = t.z + s.uz * front + s.ux * lat;
            s.stopAt[k] = 0.0;
            s.base[k] = sea;
            double bottom = dev.storms.world.Seabed.floor(level, (int) Math.floor(px), (int) Math.floor(pz));
            double far = Math.hypot(px - camX, pz - camZ);
            // Only the wave still on its way in, out over the open sea and where the world is
            // drawn: what reaches the coast round the player is the simulated water, and beyond
            // the drawn world it would hang against the sky.
            if (Double.isNaN(bottom) || bottom > sea - 3 || front > toCamera - 24.0 || far > drawn) {
                s.height[k] = 0.0;
                continue;
            }
            // The ends of the band fade away, rather than stopping square, and the crest rises
            // and falls along the front: sets of higher peaks drifting along it.
            double edge = Math.min(k, n - k) / (double) n;
            double fade = Noise.smoothstep(0.0, 0.12, edge);
            double peaks = 1.0 + 0.2 * Noise.fractal(t.seed, lat / 45.0 + t.age * 0.004) + 0.07 * Noise.smooth(t.seed ^ 77L, lat / 9.0);
            s.height[k] = h * (0.4 + 0.6 * fade) * peaks * handover;
        }
        // Where it's broken (over shallows, or past where the world is drawn), it dies away over a
        // stretch either side rather than stopping square.
        double[] kept = new double[n + 1];
        for (int k = 0; k <= n; k++) {
            kept[k] = s.height[k] > 0.0 ? 1.0 : 0.0;
        }
        int reach = 8;
        for (int k = 0; k <= n; k++) {
            if (s.height[k] <= 0.0) {
                continue;
            }
            int gap = reach + 1;
            for (int d = 1; d <= reach && gap > reach; d++) {
                if (k - d < 0 || kept[k - d] == 0.0 || k + d > n || kept[k + d] == 0.0) {
                    gap = d;
                }
            }
            if (gap <= reach) {
                s.height[k] *= Noise.smoothstep(0.0, reach, gap - 1.0);
            }
        }
    }

    private void corner(MeshBuffer out, Tsunami t, Samples s, int k, int j, double front, int sea,
                        double camX, double camY, double camZ, double flowCoord) {
        double lat = lateral(s, k);
        double h = s.height[k];
        double base = s.base[k];
        // From its foot on the sea to its crest.
        double wave = Math.max(0.5, sea + h - base);
        double[] p = PROFILE[j];
        double up = base + p[1] * wave;
        double along = front + p[0] * wave;
        double x = t.x + s.ux * along - s.uz * lat;
        double z = t.z + s.uz * along + s.ux * lat;
        // The surface's outward normal in the cross-section, from the neighbouring points.
        double[] a = PROFILE[Math.max(0, j - 1)];
        double[] b = PROFILE[Math.min(PROFILE.length - 1, j + 1)];
        double ts = b[0] - a[0];
        double ty = b[1] - a[1];
        double tl = Math.sqrt(ts * ts + ty * ty);
        double ns = -ty / tl;
        double ny = ts / tl;
        double alpha = h <= 0.0 ? 0.0 : (j == 0 ? 0.0 : 0.95);
        float light = (float) (0.72 + 0.28 * Math.max(0.0, ny));
        out.vertex(x - camX, up - camY, z - camZ, lat % 4096.0, p[2], light, light, light, (float) alpha,
            s.ux * ns, ny, s.uz * ns, BODY, flowCoord);
    }

    /** Spray torn back off the crest, and a sheet of foam racing out ahead of the foot. */
    private void sprayAndFoam(MeshBuffer out, Tsunami t, Samples s, int k, double front, int sea,
                              double camX, double camY, double camZ, double flowCoord) {
        for (int side = 0; side < 2; side++) {
            for (int c = 0; c < 4; c++) {
                int kk = k + (c == 1 || c == 2 ? 1 : 0);
                boolean outer = c >= 2;
                double h = s.height[kk];
                double base = s.base[kk];
                double scale = Math.max(0.5, sea + h - base);
                double lat = lateral(s, kk);
                double along;
                double up;
                float alpha;
                int part;
                double v;
                if (side == 0) {
                    // From the crest, up and back over the wave.
                    along = front + (outer ? -0.9 : 0.1) * scale;
                    up = base + (outer ? 1.45 : 0.98) * scale;
                    alpha = h <= 0.0 ? 0.0F : (outer ? 0.0F : 0.85F);
                    part = SPRAY;
                    v = outer ? 1.0 : 0.0;
                } else {
                    // From the foot, out over the water ahead.
                    along = front + (outer ? 0.7 + 2.2 : 0.7) * scale;
                    up = base + 0.12;
                    alpha = h <= 0.0 ? 0.0F : (outer ? 0.0F : 0.85F);
                    part = FOAM;
                    v = outer ? 1.0 : 0.0;
                }
                double x = t.x + s.ux * along - s.uz * lat;
                double z = t.z + s.uz * along + s.ux * lat;
                out.vertex(x - camX, up - camY, z - camZ, lat % 4096.0, v, 0.95F, 0.95F, 0.95F, alpha, 0.0, 1.0, 0.0, part, flowCoord);
            }
        }
    }
}
