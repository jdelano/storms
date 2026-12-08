package dev.storms.server;

import net.minecraft.server.level.ServerLevel;

/** Checks that blocks are in loaded chunks before touching them. */
final class LoadedChunks {
    private LoadedChunks() {
    }

    /**
     * Whether the chunk is loaded and ready. {@code ServerLevel.hasChunk} also says yes for a chunk
     * that is still being generated, and reading a block there makes the server wait for it.
     */
    static boolean has(ServerLevel level, int cx, int cz) {
        return level.getChunkSource().getChunkNow(cx, cz) != null;
    }

    /**
     * Whether the column at (x, z) and the columns beside it are all in loaded chunks. Changing a
     * block with neighbour updates reads the blocks beside it, and reading a block in a chunk that
     * isn't loaded makes the server load (or generate) that chunk then and there, which can stall
     * it for a long time. At the edge of the loaded world, change blocks without updates, or not
     * at all.
     */
    static boolean around(ServerLevel level, int x, int z) {
        int cx = x >> 4;
        int cz = z >> 4;
        if (!has(level, cx, cz)) {
            return false;
        }
        int lx = x & 15;
        int lz = z & 15;
        return (lx != 0 || has(level, cx - 1, cz)) && (lx != 15 || has(level, cx + 1, cz))
            && (lz != 0 || has(level, cx, cz - 1)) && (lz != 15 || has(level, cx, cz + 1));
    }
}
