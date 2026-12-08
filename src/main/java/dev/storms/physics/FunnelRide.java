package dev.storms.physics;

/**
 * What happens to a body caught in a tornado's core: the updraft carries it up the funnel,
 * circling the axis, and near the top of the funnel the outflow throws it out sideways.
 *
 * <p>The plain drag model ({@link Aerodynamics}) can't do this on its own. In a real tornado the
 * tangential wind far outstrips the updraft, so drag alone whirls a body round at the wind's
 * speed until it is centrifuged out of the side of the vortex, and a body as heavy as a person
 * hardly rises at all. What lifts things in a real tornado is the corner flow: the inflow near the
 * ground converges into the core and turns upward, sweeping whatever it carries up with it, and
 * the vortex's low pressure holds it in. That is modelled here as a target motion, a climb up a
 * slow helix round the axis, which a body in the core is steered into.
 *
 * <p>Units: metres (blocks) and m/s.
 */
public final class FunnelRide {
    /** Beyond this many core radii from the axis the core lets go. */
    public static final double REACH = 2.2;
    /** Within this many core radii the core holds a body fully. */
    public static final double HOLD = 1.0;
    /** Radius, in core radii, of the helix a body climbs. */
    public static final double ORBIT = 0.5;
    /** Height, as a fraction of the way from the ground to the cloud base, at which a body is thrown out. */
    public static final double EJECT_AT = 0.85;
    /** Outward speed (m/s) at which the top of the funnel throws a body. */
    public static final double EJECT_SPEED = 24.0;
    /** Upward speed (m/s) a body leaves the top of the funnel with. */
    public static final double EJECT_RISE = 6.0;
    /** Fastest the climb circles the axis, m/s. */
    public static final double MAX_SPIN = 18.0;

    private FunnelRide() {
    }

    /**
     * How firmly the core holds a body (0 to 1) at {@code r} metres from the axis. Weak tornadoes
     * (EF0, and the forming and dying stages) can't lift anything as heavy as a person.
     */
    public static double grip(Vortex v, double r) {
        double x = r / Math.max(0.5, v.coreRadius);
        double inside = 1.0 - Noise.smoothstep(HOLD, REACH, x);
        return inside * Noise.smoothstep(32.0, 50.0, v.vMax);
    }

    /** How fast a body climbs the funnel, m/s: a third of the core updraft. */
    public static double climbRate(Vortex v) {
        return Noise.clamp(0.32 * v.updraftMax, 8.0, 22.0);
    }

    /**
     * The motion (m/s, vortex-relative) a body at offset {@code (dx, dz)} from the axis is steered
     * into: it closes on the helix's radius, circles the axis cyclonically like the wind, and
     * climbs.
     *
     * @param out receives {x, y, z}
     */
    public static void rideVelocity(Vortex v, double dx, double dz, double[] out) {
        double r = Math.sqrt(dx * dx + dz * dz);
        double ux = r > 1e-6 ? dx / r : 1.0;
        double uz = r > 1e-6 ? dz / r : 0.0;
        double orbit = ORBIT * v.coreRadius;
        double spin = Math.min(MAX_SPIN, 0.3 * v.vMax) * Math.min(1.0, r / Math.max(1.0, orbit));
        double inward = Noise.clamp(-1.5 * (r - orbit), -14.0, 14.0);
        out[0] = spin * uz + inward * ux;
        out[1] = climbRate(v);
        out[2] = -spin * ux + inward * uz;
    }

    /**
     * The motion (m/s, vortex-relative) a body is thrown out of the top of the funnel with:
     * outward, still circling, and rising a little.
     *
     * @param out receives {x, y, z}
     */
    public static void ejectVelocity(Vortex v, double dx, double dz, double[] out) {
        double r = Math.sqrt(dx * dx + dz * dz);
        double ux = r > 1e-6 ? dx / r : 1.0;
        double uz = r > 1e-6 ? dz / r : 0.0;
        double spin = Math.min(MAX_SPIN, 0.3 * v.vMax);
        out[0] = spin * uz + EJECT_SPEED * ux;
        out[1] = EJECT_RISE;
        out[2] = -spin * ux + EJECT_SPEED * uz;
    }

    /** Whether a body {@code z} metres above the ground has reached the top of a funnel {@code height} metres tall. */
    public static boolean atTop(double z, double height) {
        return z >= EJECT_AT * height;
    }
}
