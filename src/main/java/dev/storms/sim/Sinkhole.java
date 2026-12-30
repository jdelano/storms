package dev.storms.sim;

import dev.storms.physics.Noise;

/**
 * A sinkhole: ground undermined from below giving way. First it warns, the ground cracking and
 * rumbling over the hollow for a few seconds; then it collapses all at once into a deep, sheer
 * shaft, everything on it tumbling in; then for a while its edges go on crumbling away, the hole
 * widening, until it settles. Its walls are ragged, not a neat circle, and rubble heaps up at the
 * bottom.
 */
public final class Sinkhole {
    public enum Phase { CRACKING, COLLAPSING, CRUMBLING, SETTLED }

    public static final double MIN_RADIUS = 2.0;
    public static final double MAX_RADIUS = 20.0;
    public static final int CRACK_TICKS = 120;
    public static final int COLLAPSE_TICKS = 40;
    public static final int CRUMBLE_TICKS = 600;
    /** How long the dust hangs once it has settled. */
    public static final int SETTLE_TICKS = 300;

    public int id;
    public final long seed;
    public final double x;
    public final double z;
    /** The ground's height over it before it went. */
    public final int surfaceY;
    /** Its radius once its edges have finished crumbling. */
    public final double radius;
    public final double depth;
    public int age;
    /** Whether its bottom floods with groundwater. */
    public boolean flooded;

    public Sinkhole(int id, long seed, double x, double z, int surfaceY, double radius) {
        this.id = id;
        this.seed = seed;
        this.x = x;
        this.z = z;
        this.surfaceY = surfaceY;
        this.radius = Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, radius));
        this.depth = 6.0 + this.radius * 2.2;
    }

    public Phase phase() {
        if (age < CRACK_TICKS) {
            return Phase.CRACKING;
        }
        if (age < CRACK_TICKS + COLLAPSE_TICKS) {
            return Phase.COLLAPSING;
        }
        if (age < CRACK_TICKS + COLLAPSE_TICKS + CRUMBLE_TICKS) {
            return Phase.CRUMBLING;
        }
        return Phase.SETTLED;
    }

    public boolean done() {
        return age > CRACK_TICKS + COLLAPSE_TICKS + CRUMBLE_TICKS + SETTLE_TICKS;
    }

    /** Ticks since it collapsed, or negative before. */
    public int sinceCollapse() {
        return age - CRACK_TICKS;
    }

    /**
     * How far its edge reaches at a bearing, now: nothing while it cracks, most of the way when
     * it collapses, widening to the full ragged size as the edges crumble.
     */
    public double edge(double angle) {
        double t = sinceCollapse();
        if (t < 0) {
            return 0.0;
        }
        double ragged = 1.0 + 0.16 * Noise.smooth(seed, angle * 5.0 / Math.PI) + 0.08 * Noise.smooth(seed + 1, angle * 13.0 / Math.PI);
        double open = Math.min(1.0, t / (double) COLLAPSE_TICKS);
        double crumble = Math.min(1.0, Math.max(0.0, t - COLLAPSE_TICKS) / (double) CRUMBLE_TICKS);
        return radius * ragged * (0.75 * open + 0.25 * Math.sqrt(crumble));
    }

    /** How far the ground over it cracks while it warns: the cracks spread out across the hollow. */
    public double crackReach() {
        return radius * 1.15 * Math.min(1.0, age / (double) CRACK_TICKS);
    }

    /**
     * The depth of the hole at a distance {@code r} from its middle (0 outside its edge): sheer
     * walls, and a heap of rubble in the bottom, highest in the middle where most fell in.
     */
    public double depthAt(double r, double angle) {
        double e = edge(angle);
        if (r >= e || e <= 0.0) {
            return 0.0;
        }
        double heap = depth * 0.22 * (1.0 - r / e);
        return depth - heap;
    }
}
