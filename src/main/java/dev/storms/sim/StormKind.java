package dev.storms.sim;

import java.util.Locale;

/** What kind of storm a {@link StormState} is. */
public enum StormKind {
    /** A rotating thunderstorm: towering cloud, rain and hail cores, lightning, tornadoes. */
    SUPERCELL,
    /**
     * A winter storm: a broad, low deck of cloud dumping heavy snow, driven by strong, steady wind.
     * The blowing snow cuts visibility to a few blocks. No lightning, hail or tornadoes.
     */
    BLIZZARD,
    /**
     * An ordinary rain storm: a cluster of showers and thunderstorms that doesn't rotate. A grey
     * deck of cloud with heavier cells of rain moving through it and gusty wind under them. Most
     * bring some thunder and lightning; none bring hail big enough to hurt or tornadoes.
     */
    RAINSTORM,
    /**
     * A desert sand storm, a haboob: a wall of dust and sand dozens of blocks high, driven ahead of
     * a storm's outflow, rolls across the land. Inside it the gale fills the air with blowing sand
     * and you can barely see. No rain, lightning, hail or tornadoes.
     */
    SANDSTORM,
    /**
     * A hurricane: a vast spiral of cloud and rain hundreds of blocks across, born over the ocean.
     * Round a calm, clear eye stands the eyewall, where the rain is heaviest and the wind
     * strongest; bands of rain spiral in toward it. It weakens once it comes ashore.
     */
    HURRICANE;

    /** Whether this kind has a mesocyclone: a wall cloud, a towering updraft, hail and tornadoes. */
    public boolean rotates() {
        return this == SUPERCELL;
    }

    /** The kind's name in saves and commands. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static StormKind byId(int id) {
        StormKind[] v = values();
        return v[Math.max(0, Math.min(v.length - 1, id))];
    }

    /** The kind saved as {@code id}, or a supercell if unknown. */
    public static StormKind byName(String id) {
        for (StormKind k : values()) {
            if (k.id().equals(id)) {
                return k;
            }
        }
        return SUPERCELL;
    }
}
