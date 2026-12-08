package dev.storms.server;

import dev.storms.Storms;
import dev.storms.sim.Earthquake;
import dev.storms.sim.Tsunami;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Persists a dimension's earthquakes, the faults they tore open (so the chasm carries on into
 * chunks loaded later), aftershocks still to come, and tsunamis on their way.
 */
public final class QuakeSavedData extends SavedData {
    public static final SavedDataType<QuakeSavedData> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath(Storms.MODID, "quakes"),
        QuakeSavedData::new,
        CompoundTag.CODEC.xmap(QuakeSavedData::load, QuakeSavedData::save)
    );
    /** Faults remembered for carving chunks that load later; the oldest are forgotten. */
    static final int MAX_FAULTS = 32;

    final List<Earthquake> quakes = new ArrayList<>();
    final List<Fault> faults = new ArrayList<>();
    final List<Aftershock> aftershocks = new ArrayList<>();
    final List<Tsunami> tsunamis = new ArrayList<>();
    int nextId = 1;

    public QuakeSavedData() {
    }

    int nextId() {
        setDirty();
        return nextId++;
    }

    /** A fault that broke the surface, and the chunks its chasm has been cut into. */
    static final class Fault {
        final Earthquake quake;
        final LongOpenHashSet carvedChunks = new LongOpenHashSet();
        /** Chunks the chasm runs through (worked out from the geometry, not saved). */
        LongOpenHashSet footprint;
        /**
         * Columns cut so far, for a fault that broke since the level loaded (not saved). With it a
         * chunk the rupture only partly reached can be finished column by column; without it,
         * after a reload, chunks are cut whole or not at all.
         */
        LongOpenHashSet opened;
        /** Whether the rupture was still running when the level loaded, so {@link #opened} is incomplete. */
        boolean resumed;
        /**
         * Chunks the rupture went through while they weren't loaded (not saved). A chunk can come
         * back without loading afresh, so they are checked rather than waiting for it to load.
         */
        final LongOpenHashSet skipped = new LongOpenHashSet();

        Fault(Earthquake quake) {
            this.quake = quake;
        }

        /** Whether chunks along it can be cut column by column, knowing which columns are done. */
        boolean byColumn() {
            return opened != null && !resumed;
        }

        boolean complete() {
            return quake.ruptureFront >= 0.5 * quake.faultLength();
        }
    }

    record Aftershock(long due, double x, double z, double magnitude, double strike) {
    }

    static QuakeSavedData load(CompoundTag tag) {
        QuakeSavedData data = new QuakeSavedData();
        data.nextId = tag.getIntOr("next_id", 1);
        ListTag quakes = tag.getListOrEmpty("quakes");
        for (int i = 0; i < quakes.size(); i++) {
            data.quakes.add(readQuake(quakes.getCompoundOrEmpty(i)));
        }
        ListTag faults = tag.getListOrEmpty("faults");
        for (int i = 0; i < faults.size(); i++) {
            CompoundTag f = faults.getCompoundOrEmpty(i);
            Earthquake q = readQuake(f);
            // The same quake as in the list above if it is still shaking, so the rupture carries on.
            for (Earthquake live : data.quakes) {
                if (live.id == q.id) {
                    q = live;
                    break;
                }
            }
            Fault fault = new Fault(q);
            for (long c : f.getLongArray("carved").orElse(new long[0])) {
                fault.carvedChunks.add(c);
            }
            data.faults.add(fault);
        }
        ListTag after = tag.getListOrEmpty("aftershocks");
        for (int i = 0; i < after.size(); i++) {
            CompoundTag a = after.getCompoundOrEmpty(i);
            data.aftershocks.add(new Aftershock(a.getLongOr("due", 0L), a.getDoubleOr("x", 0), a.getDoubleOr("z", 0),
                a.getDoubleOr("magnitude", 3.0), a.getDoubleOr("strike", 0)));
        }
        ListTag tsunamis = tag.getListOrEmpty("tsunamis");
        for (int i = 0; i < tsunamis.size(); i++) {
            CompoundTag t = tsunamis.getCompoundOrEmpty(i);
            Tsunami w = new Tsunami(t.getIntOr("id", 0), t.getLongOr("seed", 0L), t.getDoubleOr("x", 0), t.getDoubleOr("z", 0),
                t.getDoubleOr("height", 2.0));
            w.age = t.getIntOr("age", 0);
            data.tsunamis.add(w);
        }
        return data;
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("next_id", nextId);
        ListTag quakeList = new ListTag();
        for (Earthquake q : quakes) {
            quakeList.add(writeQuake(q));
        }
        tag.put("quakes", quakeList);
        ListTag faultList = new ListTag();
        for (Fault f : faults) {
            CompoundTag t = writeQuake(f.quake);
            t.putLongArray("carved", f.carvedChunks.toLongArray());
            faultList.add(t);
        }
        tag.put("faults", faultList);
        ListTag after = new ListTag();
        for (Aftershock a : aftershocks) {
            CompoundTag t = new CompoundTag();
            t.putLong("due", a.due());
            t.putDouble("x", a.x());
            t.putDouble("z", a.z());
            t.putDouble("magnitude", a.magnitude());
            t.putDouble("strike", a.strike());
            after.add(t);
        }
        tag.put("aftershocks", after);
        ListTag waves = new ListTag();
        for (Tsunami w : tsunamis) {
            CompoundTag t = new CompoundTag();
            t.putInt("id", w.id);
            t.putLong("seed", w.seed);
            t.putDouble("x", w.x);
            t.putDouble("z", w.z);
            t.putDouble("height", w.height);
            t.putInt("age", w.age);
            waves.add(t);
        }
        tag.put("tsunamis", waves);
        return tag;
    }

    private static CompoundTag writeQuake(Earthquake q) {
        CompoundTag t = new CompoundTag();
        t.putInt("id", q.id);
        t.putLong("seed", q.seed);
        t.putDouble("x", q.x);
        t.putDouble("z", q.z);
        t.putDouble("magnitude", q.magnitude);
        t.putDouble("strike", q.strike);
        t.putInt("age", q.age);
        t.putDouble("rupture", q.ruptureFront);
        return t;
    }

    private static Earthquake readQuake(CompoundTag t) {
        Earthquake q = new Earthquake(t.getIntOr("id", 0), t.getLongOr("seed", 0L), t.getDoubleOr("x", 0), t.getDoubleOr("z", 0),
            t.getDoubleOr("magnitude", 3.0), t.getDoubleOr("strike", 0));
        q.age = t.getIntOr("age", 0);
        q.ruptureFront = t.getDoubleOr("rupture", 0);
        return q;
    }
}
