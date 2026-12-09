package dev.storms.server;

import dev.storms.Storms;
import dev.storms.physics.EnhancedFujita;
import dev.storms.sim.StormKind;
import dev.storms.sim.StormPhase;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoStage;
import dev.storms.sim.TornadoState;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Persists a dimension's storms so they survive saving and reloading the world. */
public final class StormSavedData extends SavedData {
    public static final SavedDataType<StormSavedData> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath(Storms.MODID, "storms"),
        StormSavedData::new,
        CompoundTag.CODEC.xmap(StormSavedData::load, StormSavedData::save)
    );

    final List<StormState> storms = new ArrayList<>();
    int nextId = 1;

    public StormSavedData() {
    }

    public int nextId() {
        setDirty();
        return nextId++;
    }

    static StormSavedData load(CompoundTag tag) {
        StormSavedData data = new StormSavedData();
        data.nextId = tag.getIntOr("next_id", 1);
        ListTag list = tag.getListOrEmpty("storms");
        for (int i = 0; i < list.size(); i++) {
            data.storms.add(readStorm(list.getCompoundOrEmpty(i)));
        }
        return data;
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("next_id", nextId);
        ListTag list = new ListTag();
        for (StormState s : storms) {
            list.add(writeStorm(s));
        }
        tag.put("storms", list);
        return tag;
    }

    static CompoundTag writeStorm(StormState s) {
        CompoundTag t = new CompoundTag();
        t.putInt("id", s.id);
        t.putString("kind", s.kind.id());
        t.putLong("seed", s.seed);
        t.putDouble("x", s.x);
        t.putDouble("z", s.z);
        t.putDouble("vx", s.vx);
        t.putDouble("vz", s.vz);
        t.putDouble("cloud_base", s.cloudBaseY);
        t.putDouble("radius", s.radius);
        t.putDouble("intensity", s.intensity);
        t.putDouble("precipitation", s.precipitation);
        t.putDouble("max_wind", s.maxWind);
        t.putInt("phase", s.phase.ordinal());
        t.putInt("phase_ticks", s.phaseTicks);
        t.putInt("phase_duration", s.phaseDuration);
        t.putInt("age", s.age);
        t.putInt("cooldown", s.tornadoCooldown);
        t.putInt("tornado_count", s.tornadoCount);
        t.putBoolean("tornadic", s.tornadic);
        if (s.pinned) {
            t.putBoolean("pinned", true);
            t.putDouble("anchor_x", s.anchorX);
            t.putDouble("anchor_z", s.anchorZ);
            t.putInt("pin_radius", s.pinRadius);
            if (s.lowestRating != null) {
                t.putInt("lowest_rating", s.lowestRating.ordinal());
            }
        }
        if (s.tornado != null) {
            TornadoState o = s.tornado;
            CompoundTag k = new CompoundTag();
            k.putInt("id", o.id);
            k.putLong("seed", o.seed);
            k.putDouble("x", o.x);
            k.putDouble("z", o.z);
            k.putDouble("ground", o.groundY);
            k.putDouble("top_x", o.topX);
            k.putDouble("top_z", o.topZ);
            k.putDouble("vx", o.vx);
            k.putDouble("vz", o.vz);
            k.putInt("stage", o.stage.ordinal());
            k.putInt("stage_ticks", o.stageTicks);
            k.putInt("stage_duration", o.stageDuration);
            k.putInt("age", o.age);
            k.putDouble("core_radius", o.coreRadius);
            k.putDouble("vmax", o.vMax);
            k.putDouble("peak_vmax", o.peakVMax);
            k.putDouble("peak_core_radius", o.peakCoreRadius);
            k.putDouble("lcl", o.lclDepth);
            k.putInt("sub_vortices", o.subVortices);
            k.putDouble("rope", o.ropeFactor);
            t.put("tornado", k);
        }
        return t;
    }

    static StormState readStorm(CompoundTag t) {
        StormState s = new StormState();
        s.id = t.getIntOr("id", 0);
        s.kind = StormKind.byName(t.getStringOr("kind", "supercell"));
        s.seed = t.getLongOr("seed", 0L);
        s.x = t.getDoubleOr("x", 0);
        s.z = t.getDoubleOr("z", 0);
        s.vx = t.getDoubleOr("vx", 6);
        s.vz = t.getDoubleOr("vz", -6);
        s.cloudBaseY = t.getDoubleOr("cloud_base", 140);
        s.radius = t.getDoubleOr("radius", 200);
        s.intensity = t.getDoubleOr("intensity", 0.5);
        s.precipitation = t.getDoubleOr("precipitation", 1.0);
        s.maxWind = t.getDoubleOr("max_wind", 0.0);
        s.phase = StormPhase.byId(t.getIntOr("phase", 0));
        s.phaseTicks = t.getIntOr("phase_ticks", 0);
        s.phaseDuration = Math.max(1, t.getIntOr("phase_duration", 1200));
        s.age = t.getIntOr("age", 0);
        s.tornadoCooldown = t.getIntOr("cooldown", 0);
        s.tornadoCount = t.getIntOr("tornado_count", 0);
        // Supercells saved before storms were told apart could all make tornadoes.
        s.tornadic = t.getBooleanOr("tornadic", s.kind.rotates());
        // Storms saved before storms could be pinned aren't.
        s.pinned = t.getBooleanOr("pinned", false);
        s.anchorX = t.getDoubleOr("anchor_x", s.x);
        s.anchorZ = t.getDoubleOr("anchor_z", s.z);
        s.pinRadius = Math.max(0, t.getIntOr("pin_radius", 0));
        int lowest = t.getIntOr("lowest_rating", -1);
        s.lowestRating = s.pinned && lowest >= 0 && lowest <= 5 ? EnhancedFujita.byLevel(lowest) : null;
        t.getCompound("tornado").ifPresent(k -> {
            TornadoState o = new TornadoState();
            o.id = k.getIntOr("id", 0);
            o.seed = k.getLongOr("seed", 0L);
            o.x = k.getDoubleOr("x", s.x);
            o.z = k.getDoubleOr("z", s.z);
            o.groundY = k.getDoubleOr("ground", 64);
            o.topX = k.getDoubleOr("top_x", s.x);
            o.topZ = k.getDoubleOr("top_z", s.z);
            o.cloudBaseY = s.cloudBaseY;
            o.vx = k.getDoubleOr("vx", s.vx);
            o.vz = k.getDoubleOr("vz", s.vz);
            o.stage = TornadoStage.byId(k.getIntOr("stage", 0));
            o.stageTicks = k.getIntOr("stage_ticks", 0);
            o.stageDuration = Math.max(1, k.getIntOr("stage_duration", 400));
            o.age = k.getIntOr("age", 0);
            o.coreRadius = k.getDoubleOr("core_radius", 10);
            o.vMax = k.getDoubleOr("vmax", 30);
            o.peakVMax = k.getDoubleOr("peak_vmax", 50);
            o.peakCoreRadius = k.getDoubleOr("peak_core_radius", 12);
            o.lclDepth = k.getDoubleOr("lcl", 400);
            o.subVortices = k.getIntOr("sub_vortices", 0);
            o.ropeFactor = k.getDoubleOr("rope", 0);
            o.syncVortex();
            s.tornado = o;
        });
        return s;
    }
}
