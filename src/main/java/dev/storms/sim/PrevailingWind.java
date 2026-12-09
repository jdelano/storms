package dev.storms.sim;

/**
 * The wind high up that carries storms along, and so decides which way they travel. It changes
 * with the weather pattern, once a day: most days it blows from the west or south-west, as it
 * does over the plains where tornadoes are common, some days from the north-west or the south,
 * and once in a while from the north or east. Every storm that forms during a day moves with it,
 * as the storms of a real outbreak do, so they come from the same side; the next day's may come
 * from another. When the pattern changes the wind swings round to its new direction over a
 * couple of hours of game time.
 *
 * <p>The wind is worked out from the world's seed and the game time, so it needs nothing saved
 * and every part of the server agrees on it.
 */
public final class PrevailingWind {
    /** How long one weather pattern lasts: a Minecraft day. */
    public static final long PATTERN_TICKS = 24000L;
    /** How long the wind takes, at the end of a pattern, to swing round to the next one's. */
    public static final long SHIFT_TICKS = 2400L;
    /** How far a pattern's wind can be from the compass point it blows from, either way. */
    static final double JITTER = 0.3;

    /**
     * The directions storms travel in (radians, 0 = east, π/2 = south, -π/2 = north), and how
     * often the wind blows that way: from the south-west (toward the north-east) most often, then
     * from the west, north-west, south, north, east, south-east and north-east.
     */
    private static final double[] HEADINGS = {
        -Math.PI / 4.0, 0.0, Math.PI / 4.0, -Math.PI / 2.0, Math.PI / 2.0, Math.PI, -3.0 * Math.PI / 4.0, 3.0 * Math.PI / 4.0};
    static final double[] WEIGHTS = {0.32, 0.26, 0.15, 0.12, 0.06, 0.05, 0.02, 0.02};

    private PrevailingWind() {
    }

    /** The direction storms travel in at this game time, in radians (0 = east, π/2 = south). */
    public static double heading(long seed, long gameTime) {
        long pattern = Math.floorDiv(gameTime, PATTERN_TICKS);
        double from = patternHeading(seed, pattern);
        long left = (pattern + 1) * PATTERN_TICKS - gameTime;
        if (left > SHIFT_TICKS) {
            return from;
        }
        double to = patternHeading(seed, pattern + 1);
        double t = 1.0 - (double) left / SHIFT_TICKS;
        t = t * t * (3.0 - 2.0 * t);
        // The short way round.
        double turn = Math.atan2(Math.sin(to - from), Math.cos(to - from));
        return wrap(from + turn * t);
    }

    /** The wind of one weather pattern, before it starts to swing round to the next. */
    static double patternHeading(long seed, long pattern) {
        long h = mix(seed ^ pattern * 0x9E3779B97F4A7C15L);
        double pick = (h >>> 11) * 0x1.0p-53;
        double jitter = ((mix(h) >>> 11) * 0x1.0p-53 * 2.0 - 1.0) * JITTER;
        int i = 0;
        while (i < WEIGHTS.length - 1 && pick >= WEIGHTS[i]) {
            pick -= WEIGHTS[i];
            i++;
        }
        return wrap(HEADINGS[i] + jitter);
    }

    /** Which of the eight compass directions the wind of a pattern was picked from. */
    static int patternDirection(long seed, long pattern) {
        double heading = patternHeading(seed, pattern);
        int best = 0;
        for (int i = 1; i < HEADINGS.length; i++) {
            if (Math.abs(wrap(heading - HEADINGS[i])) < Math.abs(wrap(heading - HEADINGS[best]))) {
                best = i;
            }
        }
        return best;
    }

    private static double wrap(double angle) {
        return Math.atan2(Math.sin(angle), Math.cos(angle));
    }

    private static long mix(long h) {
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return h ^ (h >>> 31);
    }
}
