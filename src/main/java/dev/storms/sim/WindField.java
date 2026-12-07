package dev.storms.sim;

import dev.storms.physics.Noise;

/**
 * Ground-relative wind (m/s) at any point, summed over all storms in a dimension.
 *
 * <p>Each tornado contributes its vortex-relative wind (evaluated around the tilted axis at the
 * sample height) plus its translation velocity. Translation is added only inside the vortex,
 * because the circulation moves with the tornado but the surrounding air does not. The result is
 * the classic asymmetry: winds on the right flank (relative to motion) are stronger by the
 * translation speed.
 */
public final class WindField {
    private final double[] tmp = new double[3];
    private final double[] axis = new double[2];

    /**
     * @param out receives the wind {x, y, z} in m/s
     * @return the horizontal distance to the nearest tornado axis (or +∞)
     */
    public double sample(Iterable<StormState> storms, double x, double y, double z, double[] out) {
        out[0] = 0;
        out[1] = 0;
        out[2] = 0;
        double nearest = Double.POSITIVE_INFINITY;
        for (StormState storm : storms) {
            double sdx = x - storm.x;
            double sdz = z - storm.z;
            double reach = storm.radius * 1.6 + 400.0;
            if (sdx * sdx + sdz * sdz > reach * reach) {
                continue;
            }
            storm.stormWind(x, y, z, tmp);
            out[0] += tmp[0];
            out[1] += tmp[1];
            out[2] += tmp[2];

            TornadoState t = storm.tornado;
            if (t == null) {
                continue;
            }
            t.axisCenter(y, axis);
            double dx = x - axis[0];
            double dz = z - axis[1];
            double r = Math.sqrt(dx * dx + dz * dz);
            nearest = Math.min(nearest, r);
            double influence = t.influenceRadius();
            if (r > influence) {
                continue;
            }
            t.vortex.wind(dx, dz, y - t.groundY, tmp);
            // Fade the whole vortex contribution smoothly to zero at the edge of its influence.
            double edge = 1.0 - Noise.smoothstep(influence * 0.7, influence, r);
            double rc4 = r / (4.0 * t.coreRadius);
            double carry = edge / (1.0 + rc4 * rc4 * rc4 * rc4);
            out[0] += tmp[0] * edge + t.vx * carry;
            out[1] += tmp[1] * edge;
            out[2] += tmp[2] * edge + t.vz * carry;
        }
        return nearest;
    }

    /**
     * Adds time-correlated turbulent gusts. Real tornado flow is violently turbulent: gust
     * intensity is about 20–30% of the mean wind, with eddies on the order of a second.
     *
     * @param seed per-body seed so that different objects tumble independently
     * @param time seconds
     */
    public static void addTurbulence(long seed, double time, double intensity, double[] wind) {
        double speed = Math.sqrt(wind[0] * wind[0] + wind[1] * wind[1] + wind[2] * wind[2]);
        if (speed < 1.0) {
            return;
        }
        double amp = speed * intensity;
        double f = 1.3;
        wind[0] += amp * Noise.fractal(seed, time * f);
        wind[1] += amp * 0.6 * Noise.fractal(seed + 0x51ED27L, time * f + 7.7);
        wind[2] += amp * Noise.fractal(seed + 0x2545F491L, time * f + 3.1);
    }
}
