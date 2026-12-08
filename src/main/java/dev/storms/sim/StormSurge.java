package dev.storms.sim;

import dev.storms.physics.Noise;

/**
 * Storm surge: the dome of sea water a hurricane's wind drives ahead of it onto the coast. It is
 * highest where the wind is strongest and blowing straight onshore, which in the northern
 * hemisphere is the front right of a hurricane as it comes ashore, and grows with the square of
 * the wind: a couple of blocks for a category 1, six or seven for a category 5.
 */
public final class StormSurge {
    /** Surge in blocks per (m/s)² of onshore wind. */
    public static final double COEFFICIENT = 0.0012;
    /** How much of the surge comes ashore when the wind blows along the coast or offshore. */
    private static final double ALONGSHORE = 0.35;
    /** Inflow angle of a hurricane's surface wind toward its centre. */
    private static final double INFLOW = 0.35;

    private StormSurge() {
    }

    /**
     * Height above sea level a hurricane piles the sea up to at a point on the coast, blocks.
     * {@code seaX, seaZ} is the unit direction from that coast toward the open sea, or zeros if
     * that isn't known (then half the full surge).
     */
    public static double at(StormState s, double px, double pz, double seaX, double seaZ) {
        if (!s.isHurricane()) {
            return 0.0;
        }
        double dx = px - s.x;
        double dz = pz - s.z;
        double r = Math.hypot(dx, dz);
        if (r > s.radius * 1.1) {
            return 0.0;
        }
        // The water is a broad dome: it stays up across the eye, where the wind drops.
        double profile = r < s.eyewallRadius() ? 1.0 : s.hurricaneProfile(r);
        double wind = s.hurricaneWind() * profile;
        // Wind direction: round the eye counter-clockwise, turned in toward it, plus the storm's
        // own motion, which is why the right-hand side of a hurricane is the worst.
        double ux = r < 1e-6 ? 1.0 : dx / r;
        double uz = r < 1e-6 ? 0.0 : dz / r;
        double wx = wind * (uz - INFLOW * ux) + s.vx;
        double wz = wind * (-ux - INFLOW * uz) + s.vz;
        double speed = Math.hypot(wx, wz);
        if (speed < 1e-6) {
            return 0.0;
        }
        double onshore;
        if (seaX == 0.0 && seaZ == 0.0) {
            onshore = 0.5;
        } else {
            // Blowing toward the land: against the seaward direction.
            onshore = Noise.clamp(-(wx * seaX + wz * seaZ) / speed, 0.0, 1.0);
        }
        return COEFFICIENT * speed * speed * (ALONGSHORE + (1.0 - ALONGSHORE) * onshore);
    }
}
