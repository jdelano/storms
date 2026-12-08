package dev.storms.weather;

import dev.storms.server.StormManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;

/**
 * Where it is raining, once weather controllers and storms are taken into account.
 *
 * <p>Vanilla weather is the same everywhere. This is consulted at the start of
 * {@link Level#precipitationAt(BlockPos)}, which decides whether rain reaches a block: farmland gets
 * wet, fires go out, mobs in the rain are soaked, and so on.
 * <ul>
 *   <li>In a chunk whose controller holds clear skies, it never rains.</li>
 *   <li>In a chunk whose controller holds rain or a thunderstorm, it always does.</li>
 *   <li>In a chunk whose controller holds a snowstorm, it always snows, even in a warm biome.</li>
 *   <li>On the server, it also rains under a storm's rain core, even when the world's weather is
 *       clear, and it snows under a blizzard wherever it goes.</li>
 * </ul>
 */
public final class LocalPrecipitation {
    /** Storm rain rate, relative to its heaviest, above which the ground counts as rained on. */
    public static final double STORM_RAIN = 0.3;

    private LocalPrecipitation() {
    }

    /** The precipitation at {@code pos}, or null to let vanilla decide. */
    public static Biome.@Nullable Precipitation override(Level level, BlockPos pos) {
        ChunkWeather weather = ChunkWeather.at(level, pos.getX(), pos.getZ());
        if (weather != null) {
            return switch (weather.mode()) {
                case CLEAR -> Biome.Precipitation.NONE;
                case SNOW -> snowOn(level, pos);
                default -> exposed(level, pos);
            };
        }
        if (level instanceof ServerLevel server) {
            if (blizzardSnowAt(server, pos) >= STORM_RAIN) {
                return snowOn(level, pos);
            }
            if (!level.isRaining() && stormRainAt(server, pos) >= STORM_RAIN) {
                return exposed(level, pos);
            }
        }
        return null;
    }

    /** Snow, if {@code pos} is open to the sky. */
    private static Biome.Precipitation snowOn(Level level, BlockPos pos) {
        if (!level.canSeeSky(pos) || level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, pos).getY() > pos.getY()) {
            return Biome.Precipitation.NONE;
        }
        return Biome.Precipitation.SNOW;
    }

    /** What falls on {@code pos} while it is raining there: the vanilla checks without the global one. */
    private static Biome.Precipitation exposed(Level level, BlockPos pos) {
        if (!level.canSeeSky(pos) || level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, pos).getY() > pos.getY()) {
            return Biome.Precipitation.NONE;
        }
        return level.getBiome(pos).value().getPrecipitationAt(pos, level.getSeaLevel());
    }

    /** Rain or snow from any storm, blizzards included. */
    private static double stormRainAt(ServerLevel level, BlockPos pos) {
        if (!level.getServer().isSameThread()) {
            return 0.0;
        }
        StormManager manager = StormManager.existing(level);
        return manager == null ? 0.0 : manager.rainAt(pos.getX() + 0.5, pos.getZ() + 0.5);
    }

    /** Snow from blizzards. */
    private static double blizzardSnowAt(ServerLevel level, BlockPos pos) {
        if (!level.getServer().isSameThread()) {
            return 0.0;
        }
        StormManager manager = StormManager.existing(level);
        return manager == null ? 0.0 : manager.blizzardSnowAt(pos.getX() + 0.5, pos.getZ() + 0.5);
    }

    /** Rain from storms that thunder: blizzards and plain rain storms bring no lightning. */
    private static double thunderstormRainAt(ServerLevel level, BlockPos pos) {
        if (!level.getServer().isSameThread()) {
            return 0.0;
        }
        StormManager manager = StormManager.existing(level);
        return manager == null ? 0.0 : manager.thunderstormRainAt(pos.getX() + 0.5, pos.getZ() + 0.5);
    }

    /**
     * Whether rain or snow is falling on a column for the server's weather tick (snow piling up,
     * cauldrons filling): controlled chunks follow their controller, storms bring their own rain,
     * and elsewhere the world's weather decides.
     */
    public static boolean isPrecipitating(ServerLevel level, BlockPos pos) {
        ChunkWeather weather = ChunkWeather.at(level, pos.getX(), pos.getZ());
        if (weather != null) {
            return weather.mode().isWet();
        }
        return level.isRaining() || stormRainAt(level, pos) >= STORM_RAIN;
    }

    /**
     * Whether a thunderstorm is raging over a column: a chunk held in a thunderstorm by its
     * controller, a world-wide thunderstorm, or the rain of a storm that thunders. A chunk held clear or in
     * plain rain is never stormy.
     */
    public static boolean isStormyAt(ServerLevel level, BlockPos pos) {
        ChunkWeather weather = ChunkWeather.at(level, pos.getX(), pos.getZ());
        if (weather != null) {
            return weather.mode() == WeatherMode.THUNDER;
        }
        return (level.isThundering() && level.isRaining()) || thunderstormRainAt(level, pos) >= STORM_RAIN;
    }

    /**
     * Whether a glass bottle held up at {@code pos} catches storm rain: it has to be raining there,
     * and the rain has to come from a storm (a supercell's rain core, a thunderstorm, or a weather
     * controller set to thunderstorm). Plain rain doesn't count.
     */
    public static boolean canCatchStormRain(ServerLevel level, BlockPos pos) {
        if (level.precipitationAt(pos) != Biome.Precipitation.RAIN) {
            return false;
        }
        ChunkWeather weather = ChunkWeather.at(level, pos.getX(), pos.getZ());
        if (weather != null) {
            return weather.mode() == WeatherMode.THUNDER;
        }
        return thunderstormRainAt(level, pos) >= STORM_RAIN || level.isThundering();
    }
}
