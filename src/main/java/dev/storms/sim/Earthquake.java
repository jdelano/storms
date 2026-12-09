package dev.storms.sim;

import dev.storms.physics.Noise;

/**
 * An earthquake: where it struck, how big it was, and the fault that slipped. Pure state and
 * maths with no Minecraft dependencies, shared by the server (which tears the ground open and
 * shakes buildings down) and the client (which shakes the camera and rumbles).
 *
 * <p>Magnitude is on the moment magnitude scale that replaced Richter's: each whole step is about
 * 32 times the energy. Everything else follows from it the way it does for real earthquakes, with
 * a block standing in for a metre:
 * <ul>
 *   <li>The fault that slips grows about 3.2 times longer per step: a few metres for a magnitude 4,
 *       80 blocks for a 7, 800 for a 9 and 2.5 kilometres for a 10.</li>
 *   <li>From magnitude 6.5 the slip breaks the surface. At 7 that's a crack a couple of blocks wide;
 *       each step on, the chasm is nearly twice as wide and three times as deep, until at 10 the
 *       ground opens into an abyss a dozen blocks across with no bottom at all.</li>
 *   <li>Shaking is rated on the Modified Mercalli intensity scale, I to XII, and dies away with
 *       distance from the fault rather than the epicentre, so a long rupture shakes a long strip of
 *       country hard.</li>
 *   <li>The shaking lasts longer the bigger the quake (seconds for a small one, over a minute for a
 *       10), and reaches each place after the seismic waves have crossed the distance: a weak
 *       jolt as the P wave arrives, then the S wave and the strong shaking.</li>
 * </ul>
 */
public final class Earthquake {
    public static final double MIN_MAGNITUDE = 1.0;
    public static final double MAX_MAGNITUDE = 10.0;
    /** From this magnitude the fault breaks the surface. */
    public static final double RUPTURE_MAGNITUDE = 6.5;
    /** How fast the strong shaking (the S wave) travels, blocks per second. */
    public static final double S_WAVE_SPEED = 120.0;
    /** How fast the first jolt (the P wave) travels, blocks per second. */
    public static final double P_WAVE_SPEED = 210.0;
    /**
     * How fast the rupture unzips along the fault, blocks per tick each way. Real ruptures run at
     * a few kilometres a second; this is slow enough to watch the ground split open.
     */
    public static final double RUPTURE_SPEED = 3.0;
    /** The strongest intensity there is: XII, total destruction. */
    public static final double MAX_INTENSITY = 12.0;
    /** Intensity III, from which people feel an earthquake and loose sand starts to settle. */
    public static final double FELT_INTENSITY = 3.0;

    public int id;
    public long seed;
    /** Epicentre: the middle of the fault. */
    public double x;
    public double z;
    public double magnitude;
    /** Direction the fault runs, radians: along (cos, sin) in (x, z). */
    public double strike;
    /** Ticks since it struck. */
    public int age;
    /** How far the rupture has torn open each way from the epicentre so far, blocks (server only). */
    public double ruptureFront;

    public Earthquake() {
    }

    public Earthquake(int id, long seed, double x, double z, double magnitude, double strike) {
        this.id = id;
        this.seed = seed;
        this.x = x;
        this.z = z;
        this.magnitude = Noise.clamp(magnitude, MIN_MAGNITUDE, MAX_MAGNITUDE);
        this.strike = strike;
    }

    public Earthquake copy() {
        Earthquake q = new Earthquake(id, seed, x, z, magnitude, strike);
        q.age = age;
        q.ruptureFront = ruptureFront;
        return q;
    }

    // ------------------------------------------------------------------------------------------
    // Scaling with magnitude

    /** Length of the fault that slips, blocks. */
    public static double faultLength(double magnitude) {
        return Math.pow(10.0, 0.5 * magnitude - 1.6);
    }

    public double faultLength() {
        return faultLength(magnitude);
    }

    public boolean ruptures() {
        return magnitude >= RUPTURE_MAGNITUDE;
    }

    /** Half the width of the chasm at the surface in the middle of the fault, blocks (0 below 6.5). */
    public static double chasmHalfWidth(double magnitude) {
        if (magnitude < RUPTURE_MAGNITUDE) {
            return 0.0;
        }
        return Math.pow(1.85, magnitude - 7.0);
    }

    /**
     * Depth of the chasm in the middle of the fault, blocks (0 below 6.5): 6 at magnitude 7, three
     * times deeper each step to 54 at 9, then nine times deeper each step, so that from about 9.7
     * there's no bottom.
     */
    public static double chasmDepth(double magnitude) {
        if (magnitude < RUPTURE_MAGNITUDE) {
            return 0.0;
        }
        return 6.0 * Math.pow(3.0, magnitude - 7.0 + Math.max(0.0, magnitude - 9.0));
    }

    /** How long the strong shaking lasts, seconds. */
    public static double durationSeconds(double magnitude) {
        return Math.max(2.0, 4.0 * Math.pow(1.6, magnitude - 4.0));
    }

    public int durationTicks() {
        return (int) Math.round(durationSeconds(magnitude) * 20.0);
    }

    /** Intensity right by the fault. */
    public static double faultIntensity(double magnitude) {
        return 1.5 * magnitude - 1.0;
    }

    /** Modified Mercalli intensity {@code distance} blocks from the fault, 0 to 12. */
    public static double intensity(double magnitude, double distance) {
        double i = faultIntensity(magnitude) - 2.8 * Math.log10(1.0 + Math.max(0.0, distance) / 25.0);
        return Noise.clamp(i, 0.0, MAX_INTENSITY);
    }

    /**
     * Of the sand where the shaking reaches {@code intensity}, the share that settles into shaken
     * sand: about one column in sixteen where it's only just felt (III), nearly twice as much with
     * each step up, and all of it from about VII and a half.
     */
    public static double settledSandShare(double intensity) {
        if (intensity < FELT_INTENSITY) {
            return 0.0;
        }
        return Math.min(1.0, 0.06 * Math.pow(1.9, intensity - FELT_INTENSITY));
    }

    /** How many blocks down sand settles: the top block in light shaking, two from V, three from VII. */
    public static int settledSandDepth(double intensity) {
        return intensity < 5.0 ? 1 : intensity < 7.0 ? 2 : 3;
    }

    /** How far from the fault the shaking is still at least {@code intensity}, blocks. */
    public static double reach(double magnitude, double intensity) {
        double excess = faultIntensity(magnitude) - intensity;
        return excess <= 0 ? 0.0 : 25.0 * (Math.pow(10.0, excess / 2.8) - 1.0);
    }

    /** Intensity, I to XII, where the shaking is strongest from this quake, rounded down. */
    public static int roman(double intensity) {
        return (int) Math.floor(Noise.clamp(intensity, 1.0, MAX_INTENSITY));
    }

    /**
     * A magnitude from the Gutenberg–Richter law: each step up is 10^b times rarer. {@code u} is
     * uniform in [0, 1).
     */
    public static double rollMagnitude(double u, double min, double max, double b) {
        if (max <= min) {
            return min;
        }
        double span = 1.0 - Math.pow(10.0, -b * (max - min));
        return min - Math.log10(1.0 - u * span) / b;
    }

    /** Båth's law: the largest aftershock is typically 1.2 below the main shock. */
    public static double largestAftershock(double magnitude) {
        return magnitude - 1.2;
    }

    // ------------------------------------------------------------------------------------------
    // Shaking

    /** Distance from a point to the fault, blocks. */
    public double distanceToFault(double px, double pz) {
        double cs = Math.cos(strike);
        double sn = Math.sin(strike);
        double dx = px - x;
        double dz = pz - z;
        double half = 0.5 * faultLength();
        double along = Noise.clamp(dx * cs + dz * sn, -half, half);
        double fx = x + cs * along;
        double fz = z + sn * along;
        return Math.hypot(px - fx, pz - fz);
    }

    public double intensityAt(double px, double pz) {
        return intensity(magnitude, distanceToFault(px, pz));
    }

    /**
     * How strong the shaking is right now at a point, 0..1 of the strongest at that intensity:
     * nothing until the P wave arrives, a light jolt until the S wave, then the strong shaking,
     * which holds for a while and dies away.
     */
    public double envelope(double distance, double ageTicks) {
        double tP = distance / P_WAVE_SPEED * 20.0;
        double tS = distance / S_WAVE_SPEED * 20.0;
        if (ageTicks < tP) {
            return 0.0;
        }
        double pWave = 0.3 * Noise.smoothstep(tP, tP + 6.0, ageTicks);
        if (ageTicks < tS) {
            return pWave;
        }
        double u = (ageTicks - tS) / durationTicks();
        if (u >= 1.0) {
            return 0.0;
        }
        double strong = Noise.smoothstep(0.0, 0.06, u) * (u < 0.35 ? 1.0 : Math.exp(-(u - 0.35) * 4.0));
        return Math.max(pWave * (1.0 - Noise.smoothstep(0.0, 0.1, u)), strong) * (1.0 - Noise.smoothstep(0.8, 1.0, u));
    }

    /** How hard a given intensity shakes the camera and rumbles, 0..1. */
    public static double amplitude(double intensity) {
        return Math.pow(Noise.clamp((intensity - 1.5) / 9.0, 0.0, 1.0), 1.2);
    }

    /** Shaking now at a point, 0..1: {@link #amplitude} of the intensity there times the envelope. */
    public double shakingAt(double px, double pz, double ageTicks) {
        double d = distanceToFault(px, pz);
        return amplitude(intensity(magnitude, d)) * envelope(d, ageTicks);
    }

    /** Whether the shaking has passed everywhere it can be felt and the rupture has finished. */
    public boolean finished() {
        double felt = Math.min(3000.0, reach(magnitude, 2.0));
        int crossing = (int) (felt / S_WAVE_SPEED * 20.0);
        return age > durationTicks() + crossing && (!ruptures() || ruptureFront >= 0.5 * faultLength());
    }

    // ------------------------------------------------------------------------------------------
    // The chasm

    /** Sideways offset of the fault trace from a straight line, {@code along} blocks from the epicentre. */
    public double wiggle(double along) {
        double length = faultLength();
        double amplitude = Math.min(1.0 + 0.015 * length, 20.0);
        double wavelength = Math.max(48.0, 0.12 * length);
        // Measured from where the trace crosses the epicentre, so the fault runs through it.
        return amplitude * (Noise.fractal(seed ^ 0x51A7L, along / wavelength) - Noise.fractal(seed ^ 0x51A7L, 0.0));
    }

    /** The widest the chasm gets either side of the trace, for iterating over its columns. */
    public double maxHalfWidth() {
        return chasmHalfWidth(magnitude) * 1.2 + 1.0;
    }

    /** The point on the fault {@code along} blocks from the epicentre and {@code across} to its side. */
    public void tracePoint(double along, double across, double[] out) {
        double cs = Math.cos(strike);
        double sn = Math.sin(strike);
        double off = wiggle(along) + across;
        out[0] = x + cs * along - sn * off;
        out[1] = z + sn * along + cs * off;
    }

    /** Distance along the fault of the point nearest (px, pz), from the epicentre. */
    public double alongOf(double px, double pz) {
        return (px - x) * Math.cos(strike) + (pz - z) * Math.sin(strike);
    }

    /**
     * How deep the chasm cuts below the surface at a column, blocks: 0 outside it. The chasm is
     * widest and deepest at the epicentre and pinches out toward both ends of the fault; its
     * edges are ragged and its walls slope in, so it narrows with depth.
     */
    public double chasmDepthAt(double px, double pz) {
        if (!ruptures()) {
            return 0.0;
        }
        double cs = Math.cos(strike);
        double sn = Math.sin(strike);
        double dx = px - x;
        double dz = pz - z;
        double along = dx * cs + dz * sn;
        double half = 0.5 * faultLength();
        if (Math.abs(along) >= half) {
            return 0.0;
        }
        double across = -dx * sn + dz * cs - wiggle(along);
        double u = along / half;
        double taper = Math.sqrt(1.0 - u * u);
        // Each lip of the chasm is ragged on its own.
        long sideSeed = across < 0 ? seed ^ 0x1EF7L : seed ^ 0x2B16L;
        double width = chasmHalfWidth(magnitude) * (0.35 + 0.65 * Math.sqrt(taper))
            * (0.82 + 0.38 * Noise.fractal(sideSeed, along / 6.0));
        width = Math.max(width, 0.5);
        double q = Math.abs(across) / width;
        if (q >= 1.0) {
            return 0.0;
        }
        double depth = chasmDepth(magnitude) * taper * (0.9 + 0.2 * Noise.fractal(seed ^ 0xDE7L, along / 20.0));
        return Math.max(1.0, depth * Math.min(1.0, (1.0 - q) / 0.45));
    }
}
