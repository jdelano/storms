package dev.storms.network;

import dev.storms.Storms;
import dev.storms.sim.Volcano;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server → client: the volcanoes in the player's dimension, with their lava flows (the paths the
 * lava takes and how far the fronts have got) and pyroclastic flows. Sent twice a second while
 * there's one.
 */
public record VolcanoSyncPayload(List<Volcano> volcanoes, List<Double> windX, List<Double> windZ) implements CustomPacketPayload {
    public static final Type<VolcanoSyncPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Storms.MODID, "volcano_sync"));
    public static final StreamCodec<FriendlyByteBuf, VolcanoSyncPayload> CODEC = StreamCodec.of(VolcanoSyncPayload::write, VolcanoSyncPayload::read);

    public static VolcanoSyncPayload empty() {
        return new VolcanoSyncPayload(List.of(), List.of(), List.of());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void write(FriendlyByteBuf buf, VolcanoSyncPayload payload) {
        buf.writeVarInt(payload.volcanoes().size());
        for (int i = 0; i < payload.volcanoes().size(); i++) {
            Volcano v = payload.volcanoes().get(i);
            buf.writeVarInt(v.id);
            buf.writeLong(v.seed);
            buf.writeDouble(v.x);
            buf.writeDouble(v.z);
            buf.writeVarInt(v.baseY);
            buf.writeVarInt(v.summitY);
            buf.writeFloat((float) v.baseRadius);
            buf.writeFloat((float) v.calderaRadius);
            buf.writeBoolean(v.builds);
            buf.writeByte(v.phase.ordinal());
            buf.writeVarInt(v.phaseTicks);
            buf.writeVarInt(v.age);
            buf.writeFloat((float) (double) payload.windX().get(i));
            buf.writeFloat((float) (double) payload.windZ().get(i));
            buf.writeVarInt(v.flows.size());
            for (Volcano.LavaFlow f : v.flows) {
                buf.writeFloat((float) f.angle);
                buf.writeLong(f.seed);
                buf.writeFloat((float) f.front);
                buf.writeVarInt(f.stoppedFor);
                buf.writeBoolean(f.reachedWater);
                // The path only as far as the front (and a little beyond, to draw it creeping on).
                int n = Math.min(f.count, (int) f.front + 3);
                buf.writeVarInt(n);
                for (int k = 0; k < n; k++) {
                    buf.writeFloat((float) f.xs[k]);
                    buf.writeFloat((float) f.zs[k]);
                    buf.writeShort((int) Math.round(f.ys[k]));
                    buf.writeByte(Math.min(255, Math.round(f.widths[k] * 16.0F)));
                }
            }
            buf.writeVarInt(v.pyroclastic.size());
            for (Volcano.Pyroclastic p : v.pyroclastic) {
                buf.writeFloat((float) p.angle);
                buf.writeVarInt(p.start);
                buf.writeFloat((float) p.speed);
                buf.writeFloat((float) p.reach);
                buf.writeFloat((float) p.spread);
            }
        }
    }

    private static VolcanoSyncPayload read(FriendlyByteBuf buf) {
        int n = Math.min(8, buf.readVarInt());
        List<Volcano> out = new ArrayList<>(n);
        List<Double> wx = new ArrayList<>(n);
        List<Double> wz = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int id = buf.readVarInt();
            long seed = buf.readLong();
            double x = buf.readDouble();
            double z = buf.readDouble();
            int baseY = buf.readVarInt();
            int summitY = buf.readVarInt();
            double baseRadius = buf.readFloat();
            double calderaRadius = buf.readFloat();
            boolean builds = buf.readBoolean();
            Volcano v = new Volcano(id, seed, x, z, baseY, summitY, baseRadius, calderaRadius, builds);
            v.phase = Volcano.Phase.values()[Math.min(Volcano.Phase.values().length - 1, buf.readByte())];
            v.phaseTicks = buf.readVarInt();
            v.age = buf.readVarInt();
            wx.add((double) buf.readFloat());
            wz.add((double) buf.readFloat());
            int flows = Math.min(Volcano.MAX_FLOWS, buf.readVarInt());
            for (int k = 0; k < flows; k++) {
                double angle = buf.readFloat();
                long fs = buf.readLong();
                double front = buf.readFloat();
                int stopped = buf.readVarInt();
                boolean water = buf.readBoolean();
                int count = Math.min(Volcano.MAX_FLOW_POINTS, buf.readVarInt());
                Volcano.LavaFlow f = new Volcano.LavaFlow(k, angle, fs, count, front, stopped);
                f.reachedWater = water;
                for (int j = 0; j < count; j++) {
                    f.xs[j] = buf.readFloat();
                    f.zs[j] = buf.readFloat();
                    f.ys[j] = buf.readShort();
                    f.widths[j] = buf.readUnsignedByte() / 16.0F;
                }
                v.flows.add(f);
            }
            int pyro = Math.min(16, buf.readVarInt());
            for (int k = 0; k < pyro; k++) {
                v.pyroclastic.add(new Volcano.Pyroclastic(buf.readFloat(), buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat()));
            }
            out.add(v);
        }
        return new VolcanoSyncPayload(out, wx, wz);
    }
}
