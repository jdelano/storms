package dev.storms.weather;

import java.util.Locale;

/**
 * What a weather controller can call up: a storm, an earthquake or a tsunami, most of them in
 * a few strengths to pick from. Each needs the right place, and a controller offers only what
 * could happen where it stands: blizzards where it snows, hurricanes near warm sea, and so on.
 */
public enum CalledStorm {
    /** EF0 to EF5. */
    TORNADO(6),
    SUPERCELL(1),
    RAINSTORM(1),
    BLIZZARD(1),
    SANDSTORM(1),
    /** Category 1 to 5. */
    HURRICANE(5),
    /** The magnitudes in {@link #MAGNITUDES}. */
    EARTHQUAKE(6),
    /** The heights in {@link #TSUNAMI_HEIGHTS}. */
    TSUNAMI(6);

    /** The magnitudes an earthquake can be set off at. */
    public static final double[] MAGNITUDES = {5.0, 6.0, 7.0, 8.0, 9.0, 10.0};
    /** The heights, in blocks, a tsunami can be sent at. */
    public static final int[] TSUNAMI_HEIGHTS = {3, 5, 8, 12, 20, 30};
    /** No kind has more strengths than this: the menu leaves this many button ids for each kind. */
    public static final int MAX_STRENGTHS = 8;

    private final int strengths;

    CalledStorm(int strengths) {
        this.strengths = strengths;
    }

    /** How many strengths there are to pick from: 1 if there is no choice. */
    public int strengths() {
        return strengths;
    }

    /** The name in translation keys. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Whether this needs the storms of the dimension, as opposed to shaking the ground. */
    public boolean isQuake() {
        return this == EARTHQUAKE || this == TSUNAMI;
    }

    public int bit() {
        return 1 << ordinal();
    }
}
