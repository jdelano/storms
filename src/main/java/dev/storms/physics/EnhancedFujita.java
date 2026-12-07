package dev.storms.physics;

/**
 * The Enhanced Fujita scale, keyed on estimated 3-second gust speed at ~10 m above ground.
 * Thresholds are the official EF lower bounds (65, 86, 111, 136, 166, 201 mph) converted to m/s.
 */
public enum EnhancedFujita {
    EF0(29.06, "Light damage: shingles, branches, leaves stripped"),
    EF1(38.45, "Moderate damage: roofs peeled, windows broken, trees snapped"),
    EF2(49.62, "Considerable damage: roofs torn off, large trees uprooted"),
    EF3(60.80, "Severe damage: walls collapse, forests flattened"),
    EF4(74.21, "Devastating damage: well-built houses leveled, ground scoured"),
    EF5(89.85, "Incredible damage: structures swept away, ground scoured to bedrock");

    private final double minWind;
    private final String description;

    EnhancedFujita(double minWind, String description) {
        this.minWind = minWind;
        this.description = description;
    }

    /** Lower bound of the category in m/s. */
    public double minWind() {
        return minWind;
    }

    /** Upper bound of the category in m/s (EF5 is open ended; we cap it at a physically plausible 135 m/s). */
    public double maxWind() {
        return this == EF5 ? 135.0 : values()[ordinal() + 1].minWind;
    }

    public String description() {
        return description;
    }

    /** Category for a given peak ground-relative wind speed, or {@code null} if below EF0. */
    public static EnhancedFujita fromWindSpeed(double metersPerSecond) {
        EnhancedFujita result = null;
        for (EnhancedFujita ef : values()) {
            if (metersPerSecond >= ef.minWind) {
                result = ef;
            }
        }
        return result;
    }

    public static EnhancedFujita byLevel(int level) {
        return values()[Math.max(0, Math.min(5, level))];
    }

    public static double mphToMs(double mph) {
        return mph * 0.44704;
    }

    public static double msToMph(double ms) {
        return ms / 0.44704;
    }
}
