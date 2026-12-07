package dev.storms.weather;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.storms.StormsConfig;
import dev.storms.block.WeatherControllerBlock;
import dev.storms.registry.ModAttachments;
import dev.storms.registry.ModBlocks;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jspecify.annotations.Nullable;

/**
 * The weather a weather controller holds over one chunk, and which controller holds it.
 *
 * <p>It is stored on the chunk itself (saved with it and sent to every client that has the chunk
 * loaded), so both sides can look it up wherever the game asks whether it is raining.
 *
 * @param mode   the weather in the chunk
 * @param source the controller that set it
 */
public record ChunkWeather(WeatherMode mode, BlockPos source) {
    public static final ChunkWeather NONE = new ChunkWeather(WeatherMode.OFF, BlockPos.ZERO);

    public static final MapCodec<ChunkWeather> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
        WeatherMode.CODEC.fieldOf("mode").forGetter(ChunkWeather::mode),
        BlockPos.CODEC.fieldOf("source").forGetter(ChunkWeather::source)
    ).apply(i, ChunkWeather::new));

    public static final StreamCodec<ByteBuf, ChunkWeather> STREAM_CODEC = StreamCodec.composite(
        WeatherMode.STREAM_CODEC, ChunkWeather::mode,
        BlockPos.STREAM_CODEC, ChunkWeather::source,
        ChunkWeather::new);

    /**
     * The controlled weather of the chunk holding a block column, or null if the chunk isn't
     * loaded or no controller is active in it.
     */
    public static @Nullable ChunkWeather at(Level level, int blockX, int blockZ) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(blockX >> 4, blockZ >> 4);
        if (chunk == null) {
            return null;
        }
        ChunkWeather weather = chunk.getExistingDataOrNull(ModAttachments.CHUNK_WEATHER.get());
        if (weather == null || weather.mode() == WeatherMode.OFF) {
            return null;
        }
        if (level instanceof ServerLevel server && !chunk.getBlockState(weather.source()).is(ModBlocks.WEATHER_CONTROLLER.get())) {
            // The controller vanished without the usual block update (for example /fill): forget it.
            if (server.getServer().isSameThread()) {
                chunk.removeData(ModAttachments.CHUNK_WEATHER.get());
            }
            return null;
        }
        return weather;
    }

    public static WeatherMode modeAt(Level level, BlockPos pos) {
        ChunkWeather weather = at(level, pos.getX(), pos.getZ());
        return weather == null ? WeatherMode.OFF : weather.mode();
    }

    /**
     * Whether a chunk is shielded from storms: a controller holding clear skies keeps out tornado
     * damage, hail and lightning, if the server allows it.
     */
    public static boolean isShielded(Level level, BlockPos pos) {
        return StormsConfig.SERVER.controllerShield.get() && modeAt(level, pos) == WeatherMode.CLEAR;
    }

    /**
     * Makes the controller at {@code pos} set its chunk's weather. Only one controller runs a chunk:
     * the one changed most recently takes over, and any other active one is switched off.
     */
    public static void claim(ServerLevel level, BlockPos pos, WeatherMode mode) {
        LevelChunk chunk = level.getChunkAt(pos);
        ChunkWeather current = chunk.getExistingDataOrNull(ModAttachments.CHUNK_WEATHER.get());
        if (mode == WeatherMode.OFF) {
            if (current != null && current.source().equals(pos)) {
                chunk.removeData(ModAttachments.CHUNK_WEATHER.get());
            }
            return;
        }
        if (current != null && !current.source().equals(pos)) {
            BlockState other = level.getBlockState(current.source());
            if (other.is(ModBlocks.WEATHER_CONTROLLER.get()) && other.getValue(WeatherControllerBlock.MODE) != WeatherMode.OFF) {
                level.setBlock(current.source(), other.setValue(WeatherControllerBlock.MODE, WeatherMode.OFF), Block.UPDATE_ALL);
            }
        }
        chunk.setData(ModAttachments.CHUNK_WEATHER.get(), new ChunkWeather(mode, pos.immutable()));
    }

    /** Forgets the weather set by the controller at {@code pos}, if it is the one running its chunk. */
    public static void release(ServerLevel level, BlockPos pos) {
        claim(level, pos, WeatherMode.OFF);
    }

    /** The raw stored weather of the chunk holding {@code pos}, without any checks. */
    public static @Nullable ChunkWeather stored(ServerLevel level, BlockPos pos) {
        return level.getChunkAt(pos).getExistingDataOrNull(ModAttachments.CHUNK_WEATHER.get());
    }
}
