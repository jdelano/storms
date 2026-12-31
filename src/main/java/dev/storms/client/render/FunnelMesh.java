package dev.storms.client.render;

import dev.storms.physics.Noise;
import dev.storms.sim.TornadoState;

/**
 * A tornado as the eye sees it, built as nested tubes around the vortex axis: the condensation
 * funnel (a dense core and a ragged outer layer of wisps) and, at its foot, the debris cloud.
 * The shape is the physics' own: at each height the funnel's radius is where the vortex's
 * pressure drop is enough for condensation, and the axis bends from the ground to the wall cloud
 * and writhes as the tornado ropes out. The surface detail, banded and striated cloud that turns
 * with the vortex and creeps up it, is drawn by the shader (core/funnel.fsh).
 */
final class FunnelMesh {
    /** Shell numbers, as the shader reads them. */
    static final int CORE = 0;
    static final int WISPS = 1;
    static final int DEBRIS = 2;
    /** The wall cloud: the lowered, turning collar of cloud the funnel rises into. */
    static final int WALL = 3;

    /** The visible turning is capped, as fast spinning noise just looks like shimmer. */
    private static final double MAX_SPIN = 2.6;
    private static final double TWO_PI = Math.PI * 2.0;
    private static final int MAX_RINGS = 96;

    private final double[] ringY = new double[MAX_RINGS + 1];
    private final double[] ringR = new double[MAX_RINGS + 1];
    private final double[] ringX = new double[MAX_RINGS + 1];
    private final double[] ringZ = new double[MAX_RINGS + 1];
    private final double[] ringA = new double[MAX_RINGS + 1];
    private final double[] ringV = new double[MAX_RINGS + 1];
    private final float[][] ringRgb = new float[MAX_RINGS + 1][3];
    private final double[] axis = new double[2];
    /** For the lumps in the outline: the tornado's seed, the time, and how far the shell is turned. */
    private long seed;
    private double now;
    private double turnRadians;
    private double lumpiness;

    /**
     * Adds the tornado's shells to {@code out}.
     *
     * @param camX camera position: the mesh is built relative to it
     * @param time seconds, for the turning and rising of the cloud features
     * @param lead blocks by which to move the tornado on along its track (between ticks)
     * @param debris the colour of the ground it's tearing up {r, g, b, amount}
     * @param detail 1 normally; more or fewer segments around
     */
    void build(MeshBuffer out, TornadoState t, double camX, double camY, double camZ, double time, double leadX, double leadZ,
               float[] debris, double detail) {
        double height = t.height();
        double ground = t.groundY;
        seed = t.seed;
        now = time;
        double bottom = Noise.clamp(t.vortex.funnelBottom(), 0.0, height - 2.0);
        double midR = Math.max(0.5, t.funnelRadius(ground + bottom + (height - bottom) * 0.4));
        double spin = Math.min(MAX_SPIN, t.vortex.angularVelocity(midR, height * 0.4));
        // Cyclonic: counter-clockwise seen from above, which is decreasing angle here.
        double turn = -((spin * time) % TWO_PI) / TWO_PI;
        double rise = Math.min(5.0, 0.06 * t.vortex.updraftMax);
        double drift = (rise * time) % 4096.0;

        // Rings up the funnel, closer together near the ground where the most detail is seen. It
        // reaches a little way up into the cloud base, fading out there into the wall cloud.
        int rings = (int) Noise.clamp(height / 2.5, 24, MAX_RINGS);
        double top = height + 6.0;
        boolean any = false;
        for (int i = 0; i <= rings; i++) {
            double f = (double) i / rings;
            double z = bottom + (top - bottom) * Math.pow(f, 1.15);
            double r = t.funnelRadius(ground + Math.min(z, height));
            t.axisCenter(ground + z, axis);
            ringY[i] = ground + z;
            ringR[i] = r;
            ringX[i] = axis[0] + leadX;
            ringZ[i] = axis[1] + leadZ;
            ringV[i] = z - drift;
            // Fading in at the tip and out where the wall cloud's own cloud takes over.
            double a = Noise.smoothstep(0.0, Math.min(4.0, 0.3 * height), z - bottom) * (1.0 - Noise.smoothstep(0.84, 1.0, f));
            ringA[i] = r < 0.25 ? 0.0 : a;
            any |= ringA[i] > 0.0;
            // Shadowed under the storm's base, and stained by dust near the ground.
            double frac = Noise.clamp(z / height, 0.0, 1.0);
            float shade = (float) (0.52 * (1.0 - 0.34 * frac));
            float stain = (float) ((1.0 - Noise.smoothstep(0.0, 0.12, frac)) * debris[3] * 0.5);
            float glow = LightningFlashes.glowAt(ringX[i], ringY[i], ringZ[i]);
            float lit = 1.0F + 1.6F * glow;
            ringRgb[i][0] = Noise.lerpF(shade, debris[0] * 1.3F * shade / 0.4F, stain) * lit;
            ringRgb[i][1] = Noise.lerpF(shade, debris[1] * 1.3F * shade / 0.4F, stain) * lit;
            ringRgb[i][2] = Noise.lerpF(shade * 1.04F, debris[2] * 1.3F * shade / 0.4F, stain) * lit * (1.0F + 0.15F * glow);
        }
        if (any) {
            int around = (int) Noise.clamp(40 * detail, 16, 64);
            tube(out, rings, around, 0.96, 0.0, 0.97, turn, 0.1, CORE, camX, camY, camZ);
            tube(out, rings, (int) (around * 0.8), 1.1, 1.0, 0.5, turn * 1.15 + 0.37, 0.22, WISPS, camX, camY, camZ);
        }
        debrisCloud(out, t, camX, camY, camZ, time, leadX, leadZ, debris, detail, spin);
        wallCloud(out, t, camX, camY, camZ, time, leadX, leadZ, detail, turn);
    }

    /**
     * The wall cloud: a broad, lowered collar of cloud hanging under the storm's base where the
     * funnel rises into it, lowest at the funnel, rising and breaking up outward into the base, its
     * underside lumpy, turning slowly with the vortex. The funnel's top is lost up inside it, so
     * there's no line where funnel ends and cloud begins.
     */
    private void wallCloud(MeshBuffer out, TornadoState t, double camX, double camY, double camZ, double time, double leadX, double leadZ,
                           double detail, double turn) {
        double strength = Noise.smoothstep(12.0, 40.0, t.vMax);
        if (strength <= 0.0) {
            return;
        }
        double height = t.height();
        double outer = Noise.clamp(2.6 * t.maxFunnelRadius(), 40.0, 260.0);
        double hang = Noise.clamp(0.16 * height + 0.05 * outer, 8.0, 40.0);
        double base = t.cloudBaseY + 4.0;
        double inner = Math.max(2.0, t.funnelRadius(t.groundY + height - hang * 0.7) * 0.85);
        t.axisCenter(t.groundY + height, axis);
        double cx = axis[0] + leadX;
        double cz = axis[1] + leadZ;
        double slow = turn * 0.3;
        double turnRad = slow * TWO_PI;
        int rings = 14;
        int around = (int) Noise.clamp(48 * detail, 20, 72);
        float glow = LightningFlashes.glowAt(cx, base, cz);
        float shade = 0.4F * (1.0F + 1.6F * glow);
        for (int i = 0; i < rings; i++) {
            for (int j = 0; j < around; j++) {
                for (int c = 0; c < 4; c++) {
                    int ri = i + (c >= 2 ? 1 : 0);
                    int aj = j + (c == 1 || c == 2 ? 1 : 0);
                    double rf = (double) ri / rings;
                    double u = (double) aj / around;
                    double ang = u * TWO_PI;
                    double r = inner + (outer - inner) * Math.pow(rf, 1.3);
                    // Lumps on its underside, carried round as it turns, deepest near the funnel.
                    double ta = ang + turnRad;
                    double lump = Noise.fractal2(seed + 9, Math.cos(ta) * (6.0 + r * 0.012), Math.sin(ta) * (6.0 + r * 0.012));
                    double y = base - hang * Math.pow(1.0 - rf, 1.6) * (1.0 + 0.25 * lump) - 2.0 * rf;
                    float a = (float) (strength * 0.97);
                    out.vertex(cx + Math.cos(ang) * r - camX, y - camY, cz + Math.sin(ang) * r - camZ, u + slow, rf, shade, shade,
                        shade * 1.05F, a, 0, -1, 0, WALL, r);
                }
            }
        }
    }

    /**
     * One shell of the funnel through the rings, at a multiple of their radius plus a margin, its
     * outline made lumpy by up to {@code lumps} of the radius, the lumps turning with it.
     */
    private void tube(MeshBuffer out, int rings, int around, double scale, double margin, double opacity, double turn, double lumps,
                      int part, double camX, double camY, double camZ) {
        turnRadians = turn * TWO_PI;
        lumpiness = lumps;
        for (int i = 0; i < rings; i++) {
            if (ringA[i] <= 0.0 && ringA[i + 1] <= 0.0) {
                continue;
            }
            double r0 = Math.max(0.35, ringR[i] * scale + margin);
            double r1 = Math.max(0.35, ringR[i + 1] * scale + margin);
            // The surface leans out as the funnel widens upward: its normal tilts down.
            double slope = (r1 - r0) / Math.max(0.1, ringY[i + 1] - ringY[i]);
            for (int j = 0; j < around; j++) {
                double u0 = (double) j / around;
                double u1 = (double) (j + 1) / around;
                corner(out, i, r0, u0, turn, slope, opacity, part, camX, camY, camZ);
                corner(out, i, r0, u1, turn, slope, opacity, part, camX, camY, camZ);
                corner(out, i + 1, r1, u1, turn, slope, opacity, part, camX, camY, camZ);
                corner(out, i + 1, r1, u0, turn, slope, opacity, part, camX, camY, camZ);
            }
        }
    }

    private void corner(MeshBuffer out, int i, double r, double u, double turn, double slope, double opacity, int part,
                        double camX, double camY, double camZ) {
        double ang = u * TWO_PI;
        double c = Math.cos(ang);
        double s = Math.sin(ang);
        // Lumps in the outline, carried around with the turning cloud and rising with it.
        double ta = ang + turnRadians;
        double lump = Noise.fractal2(seed, Math.cos(ta) * 1.5 + ringY[i] * 0.035, Math.sin(ta) * 1.5 + ringY[i] * 0.05 - now * 0.12);
        r *= 1.0 + lumpiness * lump;
        double len = Math.sqrt(1.0 + slope * slope);
        double nx = c / len;
        double ny = -slope / len;
        double nz = s / len;
        float light = light(nx, ny, nz);
        float[] rgb = ringRgb[i];
        out.vertex(ringX[i] + c * r - camX, ringY[i] - camY, ringZ[i] + s * r - camZ, u + turn, ringV[i],
            rgb[0] * light, rgb[1] * light, rgb[2] * light, (float) (ringA[i] * opacity), nx, ny, nz, part, r);
    }

    /**
     * Daylight under a storm comes mostly from above and from the brighter sky to one side, so
     * the funnel is lit on that side and darker on the other, never black.
     */
    private static float light(double nx, double ny, double nz) {
        double lambert = Math.max(0.0, nx * 0.52 + ny * 0.62 + nz * 0.58);
        return (float) (0.68 + 0.3 * lambert + 0.06 * ny);
    }

    /**
     * The debris cloud: dust and debris thrown up and around the foot of the vortex, wider than
     * the funnel and churning faster, thinning out as it rises. Two shells give it depth.
     */
    private void debrisCloud(MeshBuffer out, TornadoState t, double camX, double camY, double camZ, double time,
                             double leadX, double leadZ, float[] debris, double detail, double spin) {
        double strength = Noise.smoothstep(18.0, 60.0, t.vMax);
        if (strength <= 0.0) {
            return;
        }
        double top = (6.0 + 1.6 * t.coreRadius) * (0.6 + 0.4 * strength);
        double base = t.coreRadius * 1.1 + 3.0;
        int rings = 14;
        double drift = (3.5 * time) % 4096.0;
        float r = debris[0] * 1.2F;
        float g = debris[1] * 1.2F;
        float b = debris[2] * 1.2F;
        for (int i = 0; i <= rings; i++) {
            double f = (double) i / rings;
            double z = top * f;
            t.axisCenter(t.groundY + z, axis);
            ringY[i] = t.groundY + z - 0.5;
            ringX[i] = axis[0] + leadX;
            ringZ[i] = axis[1] + leadZ;
            ringR[i] = base * (0.7 + 0.85 * Math.sqrt(f));
            ringV[i] = z - drift;
            ringA[i] = strength * Noise.smoothstep(0.0, 0.08, f) * (1.0 - Noise.smoothstep(0.45, 1.0, f));
            float shade = (float) (0.95 - 0.2 * f);
            ringRgb[i][0] = r * shade;
            ringRgb[i][1] = g * shade;
            ringRgb[i][2] = b * shade;
        }
        double turn = -((Math.min(MAX_SPIN * 1.3, spin * 1.3) * time) % TWO_PI) / TWO_PI;
        int around = (int) Noise.clamp(32 * detail, 12, 48);
        tube(out, rings, around, 1.0, 0.0, 0.85, turn, 0.3, DEBRIS, camX, camY, camZ);
        tube(out, rings, around, 0.7, 0.0, 0.8, turn * 1.2 + 0.5, 0.35, DEBRIS, camX, camY, camZ);
    }
}
