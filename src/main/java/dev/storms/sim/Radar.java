package dev.storms.sim;

import dev.storms.physics.Noise;

/**
 * What a weather radar sees: precipitation reflectivity (dBZ) and Doppler radial velocity, worked
 * out from the storm model. Shared by the radar's screen, which paints these, and its block, which
 * watches for tornadoes.
 *
 * <p>Reflectivity follows the radar meteorologist's rules of thumb. Rain of rate R mm/h reflects
 * Z = 200·R^1.6 (the Marshall–Palmer relation), and dBZ = 10·log10(Z): light rain is about
 * 20 dBZ, a downpour 50. Hail is far more reflective than rain, so a hail core reads 60–75 dBZ.
 * Echoes from several sources add in Z, not in dBZ. A supercell's rotating updraft draws its rain
 * around itself into a hook, and a strong tornado lofts so much debris that it shows as a small,
 * intense "debris ball" at the hook's tip.
 *
 * <p>A Doppler radar measures only the part of the wind blowing straight toward it or away from
 * it. A tornado or mesocyclone, spinning, blows toward the radar on one side and away on the
 * other, so it shows as a "couplet" of strong inbound and outbound winds side by side.
 */
public final class Radar {
    /** The weakest echo worth drawing, dBZ. */
    public static final double MIN_DBZ = 10.0;

    private final double[] rel = new double[2];
    private double snowShare;
    private double dustShare;
    private final double[] wind = new double[3];
    private final WindField field = new WindField();

    /**
     * Reflectivity at a ground position, in dBZ; below {@link #MIN_DBZ} there is nothing to see.
     *
     * @param worldRain   0..1, how hard the world's ordinary rain falls here (0 where it doesn't)
     * @param worldThunder 0..1, how thundery the world's weather is
     * @param time        seconds, which slowly moves the ordinary rain's pattern along
     */
    public double reflectivity(Iterable<StormState> storms, double x, double z, double worldRain, double worldThunder, double time) {
        return reflectivity(storms, x, z, worldRain, worldThunder, false, time);
    }

    /**
     * Reflectivity at a ground position, as {@link #reflectivity(Iterable, double, double, double, double, double)}.
     * Afterwards {@link #snowShare()} tells how much of it is snow, and {@link #dustShare()} how
     * much is blowing dust.
     *
     * @param worldSnow whether the world's ordinary precipitation falls as snow here
     */
    public double reflectivity(Iterable<StormState> storms, double x, double z, double worldRain, double worldThunder,
                               boolean worldSnow, double time) {
        double zSum = 0.0;
        double zSnow = 0.0;
        double zDust = 0.0;
        for (StormState s : storms) {
            double dx = x - s.x;
            double dz = z - s.z;
            double reach = s.radius * 1.8;
            if (dx * dx + dz * dz > reach * reach) {
                continue;
            }
            if (s.isBlizzard()) {
                double echo = blizzardEcho(s, x, z);
                zSum += echo;
                zSnow += echo;
            } else if (s.isRainstorm() || s.isHurricane()) {
                zSum += showerEcho(s, x, z);
            } else if (s.isSandstorm()) {
                double echo = dustEcho(s, x, z);
                zSum += echo;
                zDust += echo;
            } else {
                zSum += stormEcho(s, x, z);
            }
        }
        if (worldRain > 0.0) {
            double echo = worldEcho(x, z, worldRain, worldSnow ? 0.0 : worldThunder, time);
            if (worldSnow) {
                // Snowflakes reflect less than raindrops of the same weight of water.
                echo *= 0.3;
                zSnow += echo;
            }
            zSum += echo;
        }
        snowShare = zSum <= 0.0 ? 0.0 : zSnow / zSum;
        dustShare = zSum <= 0.0 ? 0.0 : zDust / zSum;
        return zSum <= 0.0 ? Double.NEGATIVE_INFINITY : 10.0 * Math.log10(zSum);
    }

    /** 0..1 how much of the echo measured last is snow. */
    public double snowShare() {
        return snowShare;
    }

    /** 0..1 how much of the echo measured last is blowing dust. */
    public double dustShare() {
        return dustShare;
    }

    /**
     * Linear reflectivity of a blizzard. Snow returns a much weaker echo than rain: even the
     * heaviest snow is only about 35 dBZ. It comes in broad bands, with no hook or hail core.
     */
    private double blizzardEcho(StormState s, double x, double z) {
        s.relative(x, z, rel);
        double n = Noise.fractal2(s.seed + 5, rel[0] / 60.0, rel[1] / 60.0);
        double snow = s.rainAt(x, z) * (1.0 + 0.35 * n);
        double total = 0.0;
        if (snow > 0.01) {
            total += dbzToZ(12.0 + 23.0 * Math.min(snow, 1.2));
        }
        double cover = s.coverageAt(x, z) * (1.0 + 0.4 * n);
        if (cover > 0.12) {
            total += dbzToZ(5.0 + 10.0 * Math.min(cover, 1.0));
        }
        return total;
    }

    /**
     * Linear reflectivity of a sand storm. Dust and sand grains are tiny and few beside raindrops,
     * so even a thick haboob returns a weak echo, 10 to about 25 dBZ, but its wall shows clearly:
     * a long arc, sharp along its leading edge, fading away behind.
     */
    private double dustEcho(StormState s, double x, double z) {
        double dust = s.dustAt(x, z);
        if (dust < 0.06) {
            return 0.0;
        }
        double n = Noise.fractal2(s.seed + 9, x / 40.0, z / 40.0);
        double dbz = 9.0 + 15.0 * Math.min(1.0, dust) + 2.5 * n;
        return dbzToZ(dbz) * Noise.smoothstep(0.06, 0.2, dust);
    }

    /**
     * A rain storm's or a hurricane's echo: its rain, ragged at the edges, with the faint echo of its
     * deck around it. A hurricane's shows its eye as a hole ringed by the eyewall, and its rain bands
     * spiralling in.
     */
    private double showerEcho(StormState s, double x, double z) {
        double n = Noise.fractal2(s.seed, x / 34.0, z / 34.0);
        double rain = s.rainAt(x, z) * (1.0 + 0.4 * n);
        double total = 0.0;
        if (rain > 0.004) {
            double rate = 60.0 * Math.pow(Math.min(rain, 1.4), 2.0);
            total += 200.0 * Math.pow(rate, 1.6);
        }
        double cover = s.coverageAt(x, z) * (1.0 + 0.5 * n);
        if (cover > 0.12) {
            total += dbzToZ(6.0 + 12.0 * Math.min(cover, 1.0));
        }
        return total;
    }

    /** Linear reflectivity Z (mm⁶/m³) of a supercell at a ground position. */
    private double stormEcho(StormState s, double x, double z) {
        double sc = s.radius / 220.0;
        s.relative(x, z, rel);
        double f = rel[0] / sc;
        double l = rel[1] / sc;
        // Ragged, cellular texture that travels with the storm.
        double n = Noise.fractal2(s.seed, f / 34.0, l / 34.0);
        // Warm, moist air streams in ahead and to the right of the updraft: no rain falls there, so
        // the echo ends in a sharp edge with a notch cut into it, the "inflow notch".
        double notch = 1.0 - 0.92 * blob(f, l, 35.0, -105.0, 70.0, 85.0);
        // Under the updraft itself the rain hasn't formed yet: a weak-echo hole the hook wraps around.
        double updraft = 1.0 - 0.8 * blob(f, l, 0.0, -10.0, 40.0, 40.0);
        double rain = Math.max(s.rainAt(x, z) * notch * updraft, hook(s, f, l)) * (1.0 + 0.5 * n);
        double total = 0.0;
        if (rain > 0.004) {
            double rate = 60.0 * Math.pow(Math.min(rain, 1.4), 2.0);
            total += 200.0 * Math.pow(rate, 1.6);
        }
        // The cloud base and anvil return a faint echo of their own: small drops and snow aloft.
        double cover = s.coverageAt(x, z) * notch * (1.0 + 0.5 * n);
        if (cover > 0.12) {
            total += dbzToZ(6.0 + 14.0 * Math.min(cover, 1.0));
        }
        double hail = s.hailAt(x, z) * (1.0 + 0.3 * n);
        if (hail > 0.04) {
            total += dbzToZ(50.0 + 24.0 * Math.min(hail, 1.0)) * Noise.smoothstep(0.04, 0.2, hail);
        }
        TornadoState t = s.tornado;
        if (t != null) {
            double lofted = Noise.smoothstep(40.0, 80.0, t.vMax);
            if (lofted > 0.0) {
                double r = Math.hypot(x - t.x, z - t.z) / (0.8 * t.coreRadius + 4.0);
                if (r < 3.0) {
                    total += dbzToZ(52.0 + 18.0 * lofted) * lofted * Math.exp(-r * r);
                }
            }
        }
        return total;
    }

    /**
     * Rain drawn around the back of a mature storm's updraft into a hook, 0..1. In storm-relative
     * coordinates, scaled to a storm of radius 220, it curls from the forward core's back edge
     * around the rear and right of the updraft, spiralling inward toward where tornadoes form.
     */
    private static double hook(StormState s, double f, double l) {
        double strength;
        if (s.tornado != null) {
            strength = 1.0;
        } else if (s.phase == StormPhase.MATURE) {
            strength = 0.6;
        } else {
            return 0.0;
        }
        strength *= Noise.clamp(s.intensity * 1.4, 0.0, 1.0);
        // Angle around the updraft: 0 ahead, a quarter turn to the left, a half turn behind.
        double a = Math.atan2(l, f);
        double turn = (a < 0 ? a + 2.0 * Math.PI : a) - Math.toRadians(110.0);
        if (turn < 0.0 || turn > Math.toRadians(170.0)) {
            return 0.0;
        }
        double along = turn / Math.toRadians(170.0);
        double spiral = 78.0 - 40.0 * along;
        double width = 15.0 - 6.0 * along;
        double off = (Math.sqrt(f * f + l * l) - spiral) / width;
        double taper = 1.0 - Noise.smoothstep(0.65, 1.0, along);
        return strength * (0.55 - 0.15 * along) * taper * Math.exp(-off * off);
    }

    /** Linear reflectivity of the world's ordinary rain: broad, patchy, with thunderstorm cells when it's thundering. */
    private static double worldEcho(double x, double z, double rain, double thunder, double time) {
        double drift = time * 0.4;
        double n = Noise.fractal2(0x5EED_0001L, (x + drift) / 170.0, (z - drift * 0.6) / 170.0);
        double dbz = 14.0 + 20.0 * Noise.clamp(0.45 + 0.75 * n, 0.0, 1.0);
        if (thunder > 0.0) {
            double cells = Noise.fractal2(0x5EED_0002L, (x + drift * 1.5) / 55.0, (z - drift) / 55.0);
            dbz += 24.0 * thunder * Noise.smoothstep(0.25, 0.75, cells);
        }
        return dbzToZ(dbz) * Noise.clamp(rain, 0.0, 1.0) * Noise.smoothstep(-0.55, -0.3, n);
    }

    private static double blob(double f, double l, double cf, double cl, double rf, double rl) {
        double a = (f - cf) / rf;
        double b = (l - cl) / rl;
        return Math.exp(-(a * a + b * b));
    }

    private static double dbzToZ(double dbz) {
        return Math.pow(10.0, dbz / 10.0);
    }

    /**
     * Doppler radial velocity at a ground position, m/s: positive blowing away from the radar at
     * ({@code rx}, {@code rz}), negative toward it. The storms' own winds are measured, without the
     * general drift of the air they move with, as meteorologists do to make rotation stand out
     * ("storm-relative velocity").
     */
    public double radialVelocity(Iterable<StormState> storms, double rx, double rz, double x, double z) {
        double dx = x - rx;
        double dz = z - rz;
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d < 1e-6) {
            return 0.0;
        }
        // Sample low down, where tornadoes and the storm's inflow are strongest.
        double y = Double.NaN;
        double best = Double.MAX_VALUE;
        for (StormState s : storms) {
            double sd = Math.hypot(x - s.x, z - s.z);
            if (sd < best) {
                best = sd;
                y = s.tornado != null ? s.tornado.groundY + 12.0 : s.cloudBaseY - 60.0;
            }
        }
        if (Double.isNaN(y)) {
            return 0.0;
        }
        field.sample(storms, x, y, z, wind);
        return (wind[0] * dx + wind[2] * dz) / d;
    }

    /** The tornado nearest a position, or {@code null} if there is none. */
    public static TornadoState nearestTornado(Iterable<StormState> storms, double x, double z) {
        TornadoState best = null;
        double bestD = Double.MAX_VALUE;
        for (StormState s : storms) {
            TornadoState t = s.tornado;
            if (t != null) {
                double d = Math.hypot(t.x - x, t.z - z);
                if (d < bestD) {
                    bestD = d;
                    best = t;
                }
            }
        }
        return best;
    }

    /**
     * Redstone signal strength for a tornado {@code distance} blocks away: 0 beyond
     * {@code range}, rising to 15 as it closes in.
     */
    public static int warningSignal(double distance, double range) {
        if (!(distance <= range) || range <= 0.0) {
            return 0;
        }
        return (int) Noise.clamp(Math.ceil(15.0 * (1.0 - distance / range)), 1.0, 15.0);
    }

    /**
     * When a storm, keeping its present course and speed, passes closest to a point.
     *
     * @param out receives {seconds from now (0 if it is already moving away), distance then}
     */
    public static void closestApproach(StormState s, double x, double z, double[] out) {
        double px = s.x - x;
        double pz = s.z - z;
        double v2 = s.vx * s.vx + s.vz * s.vz;
        double t = v2 < 1e-9 ? 0.0 : Math.max(0.0, -(px * s.vx + pz * s.vz) / v2);
        out[0] = t;
        out[1] = Math.hypot(px + s.vx * t, pz + s.vz * t);
    }

    /** NWS-style reflectivity colour (ARGB) for a dBZ value, in 5 dBZ steps; 0 below {@link #MIN_DBZ}. */
    public static int reflectivityColor(double dbz) {
        if (!(dbz >= MIN_DBZ)) {
            return 0;
        }
        int i = (int) Math.min(REFLECTIVITY.length - 1, Math.floor((dbz - MIN_DBZ) / 5.0));
        return REFLECTIVITY[i];
    }

    /** The dBZ value each step of {@link #reflectivityColor} starts at. */
    public static double reflectivityStep(int i) {
        return MIN_DBZ + 5.0 * i;
    }

    public static int reflectivitySteps() {
        return REFLECTIVITY.length;
    }

    private static final int[] REFLECTIVITY = {
        0xFF019FF4, // 10 light: drizzle, cloud
        0xFF0300F4, // 15
        0xFF02FD02, // 20 light rain
        0xFF01C501, // 25
        0xFF008E00, // 30 moderate rain
        0xFFFDF802, // 35
        0xFFE5BC00, // 40 heavy rain
        0xFFFD9500, // 45
        0xFFFD0000, // 50 downpour
        0xFFD40000, // 55
        0xFFBC0000, // 60 hail
        0xFFF800FD, // 65
        0xFF9854C6, // 70 large hail
        0xFFFDFDFD, // 75 giant hail, debris
    };

    /** Reflectivity colour (ARGB) for snow, in 5 dBZ steps from pale to deep blue; 0 below {@link #MIN_DBZ}. */
    public static int snowColor(double dbz) {
        if (!(dbz >= MIN_DBZ)) {
            return 0;
        }
        int i = (int) Math.min(SNOW.length - 1, Math.floor((dbz - MIN_DBZ) / 5.0));
        return SNOW[i];
    }

    public static int snowSteps() {
        return SNOW.length;
    }

    private static final int[] SNOW = {
        0xFFC8E4FA, // 10 flurries
        0xFF9CCAF2, // 15 light snow
        0xFF6FA9E8, // 20
        0xFF4787DA, // 25 moderate snow
        0xFF2A63C6, // 30 heavy snow
        0xFF1A40A0, // 35 blizzard
        0xFFE6D2FF, // 40 heaviest bands
    };

    /** Reflectivity colour (ARGB) for blowing dust, in 5 dBZ steps from pale sand to deep brown; 0 below {@link #MIN_DBZ}. */
    public static int dustColor(double dbz) {
        if (!(dbz >= MIN_DBZ)) {
            return 0;
        }
        int i = (int) Math.min(DUST.length - 1, Math.floor((dbz - MIN_DBZ) / 5.0));
        return DUST[i];
    }

    public static int dustSteps() {
        return DUST.length;
    }

    private static final int[] DUST = {
        0xFFE8D7A8, // 10 haze
        0xFFD9B878, // 15 blowing dust
        0xFFC6934A, // 20 thick dust
        0xFFA86A2C, // 25 the wall of a haboob
        0xFF7E4519, // 30
    };

    /** Velocity colour (ARGB): greens blowing toward the radar, reds away, grey for calm. */
    public static int velocityColor(double v) {
        double a = Math.abs(v);
        int i = a < 3 ? 0 : a < 10 ? 1 : a < 18 ? 2 : a < 26 ? 3 : a < 40 ? 4 : 5;
        return v < 0 ? INBOUND[i] : OUTBOUND[i];
    }

    /** The speed (m/s) each step of {@link #velocityColor} starts at. */
    public static final double[] VELOCITY_STEPS = {0, 3, 10, 18, 26, 40};

    private static final int[] INBOUND = {0xFF6E7A6E, 0xFF3B703B, 0xFF0F9A0F, 0xFF00CC00, 0xFF00FF2A, 0xFF9DFFD0};
    private static final int[] OUTBOUND = {0xFF7A6E6E, 0xFF7A3434, 0xFFA30E0E, 0xFFD80000, 0xFFFF1F1F, 0xFFFF9DD6};
}
