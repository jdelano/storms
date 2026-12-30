package dev.storms.network;

import dev.storms.Storms;
import dev.storms.sim.Wildfire;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Server → client: the wildfires in the player's dimension, as the cells that are burning or
 * still smoking after rain put them out. Sent twice a second while there's a fire.
 */
public record FireSyncPayload(List<Fire> fires) implements CustomPacketPayload {
    public static final Type<FireSyncPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Storms.MODID, "fire_sync"));
    public static final StreamCodec<FriendlyByteBuf, FireSyncPayload> CODEC = StreamCodec.of(FireSyncPayload::write, FireSyncPayload::read);
    private static final int MAX_CELLS = 2400;

    /** A burning (or smoking) cell: where, the ground's height, how hard it burns or smokes, how much is crowns. */
    public record Cell(int cx, int cz, int top, float heat, float crown, float smoke) {
    }

    /** A fire, with the wind driving it (m/s). */
    public record Fire(int id, long seed, int burned, float windX, float windZ, List<Cell> cells) {
    }

    public static FireSyncPayload of(List<Wildfire> fires) {
        List<Fire> out = new ArrayList<>(fires.size());
        int budget = MAX_CELLS;
        for (Wildfire f : fires) {
            List<Cell> cells = new ArrayList<>();
            for (long k : f.burning()) {
                if (budget-- <= 0) {
                    break;
                }
                Wildfire.Cell c = f.cells().get(k);
                cells.add(new Cell(Wildfire.keyX(k), Wildfire.keyZ(k), c.top, c.intensity(), c.crown, 0.0F));
            }
            for (long k : f.smoking()) {
                if (budget-- <= 0) {
                    break;
                }
                Wildfire.Cell c = f.cells().get(k);
                cells.add(new Cell(Wildfire.keyX(k), Wildfire.keyZ(k), c.top, 0.0F, c.crown, c.smoking()));
            }
            out.add(new Fire(f.id, f.seed, f.burnedCount(), (float) f.windX, (float) f.windZ, cells));
        }
        return new FireSyncPayload(out);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void write(FriendlyByteBuf buf, FireSyncPayload payload) {
        buf.writeVarInt(payload.fires().size());
        for (Fire f : payload.fires()) {
            buf.writeVarInt(f.id());
            buf.writeLong(f.seed());
            buf.writeVarInt(f.burned());
            buf.writeFloat(f.windX());
            buf.writeFloat(f.windZ());
            buf.writeVarInt(f.cells().size());
            for (Cell c : f.cells()) {
                buf.writeInt(c.cx());
                buf.writeInt(c.cz());
                buf.writeShort(c.top());
                buf.writeByte(Math.round(Math.min(1.0F, c.heat()) * 255));
                buf.writeByte(Math.round(Math.min(1.0F, c.crown()) * 255));
                buf.writeByte(Math.round(Math.min(1.0F, c.smoke()) * 255));
            }
        }
    }

    private static FireSyncPayload read(FriendlyByteBuf buf) {
        int n = Math.min(16, buf.readVarInt());
        List<Fire> fires = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int id = buf.readVarInt();
            long seed = buf.readLong();
            int burned = buf.readVarInt();
            float windX = buf.readFloat();
            float windZ = buf.readFloat();
            int m = Math.min(MAX_CELLS, buf.readVarInt());
            List<Cell> cells = new ArrayList<>(m);
            for (int j = 0; j < m; j++) {
                cells.add(new Cell(buf.readInt(), buf.readInt(), buf.readShort(), buf.readUnsignedByte() / 255.0F,
                    buf.readUnsignedByte() / 255.0F, buf.readUnsignedByte() / 255.0F));
            }
            fires.add(new Fire(id, seed, burned, windX, windZ, cells));
        }
        return new FireSyncPayload(fires);
    }
}
