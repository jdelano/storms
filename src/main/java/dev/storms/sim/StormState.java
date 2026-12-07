package dev.storms.sim;

import dev.storms.physics.Noise;
import dev.storms.physics.Vortex;
import org.jspecify.annotations.Nullable;

/**
 * State of one supercell thunderstorm and its (optional) tornado. Shared between server and client.
 *
 * <p>Geometry follows the textbook "classic supercell" seen from above, in storm-relative
 * coordinates where {@code forward} is the direction of motion and {@code left} is 90° to its left:
 * <ul>
 *   <li>The rotating updraft (mesocyclone) sits at the storm centre ({@link #x}, {@link #z}),
 *       under a rain-free base with a lowered, rotating wall cloud.</li>
 *   <li>The forward-flank downdraft holds the heavy rain and hail core, ahead and to the left.</li>
 *   <li>The rear-flank downdraft wraps rain cyclonically around the back of the mesocyclone.
 *       This is the "hook echo" where tornadoes form.</li>
 * </ul>
 */
public final class StormState {
    public int id;
    public long seed;
    /** Mesocyclone (main updraft) position. */
    public double x;
    public double z;
    /** Storm motion, m/s. */
    public double vx;
    public double vz;
    public double cloudBaseY;
    /** Radius of the storm's base/precipitation shield, blocks. */
    public double radius;
    /** 0..1 — updraft strength / maturity. Drives darkness, rain, hail and lightning. */
    public double intensity;
    /** Precipitation efficiency: <1 low-precipitation supercell, >1 high-precipitation (rain-wrapped). */
    public double precipitation = 1.0;
    public StormPhase phase = StormPhase.DEVELOPING;
    public int phaseTicks;
    public int phaseDuration = 1200;
    public int age;
    /** Ticks before the storm may produce another tornado. */
    public int tornadoCooldown;
    public int tornadoCount;
    /** Server-side counter for ticks without any player nearby. */
    public transient int unobservedTicks;

    public @Nullable TornadoState tornado;

    public double speed() {
        return Math.sqrt(vx * vx + vz * vz);
    }

    /** Unit vector of motion {x, z}; defaults to north-east if stationary. */
    public void forward(double[] out) {
        double s = speed();
        if (s < 1e-6) {
            out[0] = Math.sqrt(0.5);
            out[1] = -Math.sqrt(0.5);
        } else {
            out[0] = vx / s;
            out[1] = vz / s;
        }
    }

    /** Coordinates of a point in storm-relative axes (forward, left) → world {x, z}. */
    public void stormPoint(double forwardDist, double leftDist, double[] out) {
        double[] f = new double[2];
        forward(f);
        // left of (fx, fz) seen from above, in x-east/z-south axes, is (fz, -fx)
        out[0] = x + f[0] * forwardDist + f[1] * leftDist;
        out[1] = z + f[1] * forwardDist - f[0] * leftDist;
    }

    /** Storm-relative coordinates {forward, left} of a world point. */
    public void relative(double px, double pz, double[] out) {
        double[] f = new double[2];
        forward(f);
        double dx = px - x;
        double dz = pz - z;
        out[0] = dx * f[0] + dz * f[1];
        out[1] = dx * f[1] - dz * f[0];
    }

    private static double ellipse(double fwd, double left, double cf, double cl, double rf, double rl) {
        double a = (fwd - cf) / rf;
        double b = (left - cl) / rl;
        return Math.exp(-(a * a + b * b));
    }

    /** Rain intensity 0..1 at a ground position. */
    public double rainAt(double px, double pz) {
        double[] rel = new double[2];
        relative(px, pz, rel);
        double f = rel[0];
        double l = rel[1];
        double s = radius / 220.0;
        // Forward-flank core: broad, heavy.
        double ffd = ellipse(f, l, 95 * s, 55 * s, 150 * s, 95 * s);
        // Rear-flank downdraft rain curtain wrapping around the back of the mesocyclone.
        double rfd = 0.55 * ellipse(f, l, -45 * s, -25 * s, 70 * s, 60 * s);
        // Rain-free base under the updraft itself.
        double clear = 1.0 - 0.85 * ellipse(f, l, 0, -10 * s, 42 * s, 42 * s);
        double rain = (ffd + rfd * Math.min(1.6, precipitation)) * clear * precipitation;
        return Noise.clamp(rain * intensity, 0.0, 1.0);
    }

    /** Hail intensity 0..1: large hail falls just ahead of the updraft, along the edge of the core. */
    public double hailAt(double px, double pz) {
        double[] rel = new double[2];
        relative(px, pz, rel);
        double s = radius / 220.0;
        double hail = ellipse(rel[0], rel[1], 48 * s, 30 * s, 42 * s, 36 * s);
        return Noise.clamp(hail * intensity * intensity * 1.2, 0.0, 1.0);
    }

    /** 0..1 how much of the sky is covered by the storm's base at a position. */
    public double coverageAt(double px, double pz) {
        double[] rel = new double[2];
        relative(px, pz, rel);
        double s = radius / 220.0;
        double base = ellipse(rel[0], rel[1], 40 * s, 10 * s, radius * 0.95, radius * 0.75);
        return Noise.clamp(base * 1.4 * Math.max(0.15, intensity), 0.0, 1.0);
    }

    /** Angular velocity of the wall cloud / mesocyclone, rad/s (visible rotation). */
    public double mesoAngularVelocity() {
        return 0.035 + 0.06 * intensity;
    }

    /**
     * Storm-scale wind (m/s) near the ground: rotating inflow into the mesocyclone plus gusty
     * outflow from the rain cores. Weak compared to a tornado, but it bends rain and pushes items.
     */
    public void stormWind(double px, double py, double pz, double[] out) {
        double dx = px - x;
        double dz = pz - z;
        double r = Math.sqrt(dx * dx + dz * dz);
        out[0] = 0;
        out[1] = 0;
        out[2] = 0;
        if (r > radius * 1.6 || r < 1e-3) {
            return;
        }
        double mesoRc = 75.0;
        double vt = 13.0 * intensity * Vortex.profile(r / mesoRc);
        double inflow = 4.5 * intensity * Math.exp(-r / 160.0) * Noise.clamp(1.0 - (py - cloudBaseY + 80.0) / 80.0, 0.0, 1.0);
        double ux = dx / r;
        double uz = dz / r;
        out[0] = vt * uz - inflow * ux;
        out[2] = -vt * ux - inflow * uz;
        // Outflow gusts spreading from the rain core near the ground.
        double rain = rainAt(px, pz);
        if (rain > 0.05) {
            double[] rel = new double[2];
            relative(px, pz, rel);
            double[] f = new double[2];
            forward(f);
            double gust = 9.0 * rain * intensity;
            out[0] += f[0] * gust;
            out[2] += f[1] * gust;
        }
    }

    public StormState copy() {
        StormState s = new StormState();
        s.copyFrom(this);
        return s;
    }

    public void copyFrom(StormState o) {
        id = o.id;
        seed = o.seed;
        x = o.x;
        z = o.z;
        vx = o.vx;
        vz = o.vz;
        cloudBaseY = o.cloudBaseY;
        radius = o.radius;
        intensity = o.intensity;
        precipitation = o.precipitation;
        phase = o.phase;
        phaseTicks = o.phaseTicks;
        phaseDuration = o.phaseDuration;
        age = o.age;
        tornadoCooldown = o.tornadoCooldown;
        tornadoCount = o.tornadoCount;
        if (o.tornado == null) {
            tornado = null;
        } else {
            if (tornado == null || tornado.id != o.tornado.id) {
                tornado = new TornadoState();
            }
            tornado.copyFrom(o.tornado);
        }
    }
}
