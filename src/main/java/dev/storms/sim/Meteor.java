package dev.storms.sim;

import dev.storms.physics.Noise;

/**
 * A meteor, from the moment it lights up high in the sky to the dust settling over its crater.
 * It streaks in on a straight track at {@link #SPEED}, a fireball trailing fire and smoke, and
 * strikes the ground: everything that follows (the crater, the blast, the earthquake, the fire,
 * how loud and how far it's heard) is set by its size, a diameter from {@link #MIN_SIZE} to
 * {@link #MAX_SIZE} blocks. Its energy goes as the cube of its size, so each step up is felt far
 * more than the last. A big one breaks up as it comes in, and the fragments make their own
 * smaller craters around the main one.
 */
public final class Meteor {
    public static final double MIN_SIZE = 0.5;
    public static final double MAX_SIZE = 16.0;
    /** How long it's seen streaking in, ticks. */
    public static final int FALL_TICKS = 160;
    /** Blocks per tick along its track. */
    public static final double SPEED = 7.0;
    /** How long the dust and smoke hang over the crater afterwards, ticks. */
    public static final int AFTER_TICKS = 1400;

    public int id;
    public final long seed;
    /** Its diameter, blocks. */
    public final double size;
    /** Where it strikes: the ground there. */
    public final double x;
    public final double y;
    public final double z;
    /** Where its track starts, high in the sky. */
    public final double sx;
    public final double sy;
    public final double sz;
    public int age;
    /** Whether it came down in the sea. */
    public boolean ocean;
    /** Whether it's a fragment of a bigger one. */
    public boolean fragment;

    /**
     * @param bearing the way it travels, radians (0 = east, π/2 = south)
     * @param elevation how steeply it comes in, radians above the horizon
     */
    public Meteor(int id, long seed, double size, double x, double y, double z, double bearing, double elevation) {
        this.id = id;
        this.seed = seed;
        this.size = Math.max(MIN_SIZE, Math.min(MAX_SIZE, size));
        this.x = x;
        this.y = y;
        this.z = z;
        double d = SPEED * FALL_TICKS;
        this.sx = x - Math.cos(bearing) * Math.cos(elevation) * d;
        this.sy = y + Math.sin(elevation) * d;
        this.sz = z - Math.sin(bearing) * Math.cos(elevation) * d;
    }

    /** A meteor whose track is already known (on the client, from the server). */
    public Meteor(int id, long seed, double size, double x, double y, double z, double sx, double sy, double sz) {
        this.id = id;
        this.seed = seed;
        this.size = size;
        this.x = x;
        this.y = y;
        this.z = z;
        this.sx = sx;
        this.sy = sy;
        this.sz = sz;
    }

    /** Where it is at {@code t} ticks into its fall: {x, y, z}. */
    public double[] position(double t) {
        double f = Math.max(0.0, Math.min(1.0, t / FALL_TICKS));
        return new double[]{sx + (x - sx) * f, sy + (y - sy) * f, sz + (z - sz) * f};
    }

    /** The unit direction it travels in. */
    public double[] direction() {
        double dx = x - sx;
        double dy = y - sy;
        double dz = z - sz;
        double l = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return new double[]{dx / l, dy / l, dz / l};
    }

    public boolean impacted() {
        return age >= FALL_TICKS;
    }

    /** Ticks since it struck, or negative before. */
    public int sinceImpact() {
        return age - FALL_TICKS;
    }

    public boolean done() {
        return age > FALL_TICKS + AFTER_TICKS;
    }

    /** The crater's radius, to the crest of its rim: some nine to fifteen times the meteor's size. */
    public double craterRadius() {
        return 2.0 + 4.5 * Math.pow(size, 0.9);
    }

    /** How deep the crater is below the land around it. */
    public double craterDepth() {
        return 0.38 * craterRadius();
    }

    /** How high its rim is thrown up. */
    public double rimHeight() {
        return 0.5 + 0.1 * craterRadius();
    }

    /**
     * The crater's shape: the ground's change in height at a distance {@code r} from where it
     * struck, at a bearing {@code angle}. A bowl, rising to a raised rim, and the rim falling away
     * outside under the ejecta thrown out of it.
     */
    public double profile(double r, double angle) {
        double radius = craterRadius() * (1.0 + 0.07 * Noise.smooth(seed, angle * 3.0 / Math.PI));
        double q = r / radius;
        if (q < 1.0) {
            return -craterDepth() * (1.0 - q * q) + rimHeight() * q * q * q * q;
        }
        if (q < 1.7) {
            double t = (q - 1.0) / 0.7;
            return rimHeight() * (1.0 - t) * (1.0 - t);
        }
        return 0.0;
    }

    /** How far the blast knocks things flat and hurts anyone in the open. */
    public double blastRadius() {
        return 10.0 + 2.8 * craterRadius();
    }

    /** How far out its heat sets the land alight. */
    public double fireRadius() {
        return 6.0 + 2.2 * craterRadius();
    }

    /** The earthquake it sets off: magnitude 2 for a pebble, near 7 for the biggest. */
    public double magnitude() {
        return Math.max(2.0, 3.0 + 3.2 * Math.log10(size));
    }

    /** How far away the explosion is heard, blocks. */
    public double soundRange() {
        return 250.0 + 120.0 * size;
    }

    /** How big the fireball of the explosion is {@code t} ticks after it struck. */
    public double fireballRadius(double t) {
        double grow = 1.0 - Math.exp(-Math.max(0.0, t) / 5.0);
        return craterRadius() * (0.6 + 1.1 * grow);
    }

    /** 0..1 how bright the flash of the impact is {@code t} ticks after it struck. */
    public double flash(double t) {
        if (t < 0.0) {
            return 0.0;
        }
        return Math.exp(-t / (6.0 + 1.5 * size));
    }

    /** How many fragments a meteor this big breaks into as it comes in. */
    public int fragments() {
        return size < 4.0 ? 0 : 2 + (int) (size / 4.0);
    }

    /** Where fragment {@code i} lands, relative to the main strike, and how big it is: {dx, dz, size}. */
    public double[] fragment(int i) {
        double a = (Noise.hash(seed + 41, i * 3L) * 0.5 + 0.5) * Math.PI * 2.0;
        double r = craterRadius() * (1.6 + 1.4 * (Noise.hash(seed + 41, i * 3L + 1) * 0.5 + 0.5));
        double s = size * (0.07 + 0.08 * (Noise.hash(seed + 41, i * 3L + 2) * 0.5 + 0.5));
        return new double[]{Math.cos(a) * r, Math.sin(a) * r, Math.max(MIN_SIZE, s)};
    }
}
