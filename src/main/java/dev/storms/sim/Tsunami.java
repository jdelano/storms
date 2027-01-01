package dev.storms.sim;

import dev.storms.physics.Noise;

/**
 * A tsunami: a series of long waves spreading out from where the sea floor moved. Out at sea it
 * is barely noticeable; on reaching the coast the sea keeps rising, for many seconds, well above
 * the highest tide, pours inland, holds there, drains back out, and does it all again with a
 * smaller second wave.
 *
 * <p>Here the wave travels at 12 blocks a second, about how fast a real one comes ashore, and
 * spreads in a ring from its source. Its height is given where it comes ashore about
 * {@link #REFERENCE_DISTANCE} blocks from the source; further out it is lower, as the ring
 * stretches it thinner.
 */
public final class Tsunami {
    /** Blocks per tick. */
    public static final double SPEED = 0.6;
    public static final double MAX_HEIGHT = 30.0;
    public static final double REFERENCE_DISTANCE = 400.0;
    /** Height flood water loses for each block it runs inland over the land (storm surge's too). */
    public static final double INLAND_LOSS = 0.05;
    /**
     * How much better stone, brick and concrete stand up to water than to wind: wind lifts and
     * flings blocks, but water only pushes, and a heavy block sits tight.
     */
    public static final double MASONRY = 1.25;
    /** Height of the second wave, relative to the first. */
    public static final double SECOND_WAVE = 0.55;

    public int id;
    public long seed;
    /** Where it started: over the earthquake's fault, out at sea. */
    public double x;
    public double z;
    /** Height above sea level where it comes ashore, blocks. */
    public double height;
    /** Ticks since it started. */
    public int age;

    public Tsunami() {
    }

    public Tsunami(int id, long seed, double x, double z, double height) {
        this.id = id;
        this.seed = seed;
        this.x = x;
        this.z = z;
        this.height = Noise.clamp(height, 0.5, MAX_HEIGHT);
    }

    public Tsunami copy() {
        Tsunami t = new Tsunami(id, seed, x, z, height);
        t.age = age;
        return t;
    }

    /**
     * Height of the tsunami an earthquake of this magnitude sends ashore: a couple of blocks at
     * 7, a wall of water at 9 and above. Below 6.5 there isn't one.
     */
    public static double heightFor(double magnitude) {
        if (magnitude < Earthquake.RUPTURE_MAGNITUDE) {
            return 0.0;
        }
        return Noise.clamp(2.0 * Math.pow(10.0, 0.5 * (magnitude - 7.0)), 0.5, MAX_HEIGHT);
    }

    /** Seconds a wave takes to rise: quickly, so it comes in as a steep front, a wall of water. */
    public double riseSeconds() {
        return 2.0;
    }

    public double holdSeconds() {
        return 6.0 + 0.3 * height;
    }

    public double recedeSeconds() {
        return 18.0 + 0.5 * height;
    }

    /** When the second wave arrives, seconds after the first. */
    public double secondWaveSeconds() {
        return riseSeconds() + holdSeconds() + recedeSeconds() + 10.0;
    }

    /** From the first wave arriving at a place to the sea being back to normal there, ticks. */
    public int passTicks() {
        double second = riseSeconds() + 0.6 * holdSeconds() + 0.7 * recedeSeconds();
        return (int) Math.ceil((secondWaveSeconds() + second) * 20.0);
    }

    /** Height of the waves {@code distance} blocks from the source, blocks. */
    public double heightAt(double distance) {
        return height * Noise.clamp(Math.sqrt(REFERENCE_DISTANCE / Math.max(distance, 1.0)), 0.45, 1.0);
    }

    /**
     * The shape of the waves at one place, 0..1 of their height, {@code t} seconds after the first
     * arrives: it rises quickly, holds, drains away, and then comes the second wave.
     */
    public double pulse(double t) {
        if (t <= 0) {
            return 0.0;
        }
        double first = shape(t, riseSeconds(), holdSeconds(), recedeSeconds());
        double t2 = t - secondWaveSeconds();
        double second = t2 <= 0 ? 0.0
            : SECOND_WAVE * shape(t2, riseSeconds(), 0.6 * holdSeconds(), 0.7 * recedeSeconds());
        return Math.max(first, second);
    }

    private static double shape(double t, double rise, double hold, double recede) {
        if (t < rise) {
            return Noise.smoothstep(0.0, rise, t);
        }
        if (t < rise + hold) {
            return 1.0;
        }
        double u = (t - rise - hold) / recede;
        return u >= 1.0 ? 0.0 : 0.5 + 0.5 * Math.cos(Math.PI * u);
    }

    /** Which wave is at a place {@code t} seconds after the first arrived: 0, 1 for the second, or −1 for none yet. */
    public int waveAt(double t) {
        return t < 0 ? -1 : t >= secondWaveSeconds() ? 1 : 0;
    }

    /**
     * Which way the water runs at a place {@code t} seconds after the first wave arrived there: +1
     * rushing inland, −1 pouring back out to sea. It runs in hard as the wave comes ashore and
     * keeps running in, slackening, while the sea holds high; then it all pours back out.
     */
    public double current(double t) {
        if (t <= 0) {
            return 0.0;
        }
        double first = currentOf(t, riseSeconds(), holdSeconds(), recedeSeconds(), 1.0);
        double t2 = t - secondWaveSeconds();
        if (t2 <= 0) {
            return first;
        }
        double second = currentOf(t2, riseSeconds(), 0.6 * holdSeconds(), 0.7 * recedeSeconds(), Math.sqrt(SECOND_WAVE));
        return Math.abs(second) > Math.abs(first) ? second : first;
    }

    private static double currentOf(double t, double rise, double hold, double recede, double scale) {
        if (t < rise) {
            return scale;
        }
        if (t < rise + hold) {
            return scale * (1.0 - 0.6 * (t - rise) / hold);
        }
        double u = (t - rise - hold) / recede;
        return u >= 1.0 ? 0.0 : -scale * 0.8 * Math.sin(Math.PI * u);
    }

    /**
     * How fast water {@code depth} blocks deep runs over the land, blocks per tick: about √(g·depth),
     * as for a real tsunami coming ashore (3 m/s in a metre of water, 10 in ten).
     */
    public static double currentSpeed(double depth) {
        return Noise.clamp(0.16 * Math.sqrt(Math.max(depth, 0.0)), 0.0, 0.55);
    }

    /**
     * Chance a block gives way to running water {@code depth} blocks deep over it. The force grows
     * with the depth; {@code threshold} is how strong the block is, as the wind speed that tears it
     * away (see the tornado damage): leaves, plants and glass go in a block or two of water, a
     * wooden wall in two to three, a tree trunk in four, a lone stone wall in five or six. A block
     * with something solid behind it, holding it up against the water, is half as strong again.
     */
    /** The push of water {@code depth} blocks deep (or as deep, counting its current), on the scale block strengths are on. */
    public static double waterLoad(double depth) {
        return 30.0 + 6.5 * Math.max(depth, 0.0);
    }

    public static double failureChance(double depth, double threshold, boolean backed) {
        if (depth <= 0.0) {
            return 0.0;
        }
        double force = 30.0 + 6.5 * depth;
        double strength = backed ? 1.5 * threshold : threshold;
        return Noise.clamp(0.5 + (force - strength) / 10.0, 0.0, 1.0);
    }

    /**
     * Share of the waves' full height the open sea carries, before they shoal: a long wave grows
     * as the sea shallows under it (and runs up the land further still), so out at sea it's lower
     * than the height it reaches ashore.
     */
    public static final double DEEP_SHARE = 0.9;
    /** Heights of the three waves of the train, as shares of the first. */
    private static final double[] TRAIN = {1.0, 0.75, 0.5};

    /** Seconds the sea spends drawing back off the shore before the first wave comes in. */
    public double drawbackSeconds() {
        return 12.0 + 0.3 * height;
    }

    /** Seconds from one wave of the train to the next. */
    public double trainPeriod() {
        return riseSeconds() + holdSeconds() + recedeSeconds() + 4.0;
    }

    /** How many waves the train brings in. */
    public static int waves() {
        return TRAIN.length;
    }

    /** The height of wave {@code k} of the train, as a share of the first. */
    public static double waveShare(int k) {
        return k >= 0 && k < TRAIN.length ? TRAIN[k] : 0.0;
    }

    /**
     * How far from the source the front of wave {@code k} of the train has come, blocks: behind the
     * train's leading edge by the drawback and the waves before it.
     */
    public double crestDistance(int k) {
        return frontDistance() - (drawbackSeconds() + k * trainPeriod()) * 20.0 * SPEED;
    }

    /** Seconds from the sea first drawing back at a place until the last wave has drained away there. */
    public double trainSeconds() {
        return drawbackSeconds() + TRAIN.length * trainPeriod();
    }

    /**
     * The train of waves passing a place out at sea, {@code t} seconds after it first reaches it, as
     * a share of the waves' height there: the sea draws back first, as far below its level as half
     * the wave will stand above it, then three waves come in, each smaller than the last, and
     * between them the sea drains back a little below its level.
     */
    public double train(double t) {
        if (t <= 0.0) {
            return 0.0;
        }
        double draw = drawbackSeconds();
        if (t < draw) {
            return -0.5 * Math.sin(Math.PI * t / draw);
        }
        double u = t - draw;
        double period = trainPeriod();
        int k = (int) (u / period);
        if (k >= TRAIN.length) {
            return 0.0;
        }
        double v = u - k * period;
        double amp = TRAIN[k];
        double rise = riseSeconds();
        double hold = holdSeconds() * (1.0 - 0.2 * k);
        double recede = recedeSeconds() * (1.0 - 0.15 * k);
        double crest = amp * shape(v, rise, hold, recede);
        double after = v - rise - hold - recede;
        if (after > 0.0) {
            // Draining back below its level before the next wave.
            double gap = period - rise - hold - recede;
            crest -= 0.18 * amp * Math.sin(Math.PI * Math.min(1.0, after / Math.max(1.0, gap)));
        }
        return crest;
    }

    /**
     * The waves arriving near (cx, cz), as a straight front rather than a ring: this far from where
     * the sea floor moved (in earnest, hundreds of kilometres), the ring is so wide that its front
     * is straight across any stretch of coast, a wall of water coming in square. The height is the
     * one at (cx, cz), the time is when the front passes (px, pz) travelling from the source
     * toward (cx, cz).
     */
    public double farFieldFlat(double px, double pz, double cx, double cz) {
        double dc = Math.max(1.0, Math.hypot(cx - x, cz - z));
        double ux = (cx - x) / dc;
        double uz = (cz - z) / dc;
        double d = dc + (px - cx) * ux + (pz - cz) * uz;
        return heightAt(dc) * DEEP_SHARE * train(secondsSinceArrival(Math.max(0.0, d), age));
    }

    /**
     * The sea's height above its level out at sea, at a point now, as a shallow-water simulation
     * takes the waves in at its edges (see {@link ShallowWater}), blocks.
     */
    public double farField(double px, double pz) {
        double d = Math.hypot(px - x, pz - z);
        return heightAt(d) * DEEP_SHARE * train(secondsSinceArrival(d, age));
    }

    /** Seconds since the first wave reached a point {@code distance} blocks from the source. */
    public double secondsSinceArrival(double distance, double ageTicks) {
        return (ageTicks - distance / SPEED) / 20.0;
    }

    /** How far above sea level the tsunami has raised the water at a point now, blocks. */
    public double riseAt(double px, double pz) {
        double d = Math.hypot(px - x, pz - z);
        return heightAt(d) * pulse(secondsSinceArrival(d, age));
    }

    /**
     * Whether the water is rushing in (+1), pouring back out to sea (−1) or slack (0) at a
     * point now: the rate the sea is rising there, scaled.
     */
    public double flowAt(double px, double pz) {
        double d = Math.hypot(px - x, pz - z);
        double t = secondsSinceArrival(d, age);
        double rate = (pulse(t + 0.25) - pulse(t - 0.25)) / 0.5;
        return Noise.clamp(rate * 12.0, -1.0, 1.0);
    }

    /** Distance the leading wave has travelled from the source, blocks. */
    public double frontDistance() {
        return age * SPEED;
    }

    /** Whether the waves have been and gone at a point {@code distance} blocks from the source. */
    public boolean passed(double distance) {
        return age > distance / SPEED + passTicks();
    }
}
