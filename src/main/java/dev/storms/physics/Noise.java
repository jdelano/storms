package dev.storms.physics;

/**
 * Small deterministic noise helpers (no Minecraft dependencies) used for turbulence,
 * tornado meandering and intensity fluctuations.
 */
public final class Noise {
    private Noise() {
    }

    /** 64-bit mix (SplitMix64 finalizer). */
    public static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return z ^ (z >>> 31);
    }

    /** Hash of (seed, i) to a double in [-1, 1). */
    public static double hash(long seed, long i) {
        long h = mix(seed * 0x9E3779B97F4A7C15L + i);
        return ((h >>> 11) * 0x1.0p-53) * 2.0 - 1.0;
    }

    /**
     * Smooth 1D value noise in [-1, 1] with unit feature size, quintic interpolated
     * so its derivative is continuous (no visible "kinks" in motion).
     */
    public static double smooth(long seed, double t) {
        long i = (long) Math.floor(t);
        double f = t - i;
        double u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
        double a = hash(seed, i);
        double b = hash(seed, i + 1);
        return a + (b - a) * u;
    }

    /** Two-octave fractal version of {@link #smooth}, roughly in [-1, 1]. */
    public static double fractal(long seed, double t) {
        return (smooth(seed, t) * 0.667 + smooth(seed ^ 0x5DEECE66DL, t * 2.17 + 13.1) * 0.333);
    }

    public static double smoothstep(double edge0, double edge1, double x) {
        if (edge1 == edge0) {
            return x < edge0 ? 0.0 : 1.0;
        }
        double t = clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    public static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    public static double lerp(double t, double a, double b) {
        return a + (b - a) * t;
    }

    /** Linear blend from {@code a} (t = 0) to {@code b} (t = 1). */
    public static float lerpF(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
