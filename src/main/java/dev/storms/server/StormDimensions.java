package dev.storms.server;

import dev.storms.StormsConfig;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * Which dimensions the mod's weather happens in: storms, earthquakes, tsunamis and floods. The
 * server config's {@code dimensions} list decides. Each entry is a dimension's ID such as
 * {@code minecraft:overworld}, {@code somemod:*} for every dimension a mod adds, or {@code *}
 * for every dimension. The wildcards only take in dimensions with an open sky, so {@code *}
 * doesn't bring storms to the Nether or the End; a dimension named exactly always counts.
 *
 * <p>The {@code dimensionFrequencies} list then says how often natural weather comes to each
 * dimension: entries like {@code "somemod:skylands 0"} or {@code "somemod:* 3"}, a pattern of the
 * same forms and a multiplier from 0 to 100. The first entry that matches a dimension decides;
 * a dimension that matches none gets 1.
 */
public final class StormDimensions {
    /** What counts until the server config has loaded: the overworld, as by default. */
    private static final List<String> DEFAULT = List.of("minecraft:overworld");
    private static final Pattern ENTRY = Pattern.compile("\\*|[a-z0-9_.-]+:(\\*|[a-z0-9_./-]+)");
    /** A {@code dimensionFrequencies} entry: a pattern as above, white space, and a plain decimal number. */
    private static final Pattern FREQUENCY = Pattern.compile("\\s*(\\S+)\\s+(\\d+(?:\\.\\d*)?|\\.\\d+)\\s*");
    /** The largest multiplier a {@code dimensionFrequencies} entry may give. */
    public static final double MAX_FREQUENCY = 100.0;

    /** The list the answers below were worked out from, and the answers, per dimension. */
    private record Answers(List<? extends String> patterns, Map<ResourceKey<Level>, Boolean> byDimension) {
    }

    private static volatile Answers answers = new Answers(DEFAULT, new ConcurrentHashMap<>());

    /** The frequency list the multipliers below were worked out from, and the multipliers, per dimension. */
    private record Frequencies(List<? extends String> entries, Map<ResourceKey<Level>, Double> byDimension) {
    }

    private static volatile Frequencies frequencies = new Frequencies(List.of(), new ConcurrentHashMap<>());

    private StormDimensions() {
    }

    /** Whether the mod's weather happens in this level's dimension. */
    public static boolean allowed(Level level) {
        List<? extends String> patterns = StormsConfig.SERVER_SPEC.isLoaded() ? StormsConfig.SERVER.dimensions.get() : DEFAULT;
        Answers current = answers;
        if (current.patterns() != patterns) {
            // The config was loaded or changed: work everything out again.
            current = new Answers(patterns, new ConcurrentHashMap<>());
            answers = current;
        }
        return current.byDimension().computeIfAbsent(level.dimension(), key -> matches(patterns,
            key.identifier().toString(), openSky(level.dimensionType())));
    }

    /**
     * How often natural weather comes to this level's dimension, as a multiplier on the chances
     * of natural storms and earthquakes (0 for none at all): from the server config's
     * {@code dimensionFrequencies} list, worked out once per dimension each time the config loads.
     */
    public static double frequency(Level level) {
        List<? extends String> entries = StormsConfig.SERVER_SPEC.isLoaded() ? StormsConfig.SERVER.dimensionFrequencies.get() : List.of();
        Frequencies current = frequencies;
        if (current.entries() != entries) {
            // The config was loaded or changed: work everything out again.
            current = new Frequencies(entries, new ConcurrentHashMap<>());
            frequencies = current;
        }
        return current.byDimension().computeIfAbsent(level.dimension(), key -> frequency(entries,
            key.identifier().toString(), openSky(level.dimensionType())));
    }

    /**
     * Whether a dimension has an overworld-like sky over it: sky light, no ceiling, and the
     * overworld's sky rather than the End's (which has sky light too) or none.
     */
    static boolean openSky(DimensionType type) {
        return type.hasSkyLight() && !type.hasCeiling() && type.skybox() == DimensionType.Skybox.OVERWORLD;
    }

    /**
     * Whether a dimension is on the list.
     *
     * @param id      the dimension's ID, like {@code minecraft:overworld}
     * @param openSky whether it has an overworld-like sky with no roof over it, which wildcards ask for
     */
    public static boolean matches(Collection<? extends String> patterns, String id, boolean openSky) {
        for (String pattern : patterns) {
            if (matches(pattern, id, openSky)) {
                return true;
            }
        }
        return false;
    }

    /** Whether one pattern takes in a dimension: its ID in full, or a wildcard and an open sky. */
    private static boolean matches(String pattern, String id, boolean openSky) {
        if (pattern.equals(id)) {
            return true;
        }
        int colon = id.indexOf(':');
        String namespace = colon < 0 ? "minecraft" : id.substring(0, colon);
        return openSky && (pattern.equals("*") || pattern.equals(namespace + ":*"));
    }

    /** Whether an entry in the list is one of the forms above. */
    public static boolean valid(Object entry) {
        return entry instanceof String s && ENTRY.matcher(s).matches();
    }

    /**
     * A dimension's multiplier from {@code dimensionFrequencies} entries: that of the first entry
     * whose pattern takes it in, or 1 if none does. Entries that aren't {@link #validFrequency
     * valid} are passed over.
     *
     * @param id      the dimension's ID, like {@code minecraft:overworld}
     * @param openSky whether it has an overworld-like sky with no roof over it, which wildcards ask for
     */
    public static double frequency(Collection<? extends String> entries, String id, boolean openSky) {
        for (String entry : entries) {
            Matcher m = FREQUENCY.matcher(entry);
            if (!m.matches() || !ENTRY.matcher(m.group(1)).matches()) {
                continue;
            }
            double multiplier = Double.parseDouble(m.group(2));
            if (multiplier <= MAX_FREQUENCY && matches(m.group(1), id, openSky)) {
                return multiplier;
            }
        }
        return 1.0;
    }

    /** Whether a {@code dimensionFrequencies} entry is a pattern of the forms above, then a multiplier from 0 to 100. */
    public static boolean validFrequency(Object entry) {
        if (!(entry instanceof String s)) {
            return false;
        }
        Matcher m = FREQUENCY.matcher(s);
        return m.matches() && ENTRY.matcher(m.group(1)).matches() && Double.parseDouble(m.group(2)) <= MAX_FREQUENCY;
    }
}
