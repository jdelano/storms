package dev.storms.network;

import dev.storms.Storms;
import dev.storms.sim.Meteor;
import dev.storms.sim.Sinkhole;
import dev.storms.sim.Slide;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server → client: the meteors, landslides, avalanches and sinkholes in the player's dimension.
 * Sent when one starts or strikes, and twice a second while any is under way; the client runs
 * them on between updates.
 */
public record HazardSyncPayload(List<Meteor> meteors, List<Slide> slides, List<Sinkhole> sinkholes) implements CustomPacketPayload {
    public static final Type<HazardSyncPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Storms.MODID, "hazard_sync"));
    public static final StreamCodec<FriendlyByteBuf, HazardSyncPayload> CODEC = StreamCodec.of(HazardSyncPayload::write, HazardSyncPayload::read);

    public static HazardSyncPayload empty() {
        return new HazardSyncPayload(List.of(), List.of(), List.of());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void write(FriendlyByteBuf buf, HazardSyncPayload p) {
        buf.writeVarInt(p.meteors().size());
        for (Meteor m : p.meteors()) {
            buf.writeVarInt(m.id);
            buf.writeLong(m.seed);
            buf.writeFloat((float) m.size);
            buf.writeDouble(m.x);
            buf.writeDouble(m.y);
            buf.writeDouble(m.z);
            buf.writeDouble(m.sx);
            buf.writeDouble(m.sy);
            buf.writeDouble(m.sz);
            buf.writeInt(m.age);
            buf.writeBoolean(m.ocean);
            buf.writeBoolean(m.fragment);
        }
        buf.writeVarInt(p.slides().size());
        for (Slide s : p.slides()) {
            buf.writeVarInt(s.id);
            buf.writeLong(s.seed);
            buf.writeByte(s.kind.ordinal());
            buf.writeFloat((float) s.width);
            buf.writeFloat((float) s.front);
            buf.writeVarInt(s.age);
            buf.writeVarInt(s.stoppedFor);
            buf.writeVarInt(s.count);
            for (int i = 0; i < s.count; i++) {
                buf.writeFloat((float) s.xs[i]);
                buf.writeFloat((float) s.zs[i]);
                buf.writeShort((int) Math.round(s.ys[i]));
                buf.writeByte(Math.min(255, Math.round(s.widths[i] * 4.0F)));
                buf.writeByte(Math.min(255, Math.round(s.speeds[i] * 50.0F)));
            }
        }
        buf.writeVarInt(p.sinkholes().size());
        for (Sinkhole h : p.sinkholes()) {
            buf.writeVarInt(h.id);
            buf.writeLong(h.seed);
            buf.writeDouble(h.x);
            buf.writeDouble(h.z);
            buf.writeVarInt(h.surfaceY);
            buf.writeFloat((float) h.radius);
            buf.writeVarInt(h.age);
            buf.writeBoolean(h.flooded);
        }
    }

    private static HazardSyncPayload read(FriendlyByteBuf buf) {
        int n = Math.min(64, buf.readVarInt());
        List<Meteor> meteors = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int id = buf.readVarInt();
            long seed = buf.readLong();
            double size = buf.readFloat();
            Meteor m = new Meteor(id, seed, size, buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble());
            m.age = buf.readInt();
            m.ocean = buf.readBoolean();
            m.fragment = buf.readBoolean();
            meteors.add(m);
        }
        n = Math.min(16, buf.readVarInt());
        List<Slide> slides = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int id = buf.readVarInt();
            long seed = buf.readLong();
            Slide.Kind kind = Slide.Kind.values()[Math.min(1, buf.readByte())];
            Slide s = new Slide(id, seed, kind, buf.readFloat());
            s.front = buf.readFloat();
            s.age = buf.readVarInt();
            s.stoppedFor = buf.readVarInt();
            s.count = Math.min(Slide.MAX_POINTS, buf.readVarInt());
            for (int k = 0; k < s.count; k++) {
                s.xs[k] = buf.readFloat();
                s.zs[k] = buf.readFloat();
                s.ys[k] = buf.readShort();
                s.widths[k] = buf.readUnsignedByte() / 4.0F;
                s.speeds[k] = buf.readUnsignedByte() / 50.0F;
            }
            slides.add(s);
        }
        n = Math.min(16, buf.readVarInt());
        List<Sinkhole> holes = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int id = buf.readVarInt();
            long seed = buf.readLong();
            double x = buf.readDouble();
            double z = buf.readDouble();
            int y = buf.readVarInt();
            Sinkhole h = new Sinkhole(id, seed, x, z, y, buf.readFloat());
            h.age = buf.readVarInt();
            h.flooded = buf.readBoolean();
            holes.add(h);
        }
        return new HazardSyncPayload(meteors, slides, holes);
    }
}
