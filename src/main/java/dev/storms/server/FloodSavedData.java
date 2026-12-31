package dev.storms.server;

import dev.storms.Storms;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Remembers every water block a flood placed, so it all drains away afterwards even if the world
 * is saved and reloaded in between, and none of it is left behind as a new lake.
 */
public final class FloodSavedData extends SavedData {
    public static final SavedDataType<FloodSavedData> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath(Storms.MODID, "floods"),
        FloodSavedData::new,
        CompoundTag.CODEC.xmap(FloodSavedData::load, FloodSavedData::save)
    );

    /** Positions ({@link net.minecraft.core.BlockPos#asLong}) of the water blocks floods placed. */
    final LongOpenHashSet placed = new LongOpenHashSet();
    /** Positions of the sea's own water a tsunami's drawback took away, to put back. */
    final LongOpenHashSet lowered = new LongOpenHashSet();

    public FloodSavedData() {
    }

    static FloodSavedData load(CompoundTag tag) {
        FloodSavedData data = new FloodSavedData();
        for (long p : tag.getLongArray("placed").orElse(new long[0])) {
            data.placed.add(p);
        }
        for (long p : tag.getLongArray("lowered").orElse(new long[0])) {
            data.lowered.add(p);
        }
        return data;
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLongArray("placed", placed.toLongArray());
        tag.putLongArray("lowered", lowered.toLongArray());
        return tag;
    }
}
