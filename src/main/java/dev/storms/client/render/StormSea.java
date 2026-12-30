package dev.storms.client.render;

import dev.storms.client.ClientQuakes;
import dev.storms.client.ClientStormManager;
import dev.storms.physics.Noise;
import dev.storms.sim.Tsunami;
import dev.storms.sim.WindField;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

/**
 * The sea in a storm. Out in the wind, the open water around the player is drawn over with a
 * surface of its own (core/sea.fsh): heaving in steep, choppy waves running with the wind,
 * darker under the storm and glinting with the grey sky, broken by whitecaps and streaked with
 * foam blown along the wind, with surf where it meets the shore. A tsunami pouring ashore, or
 * the water it leaves behind, churns white. In calm weather the sea is Minecraft's own.
 */
final class StormSea {
    /** How far around the camera the sea is drawn, blocks. */
    private static final int RADIUS = 44;
    private static final int MAX_CELLS = (2 * RADIUS + 1) * (2 * RADIUS + 1);

    private final WindField field = new WindField();
    private final double[] wind = new double[3];
    private final int[] cellX = new int[MAX_CELLS];
    private final int[] cellZ = new int[MAX_CELLS];
    private final float[] cellY = new float[MAX_CELLS];
    private final float[] cellShore = new float[MAX_CELLS];
    private int cells;
    private int builtX = Integer.MIN_VALUE;
    private int builtZ;
    private long builtTick = Long.MIN_VALUE;
    private double roughness;
    private double churn;
    private double windDirX = 1.0;
    private double windDirZ;

    /** 0 for calm, 1 for a full storm: how rough the sea is drawn. */
    double roughness() {
        return Math.max(roughness, churn);
    }

    /** Once a tick: how hard the wind blows over the water near the camera, and whether a tsunami is churning it. */
    void tick(ClientLevel level, double camX, double camZ, long tick) {
        double target = 0.0;
        if (!ClientStormManager.storms().isEmpty()) {
            field.sample(ClientStormManager.storms(), camX, level.getSeaLevel() + 6.0, camZ, wind);
            double speed = Math.hypot(wind[0], wind[2]);
            target = Noise.smoothstep(7.0, 34.0, speed);
            if (speed > 0.5) {
                windDirX += (wind[0] / speed - windDirX) * 0.1;
                windDirZ += (wind[2] / speed - windDirZ) * 0.1;
            }
        }
        roughness += (target - roughness) * 0.03;
        double targetChurn = 0.0;
        for (Tsunami t : ClientQuakes.tsunamis()) {
            double d = Math.hypot(camX - t.x, camZ - t.z);
            double since = t.secondsSinceArrival(d, t.age);
            if (since > 0.0 && since < t.passTicks() / 20.0) {
                targetChurn = Math.max(targetChurn, 0.9);
            }
        }
        churn += (targetChurn - churn) * (targetChurn > churn ? 0.08 : 0.01);
    }

    /** Adds the sea around the camera to {@code out}, if it's rough enough to show. */
    void build(MeshBuffer out, ClientLevel level, double camX, double camY, double camZ, long tick, double time) {
        double rough = roughness();
        if (rough < 0.03) {
            return;
        }
        int cx = (int) Math.floor(camX);
        int cz = (int) Math.floor(camZ);
        if (Math.abs(cx - builtX) > 2 || Math.abs(cz - builtZ) > 2 || tick - builtTick > 20) {
            collect(level, cx, cz);
            builtX = cx;
            builtZ = cz;
            builtTick = tick;
        }
        double len = Math.max(1e-3, Math.hypot(windDirX, windDirZ));
        float wr = (float) (0.5 + 0.5 * windDirX / len);
        float wg = (float) (0.5 + 0.5 * windDirZ / len);
        float wb = (float) rough;
        double flow = (time % 4000.0);
        float foamBoost = (float) churn;
        for (int i = 0; i < cells; i++) {
            int x = cellX[i];
            int z = cellZ[i];
            double y = cellY[i];
            double dx = x + 0.5 - camX;
            double dz = z + 0.5 - camZ;
            // Fading out toward the edge of the drawn patch, so it has no hard border.
            float edge = (float) (1.0 - Noise.smoothstep(RADIUS - 10.0, RADIUS, Math.sqrt(dx * dx + dz * dz)));
            if (edge <= 0.0F) {
                continue;
            }
            float shore = cellShore[i];
            corner(out, x, y, z, camX, camY, camZ, wr, wg, wb, edge, shore, foamBoost, flow);
            corner(out, x + 1, y, z, camX, camY, camZ, wr, wg, wb, edge, shore, foamBoost, flow);
            corner(out, x + 1, y, z + 1, camX, camY, camZ, wr, wg, wb, edge, shore, foamBoost, flow);
            corner(out, x, y, z + 1, camX, camY, camZ, wr, wg, wb, edge, shore, foamBoost, flow);
        }
    }

    private static void corner(MeshBuffer out, int x, double y, int z, double camX, double camY, double camZ,
                               float wr, float wg, float wb, float alpha, float shore, float foamBoost, double flow) {
        // World x, z (wrapped, for the waves and the foam) in UV0; the wind and roughness in the
        // colour; the shore and a tsunami's churn in the normal; seconds in UV1.
        out.vertex(x - camX, y - camY, z - camZ, Math.floorMod(x, 2048), Math.floorMod(z, 2048), wr, wg, wb, alpha,
            shore, foamBoost, 0.0, 0, flow);
    }

    /** The patch's columns: the water surface's block, or {@link #DRY} where the top isn't open water. */
    private static final int SIZE = 2 * RADIUS + 1 + 6;
    private static final int DRY = Integer.MIN_VALUE;
    private final int[] grid = new int[SIZE * SIZE];
    private final float[] heights = new float[SIZE * SIZE];

    /**
     * Finds the open water around the camera (columns whose top is water, under the open sky),
     * and how near each is to the shore, in one pass over the patch and a margin round it.
     */
    private void collect(ClientLevel level, int cx, int cz) {
        cells = 0;
        int half = SIZE / 2;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int gz = 0; gz < SIZE; gz++) {
            for (int gx = 0; gx < SIZE; gx++) {
                int x = cx + gx - half;
                int z = cz + gz - half;
                int i = gz * SIZE + gx;
                grid[i] = DRY;
                if (!level.hasChunk(x >> 4, z >> 4)) {
                    continue;
                }
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
                pos.set(x, top, z);
                FluidState fluid = level.getFluidState(pos);
                if (fluid.is(FluidTags.WATER) && level.getFluidState(pos.above()).isEmpty()) {
                    grid[i] = top;
                    heights[i] = top + fluid.getHeight(level, pos);
                }
            }
        }
        for (int dz = -RADIUS; dz <= RADIUS; dz++) {
            for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                if (dx * dx + dz * dz > RADIUS * RADIUS) {
                    continue;
                }
                int gx = dx + half;
                int gz = dz + half;
                int i = gz * SIZE + gx;
                if (grid[i] == DRY) {
                    continue;
                }
                cellX[cells] = cx + dx;
                cellZ[cells] = cz + dz;
                cellY[cells] = heights[i];
                cellShore[cells] = shore(gx, gz, grid[i]);
                cells++;
            }
        }
    }

    /** How near a water column is to the shore: 1 beside land (or higher water), fading out over three blocks. */
    private float shore(int gx, int gz, int top) {
        for (int r = 1; r <= 3; r++) {
            for (int k = -r; k <= r; k++) {
                if (land(gx + k, gz - r, top) || land(gx + k, gz + r, top) || land(gx - r, gz + k, top) || land(gx + r, gz + k, top)) {
                    return 1.0F - (r - 1) / 3.0F;
                }
            }
        }
        return 0.0F;
    }

    private boolean land(int gx, int gz, int top) {
        if (gx < 0 || gz < 0 || gx >= SIZE || gz >= SIZE) {
            return false;
        }
        int g = grid[gz * SIZE + gx];
        return g == DRY || g > top;
    }
}
