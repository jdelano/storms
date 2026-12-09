package dev.storms.network;

import dev.storms.Storms;
import dev.storms.sim.StormKind;
import dev.storms.sim.StormPhase;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoStage;
import dev.storms.sim.TornadoState;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server → client snapshot of all storms in the player's dimension (sent 10× per second). */
public record StormSyncPayload(List<StormState> storms) implements CustomPacketPayload {
    public static final Type<StormSyncPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Storms.MODID, "storm_sync"));
    public static final StreamCodec<FriendlyByteBuf, StormSyncPayload> CODEC = StreamCodec.of(StormSyncPayload::write, StormSyncPayload::read);
    private static final int MAX_STORMS = 64;

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void write(FriendlyByteBuf buf, StormSyncPayload payload) {
        List<StormState> list = payload.storms();
        int n = Math.min(MAX_STORMS, list.size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            StormState s = list.get(i);
            buf.writeVarInt(s.id);
            buf.writeByte(s.kind.ordinal());
            buf.writeLong(s.seed);
            buf.writeDouble(s.x);
            buf.writeDouble(s.z);
            buf.writeFloat((float) s.vx);
            buf.writeFloat((float) s.vz);
            buf.writeFloat((float) s.cloudBaseY);
            buf.writeFloat((float) s.radius);
            buf.writeFloat((float) s.intensity);
            buf.writeFloat((float) s.precipitation);
            buf.writeFloat((float) s.maxWind);
            buf.writeByte(s.phase.ordinal());
            buf.writeVarInt(s.age);
            buf.writeBoolean(s.tornadic);
            // Only so the radar agrees that a pinned storm is under no watch.
            buf.writeBoolean(s.pinned);
            TornadoState t = s.tornado;
            buf.writeBoolean(t != null);
            if (t != null) {
                buf.writeVarInt(t.id);
                buf.writeLong(t.seed);
                buf.writeDouble(t.x);
                buf.writeDouble(t.z);
                buf.writeFloat((float) t.groundY);
                buf.writeDouble(t.topX);
                buf.writeDouble(t.topZ);
                buf.writeFloat((float) t.vx);
                buf.writeFloat((float) t.vz);
                buf.writeByte(t.stage.ordinal());
                buf.writeVarInt(t.stageTicks);
                buf.writeVarInt(t.stageDuration);
                buf.writeVarInt(t.age);
                buf.writeFloat((float) t.coreRadius);
                buf.writeFloat((float) t.vMax);
                buf.writeFloat((float) t.peakVMax);
                buf.writeFloat((float) t.lclDepth);
                buf.writeByte(t.subVortices);
                buf.writeFloat((float) t.subVortexPhase);
                buf.writeFloat((float) t.ropeFactor);
            }
        }
    }

    private static StormSyncPayload read(FriendlyByteBuf buf) {
        int n = Math.min(MAX_STORMS, buf.readVarInt());
        List<StormState> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            StormState s = new StormState();
            s.id = buf.readVarInt();
            s.kind = StormKind.byId(buf.readByte());
            s.seed = buf.readLong();
            s.x = buf.readDouble();
            s.z = buf.readDouble();
            s.vx = buf.readFloat();
            s.vz = buf.readFloat();
            s.cloudBaseY = buf.readFloat();
            s.radius = buf.readFloat();
            s.intensity = buf.readFloat();
            s.precipitation = buf.readFloat();
            s.maxWind = buf.readFloat();
            s.phase = StormPhase.byId(buf.readByte());
            s.age = buf.readVarInt();
            s.tornadic = buf.readBoolean();
            s.pinned = buf.readBoolean();
            if (buf.readBoolean()) {
                TornadoState t = new TornadoState();
                t.id = buf.readVarInt();
                t.seed = buf.readLong();
                t.x = buf.readDouble();
                t.z = buf.readDouble();
                t.groundY = buf.readFloat();
                t.topX = buf.readDouble();
                t.topZ = buf.readDouble();
                t.vx = buf.readFloat();
                t.vz = buf.readFloat();
                t.stage = TornadoStage.byId(buf.readByte());
                t.stageTicks = buf.readVarInt();
                t.stageDuration = Math.max(1, buf.readVarInt());
                t.age = buf.readVarInt();
                t.coreRadius = buf.readFloat();
                t.vMax = buf.readFloat();
                t.peakVMax = buf.readFloat();
                t.lclDepth = buf.readFloat();
                t.subVortices = Math.max(0, Math.min(8, buf.readByte()));
                t.subVortexPhase = buf.readFloat();
                t.ropeFactor = buf.readFloat();
                t.cloudBaseY = s.cloudBaseY;
                t.syncVortex();
                s.tornado = t;
            }
            list.add(s);
        }
        return new StormSyncPayload(list);
    }
}
