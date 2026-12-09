package dev.storms.server;

import dev.storms.StormsConfig;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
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
 */
public final class StormDimensions {
    /** What counts until the server config has loaded: the overworld, as by default. */
    private static final List<String> DEFAULT = List.of("minecraft:overworld");
    private static final Pattern ENTRY = Pattern.compile("\\*|[a-z0-9_.-]+:(\\*|[a-z0-9_./-]+)");

    /** The list the answers below were worked out from, and the answers, per dimension. */
    private record Answers(List<? extends String> patterns, Map<ResourceKey<Level>, Boolean> byDimension) {
    }

    private static volatile Answers answers = new Answers(DEFAULT, new ConcurrentHashMap<>());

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
        int colon = id.indexOf(':');
        String namespace = colon < 0 ? "minecraft" : id.substring(0, colon);
        for (String pattern : patterns) {
            if (pattern.equals(id)) {
                return true;
            }
            if (openSky && (pattern.equals("*") || pattern.equals(namespace + ":*"))) {
                return true;
            }
        }
        return false;
    }

    /** Whether an entry in the list is one of the forms above. */
    public static boolean valid(Object entry) {
        return entry instanceof String s && ENTRY.matcher(s).matches();
    }
}
