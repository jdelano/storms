package dev.storms.registry;

import dev.storms.Storms;
import dev.storms.weather.ChunkWeather;
import dev.storms.weather.WeatherMode;
import java.util.function.Supplier;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class ModAttachments {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, Storms.MODID);

    /** Weather set by a weather controller, on the chunk it controls. Saved, and synced to clients. */
    public static final Supplier<AttachmentType<ChunkWeather>> CHUNK_WEATHER = ATTACHMENTS.register("chunk_weather",
        () -> AttachmentType.builder(() -> ChunkWeather.NONE)
            .serialize(ChunkWeather.MAP_CODEC, w -> w.mode() != WeatherMode.OFF)
            .sync(ChunkWeather.STREAM_CODEC)
            .build());

    private ModAttachments() {
    }
}
