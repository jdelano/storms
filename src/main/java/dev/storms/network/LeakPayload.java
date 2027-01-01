package dev.storms.network;

import dev.storms.Storms;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Where flood water is forcing its way through a wall: each block leaking, which way the water
 * comes out of it, how hard (0..1 straining, above 1 bursting as the block gives way) and how deep
 * the water stands over it, for drawing the jets.
 */
public record LeakPayload(List<Leak> leaks) implements CustomPacketPayload {
    public static final Type<LeakPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Storms.MODID, "leaks"));
    public static final StreamCodec<FriendlyByteBuf, LeakPayload> CODEC = StreamCodec.of(LeakPayload::write, LeakPayload::read);

    /** One leaking block: {@code dirX}, {@code dirZ} the way the water comes out (-1, 0, 1). */
    public record Leak(long pos, int dirX, int dirZ, float force, int head) {
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void write(FriendlyByteBuf buf, LeakPayload p) {
        buf.writeVarInt(p.leaks.size());
        for (Leak l : p.leaks) {
            buf.writeLong(l.pos);
            buf.writeByte((l.dirX + 1) * 3 + (l.dirZ + 1));
            buf.writeByte(Math.min(255, Math.round(l.force * 100.0F)));
            buf.writeByte(Math.min(255, Math.max(0, l.head)));
        }
    }

    private static LeakPayload read(FriendlyByteBuf buf) {
        int n = Math.min(4096, buf.readVarInt());
        List<Leak> leaks = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            long pos = buf.readLong();
            int d = buf.readUnsignedByte();
            float force = buf.readUnsignedByte() / 100.0F;
            int head = buf.readUnsignedByte();
            leaks.add(new Leak(pos, d / 3 - 1, d % 3 - 1, force, head));
        }
        return new LeakPayload(leaks);
    }
}
