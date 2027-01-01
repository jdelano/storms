package dev.storms.network;

import dev.storms.Storms;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * The ground under the stretch of coast where a tsunami or storm surge is worked out round a
 * player, as the server reads it: all of it when the stretch is set up ({@code full}, the grid's
 * heights row by row), or the columns that changed since (a wall knocked down, the ground
 * scoured). The client works the water out over the same ground, so it draws the same water the
 * server floods with. {@code ticks} is how long the server's water has run.
 */
public record CoastBedPayload(double originX, double originZ, int ticks, boolean full, int[] cells, short[] beds)
    implements CustomPacketPayload {
    public static final Type<CoastBedPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Storms.MODID, "coast_bed"));
    public static final StreamCodec<FriendlyByteBuf, CoastBedPayload> CODEC = StreamCodec.of(CoastBedPayload::write, CoastBedPayload::read);
    private static final int MAX = 1 << 16;

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void write(FriendlyByteBuf buf, CoastBedPayload p) {
        buf.writeDouble(p.originX);
        buf.writeDouble(p.originZ);
        buf.writeVarInt(p.ticks);
        buf.writeBoolean(p.full);
        buf.writeVarInt(p.beds.length);
        for (int k = 0; k < p.beds.length; k++) {
            if (!p.full) {
                buf.writeVarInt(p.cells[k]);
            }
            buf.writeShort(p.beds[k]);
        }
    }

    private static CoastBedPayload read(FriendlyByteBuf buf) {
        double ox = buf.readDouble();
        double oz = buf.readDouble();
        int ticks = buf.readVarInt();
        boolean full = buf.readBoolean();
        int n = Math.min(MAX, buf.readVarInt());
        int[] cells = new int[full ? 0 : n];
        short[] beds = new short[n];
        for (int k = 0; k < n; k++) {
            if (!full) {
                cells[k] = buf.readVarInt();
            }
            beds[k] = buf.readShort();
        }
        return new CoastBedPayload(ox, oz, ticks, full, cells, beds);
    }
}
