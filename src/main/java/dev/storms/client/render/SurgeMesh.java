package dev.storms.client.render;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * A hurricane's storm surge flooding the land, drawn as the same muddy, churning torrent as a
 * tsunami's (see {@link CoastMesh} and the coast shaders) over the real flood water, instead of
 * the blocky water under it: every water surface standing above the sea's level round the player,
 * looked at every few ticks, two blocks at a time.
 */
final class SurgeMesh {
    private static final int HALF = 48;
    private static final int N = HALF * 2;
    private final float[] top = new float[N * N];
    private long scanned = -1000L;
    private int cornerX;
    private int cornerZ;
    private int quads;

    int quads() {
        return quads;
    }

    void build(MeshBuffer out, ClientLevel level, double camX, double camY, double camZ) {
        long now = level.getGameTime();
        int sea = level.getSeaLevel();
        if (now - scanned >= 4 || now < scanned) {
            scanned = now;
            cornerX = ((int) Math.floor(camX) >> 1 << 1) - HALF * 2;
            cornerZ = ((int) Math.floor(camZ) >> 1 << 1) - HALF * 2;
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (int j = 0; j < N; j++) {
                for (int i = 0; i < N; i++) {
                    int x = cornerX + i * 2 + 1;
                    int z = cornerZ + j * 2 + 1;
                    float t = Float.NaN;
                    if (level.hasChunk(x >> 4, z >> 4)) {
                        int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                        if (h > sea) {
                            p.set(x, h - 1, z);
                            BlockState state = level.getBlockState(p);
                            if (state.getFluidState().is(FluidTags.WATER)) {
                                t = (float) (h - 1 + state.getFluidState().getHeight(level, p) + 0.03);
                            }
                        }
                    }
                    top[j * N + i] = t;
                }
            }
        }
        quads = 0;
        double ox = Math.floor(cornerX / 512.0) * 512.0;
        double oz = Math.floor(cornerZ / 512.0) * 512.0;
        for (int j = 0; j < N; j++) {
            for (int i = 0; i < N; i++) {
                float t = top[j * N + i];
                if (Float.isNaN(t)) {
                    continue;
                }
                double x0 = cornerX + i * 2;
                double z0 = cornerZ + j * 2;
                double x1 = x0 + 2;
                double z1 = z0 + 2;
                // Whiter where it's shallow, at the flood's edges and over walls.
                boolean edge = i == 0 || j == 0 || i == N - 1 || j == N - 1 || Float.isNaN(top[j * N + i - 1]) || Float.isNaN(top[j * N + i + 1])
                    || Float.isNaN(top[(j - 1) * N + i]) || Float.isNaN(top[(j + 1) * N + i]);
                float foam = edge ? 0.45F : 0.12F;
                double y = t - camY;
                out.vertex(x0 - camX, y, z0 - camZ, x0 - ox, z0 - oz, foam, 1.0F, 0.25F, 1.0F, 0, 1, 0, 0, 0);
                out.vertex(x0 - camX, y, z1 - camZ, x0 - ox, z1 - oz, foam, 1.0F, 0.25F, 1.0F, 0, 1, 0, 0, 0);
                out.vertex(x1 - camX, y, z1 - camZ, x1 - ox, z1 - oz, foam, 1.0F, 0.25F, 1.0F, 0, 1, 0, 0, 0);
                out.vertex(x1 - camX, y, z0 - camZ, x1 - ox, z0 - oz, foam, 1.0F, 0.25F, 1.0F, 0, 1, 0, 0, 0);
                quads++;
            }
        }
    }
}
