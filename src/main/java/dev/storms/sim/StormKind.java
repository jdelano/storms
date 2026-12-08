package dev.storms.sim;

/** What kind of storm a {@link StormState} is. */
public enum StormKind {
    /** A rotating thunderstorm: towering cloud, rain and hail cores, lightning, tornadoes. */
    SUPERCELL,
    /**
     * A winter storm: a broad, low deck of cloud dumping heavy snow, driven by strong, steady wind.
     * The blowing snow cuts visibility to a few blocks. No lightning, hail or tornadoes.
     */
    BLIZZARD;

    public static StormKind byId(int id) {
        StormKind[] v = values();
        return v[Math.max(0, Math.min(v.length - 1, id))];
    }
}
