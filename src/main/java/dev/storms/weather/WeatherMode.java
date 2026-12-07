package dev.storms.weather;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringRepresentable;

/** The weather a weather controller holds over its chunk. */
public enum WeatherMode implements StringRepresentable {
    /** The controller is idle and the chunk has the same weather as everywhere else. */
    OFF("off"),
    /** Clear skies, whatever the weather outside. */
    CLEAR("clear"),
    /** Steady rain (or snow, in a cold biome). */
    RAIN("rain"),
    /** A thunderstorm with lightning. */
    THUNDER("thunder");

    public static final Codec<WeatherMode> CODEC = StringRepresentable.fromEnum(WeatherMode::values);
    public static final StreamCodec<ByteBuf, WeatherMode> STREAM_CODEC = ByteBufCodecs.VAR_INT.map(i -> values()[i], WeatherMode::ordinal);

    private final String name;

    WeatherMode(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }

    public WeatherMode next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public WeatherMode previous() {
        return values()[(ordinal() + values().length - 1) % values().length];
    }

    public boolean isWet() {
        return this == RAIN || this == THUNDER;
    }
}
