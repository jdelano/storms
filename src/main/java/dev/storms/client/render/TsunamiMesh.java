package dev.storms.client.render;

import dev.storms.client.ClientQuakes;
import dev.storms.physics.Noise;
import dev.storms.sim.Tsunami;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * A tsunami's front as a wave: a long band of water around its source, as wide as can be seen
 * from the camera. In cross-section it rises from the swollen sea behind it to a crest that
 * curls over and pitches forward, its face falling steeply to a churning foot of white water,
 * with a sheet of foam racing out ahead of it and spray torn off the crest. It runs on up over
 * low land, lower the further it goes, and stops where something higher stands in its way,
 * where it throws a curtain of spray up the obstacle. The water and foam are drawn by the shader
 * (core/wave.fsh); the real flood water near the shore is the server's.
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

    /** Heights along the front, worked out once a tick (they march over the land). */
    private static final class Samples {
        long tick = Long.MIN_VALUE;
        double front;
        double bearing;
        double arc;
        int n;
        final double[] height = new double[MAX_SAMPLES + 1];
        final double[] base = new double[MAX_SAMPLES + 1];
        final double[] stopAt = new double[MAX_SAMPLES + 1];
    }

    private final Map<Integer, Samples> samples = new HashMap<>();
    private final double[] stop = new double[2];

    void forget() {
        samples.clear();
    }

    void retain(java.util.Collection<Integer> ids) {
        samples.keySet().retainAll(ids);
    }

    /**
     * Adds the tsunami's front to {@code out}, relative to the camera.
     *
     * @param tick client ticks, to know when to march the land again
     * @param lead how far the front has come since the last tick, blocks
     * @param flow seconds, for the foam streaming down the face
     */
    void build(MeshBuffer out, ClientLevel level, Tsunami t, double camX, double camY, double camZ, long tick, double lead, double flow) {
        double front = t.frontDistance() + lead;
        double dCam = Math.hypot(camX - t.x, camZ - t.z);
        if (front < 8.0 || Math.abs(dCam - front) > VIEW + 60.0) {
            return;
        }
        int sea = level.getSeaLevel();
        Samples s = samples.computeIfAbsent(t.id, id -> new Samples());
        if (s.tick != tick) {
            sample(s, level, t, camX, camZ, front, sea);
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
        // Spray thrown up whatever stopped the wave.
        for (int k = 0; k <= n; k++) {
            if (s.stopAt[k] > 0.0) {
                splash(out, t, s, k, sea, camX, camY, camZ, flowCoord);
            }
        }
    }

    private void sample(Samples s, ClientLevel level, Tsunami t, double camX, double camZ, double front, int sea) {
        s.front = front;
        s.bearing = Math.atan2(camZ - t.z, camX - t.x);
        double toCamera = Math.hypot(camX - t.x, camZ - t.z);
        double drawn = (net.minecraft.client.Minecraft.getInstance().options.getEffectiveRenderDistance() - 1) * 16.0;
        s.arc = Math.min(Math.PI, VIEW / front);
        int n = (int) Noise.clamp(2.0 * s.arc * front / SPACING, 2, MAX_SAMPLES);
        s.n = n;
        for (int k = 0; k <= n; k++) {
            double ang = s.bearing - s.arc + 2.0 * s.arc * k / n;
            double cos = Math.cos(ang);
            double sin = Math.sin(ang);
            s.stopAt[k] = 0.0;
            int surface = ClientQuakes.surfaceAt(level, t.x + cos * front, t.z + sin * front);
            double bottom = dev.storms.world.Seabed.floor(level, (int) Math.floor(t.x + cos * front), (int) Math.floor(t.z + sin * front));
            // Only the wave still on its way in, out over the open sea: what reaches the coast
            // round the player is the simulated water, and a band running on over the land would
            // run through hills and trees as if they weren't there.
            // And only where the world is drawn: beyond it, it would hang against the sky.
            double far = Math.hypot(t.x + cos * front - camX, t.z + sin * front - camZ);
            if (!Double.isNaN(bottom) && bottom > sea - 3 || front > toCamera - 24.0 || Double.isNaN(bottom) || far > drawn) {
                s.height[k] = 0.0;
                s.base[k] = sea;
                continue;
            }
            double h = ClientQuakes.reach(level, t, cos, sin, front, sea, stop);
            if (Double.isNaN(h)) {
                s.height[k] = 0.0;
                s.base[k] = sea;
                continue;
            }
            double base = surface > sea ? surface : sea;
            s.base[k] = base;
            // The ends of the band fade away, rather than stopping square, and the crest rises
            // and falls along the front: sets of higher peaks drifting along it.
            double edge = Math.min(k, n - k) / (double) n;
            double fade = Noise.smoothstep(0.0, 0.12, edge);
            double along = ang * front;
            double peaks = 1.0 + 0.2 * Noise.fractal(t.seed, along / 45.0 + t.age * 0.004) + 0.07 * Noise.smooth(t.seed ^ 77L, along / 9.0);
            s.height[k] = sea + h - base < 0.8 ? 0.0 : h * (0.4 + 0.6 * fade) * peaks;
            // Where the coast's water is worked out as it really moves, that's drawn instead.
            dev.storms.sim.CoastWater coast = dev.storms.client.ClientCoast.coast();
            if (coast != null && coast.water.contains(t.x + cos * front, t.z + sin * front)) {
                s.height[k] = 0.0;
                s.stopAt[k] = 0.0;
            }
        }
    }

    private void corner(MeshBuffer out, Tsunami t, Samples s, int k, int j, double front, int sea,
                        double camX, double camY, double camZ, double flowCoord) {
        double ang = s.bearing - s.arc + 2.0 * s.arc * k / s.n;
        double cos = Math.cos(ang);
        double sin = Math.sin(ang);
        double h = s.height[k];
        double base = s.base[k];
        // From its foot (on the sea, or on the ground over land) to its crest.
        double wave = Math.max(0.5, sea + h - base);
        double[] p = PROFILE[j];
        double up = base + p[1] * wave;
        double along = front + p[0] * wave;
        double x = t.x + cos * along;
        double z = t.z + sin * along;
        // The surface's outward normal in the cross-section, from the neighbouring points.
        double[] a = PROFILE[Math.max(0, j - 1)];
        double[] b = PROFILE[Math.min(PROFILE.length - 1, j + 1)];
        double ts = b[0] - a[0];
        double ty = b[1] - a[1];
        double tl = Math.sqrt(ts * ts + ty * ty);
        double ns = -ty / tl;
        double ny = ts / tl;
        double nx = cos * ns;
        double nz = sin * ns;
        double alpha = h <= 0.0 ? 0.0 : (j == 0 ? 0.0 : 0.95);
        float light = (float) (0.72 + 0.28 * Math.max(0.0, ny));
        out.vertex(x - camX, up - camY, z - camZ, (ang * front) % 4096.0, p[2], light, light, light, (float) alpha,
            nx, ny, nz, BODY, flowCoord);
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
                double ang = s.bearing - s.arc + 2.0 * s.arc * kk / s.n;
                double cos = Math.cos(ang);
                double sin = Math.sin(ang);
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
                    // From the foot, out over the water or the ground ahead.
                    along = front + (outer ? 0.7 + 2.2 : 0.7) * scale;
                    up = base + 0.12;
                    alpha = h <= 0.0 ? 0.0F : (outer ? 0.0F : 0.85F);
                    part = FOAM;
                    v = outer ? 1.0 : 0.0;
                }
                out.vertex(t.x + cos * along - camX, up - camY, t.z + sin * along - camZ, (ang * front) % 4096.0, v,
                    0.95F, 0.95F, 0.95F, alpha, 0.0, 1.0, 0.0, part, flowCoord);
            }
        }
    }

    /** A curtain of spray where the wave slams into what stopped it, rising and falling back. */
    private void splash(MeshBuffer out, Tsunami t, Samples s, int k, int sea, double camX, double camY, double camZ, double flowCoord) {
        int k2 = Math.min(s.n, k + 1);
        if (s.stopAt[k2] <= 0.0) {
            return;
        }
        for (int c = 0; c < 4; c++) {
            int kk = c == 1 || c == 2 ? k2 : k;
            boolean topEdge = c >= 2;
            double ang = s.bearing - s.arc + 2.0 * s.arc * kk / s.n;
            double h = Math.max(1.5, s.base[kk]);
            double along = s.stopAt[kk] - 1.5;
            double up = sea + (topEdge ? 1.6 * h + 2.0 : 0.0);
            out.vertex(t.x + Math.cos(ang) * along - camX, up - camY, t.z + Math.sin(ang) * along - camZ, (ang * s.front) % 4096.0,
                topEdge ? 1.0 : 0.0, 0.95F, 0.95F, 0.95F, topEdge ? 0.0F : 0.8F, -Math.cos(ang), 0.0, -Math.sin(ang), SPRAY, flowCoord);
        }
    }
}
