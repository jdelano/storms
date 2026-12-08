package dev.storms.network;

import dev.storms.Storms;
import dev.storms.sim.Earthquake;
import dev.storms.sim.Tsunami;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server → client snapshot of the earthquakes shaking and tsunamis running in the player's dimension. */
public record QuakeSyncPayload(List<Earthquake> quakes, List<Tsunami> tsunamis) implements CustomPacketPayload {
    public static final Type<QuakeSyncPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Storms.MODID, "quake_sync"));
    public static final StreamCodec<FriendlyByteBuf, QuakeSyncPayload> CODEC = StreamCodec.of(QuakeSyncPayload::write, QuakeSyncPayload::read);
    private static final int MAX = 32;

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void write(FriendlyByteBuf buf, QuakeSyncPayload payload) {
        int n = Math.min(MAX, payload.quakes().size());
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            Earthquake q = payload.quakes().get(i);
            buf.writeVarInt(q.id);
            buf.writeLong(q.seed);
            buf.writeDouble(q.x);
            buf.writeDouble(q.z);
            buf.writeFloat((float) q.magnitude);
            buf.writeFloat((float) q.strike);
            buf.writeVarInt(q.age);
            buf.writeFloat((float) q.ruptureFront);
        }
        int m = Math.min(MAX, payload.tsunamis().size());
        buf.writeVarInt(m);
        for (int i = 0; i < m; i++) {
            Tsunami t = payload.tsunamis().get(i);
            buf.writeVarInt(t.id);
            buf.writeLong(t.seed);
            buf.writeDouble(t.x);
            buf.writeDouble(t.z);
            buf.writeFloat((float) t.height);
            buf.writeVarInt(t.age);
        }
    }

    private static QuakeSyncPayload read(FriendlyByteBuf buf) {
        int n = Math.min(MAX, buf.readVarInt());
        List<Earthquake> quakes = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            Earthquake q = new Earthquake(buf.readVarInt(), buf.readLong(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat());
            q.age = buf.readVarInt();
            q.ruptureFront = buf.readFloat();
            quakes.add(q);
        }
        int m = Math.min(MAX, buf.readVarInt());
        List<Tsunami> tsunamis = new ArrayList<>(m);
        for (int i = 0; i < m; i++) {
            Tsunami t = new Tsunami(buf.readVarInt(), buf.readLong(), buf.readDouble(), buf.readDouble(), buf.readFloat());
            t.age = buf.readVarInt();
            tsunamis.add(t);
        }
        return new QuakeSyncPayload(quakes, tsunamis);
    }
}
