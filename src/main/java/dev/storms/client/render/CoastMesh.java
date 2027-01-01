package dev.storms.client.render;

import dev.storms.physics.Noise;
import dev.storms.sim.CoastWater;
import dev.storms.sim.ShallowWater;

/**
 * A tsunami's water drawn from the simulation of it (see {@link CoastWater}): one smooth surface
 * over every column of it that differs from the calm sea, raised, drawn back or running over the
 * land, each corner at the height the water stands at around it. Where real water blocks stand
 * under it (a flood) it rides just above their tops. It carries to the shader how much white
 * water there is (steep, breaking fronts and fast, shallow flow), how muddy it is (over the land),
 * how fast it runs and which way, and how deep it is.
 */
final class CoastMesh {
    private float[] corner = new float[0];
    private float[] foamAt = new float[0];
    private float[] foamCorner = new float[0];
    /** The top of real flood water over each land column (NaN where there's none), looked at every few ticks. */
    private float[] realTop = new float[0];
    private long scanned = -1000L;
    private int quads;
    /** For tests: real flood water columns left uncovered last frame, and why. */
    String uncovered = "";

    int quads() {
        return quads;
    }

    void build(MeshBuffer out, net.minecraft.client.multiplayer.ClientLevel level, CoastWater coast, float partial, double camX, double camY,
               double camZ) {
        ShallowWater w = coast.water;
        int nx = w.nx;
        int nz = w.nz;
        double sea = w.sea;
        // The surface at each corner: the mean over the wet columns round it.
        if (corner.length != (nx + 1) * (nz + 1)) {
            corner = new float[(nx + 1) * (nz + 1)];
        }
        for (int j = 0; j <= nz; j++) {
            for (int i = 0; i <= nx; i++) {
                double sum = 0.0;
                int n = 0;
                for (int dj = -1; dj <= 0; dj++) {
                    for (int di = -1; di <= 0; di++) {
                        int ci = i + di;
                        int cj = j + dj;
                        if (ci < 0 || cj < 0 || ci >= nx || cj >= nz) {
                            continue;
                        }
                        float d = w.depth(ci, cj, partial);
                        if (d > ShallowWater.DRY) {
                            sum += w.bed(ci, cj) + d;
                            n++;
                        }
                    }
                }
                corner[j * (nx + 1) + i] = n == 0 ? Float.NaN : (float) (sum / n);
            }
        }
        double[] vel = new double[2];
        if (foamAt.length != nx * nz) {
            foamAt = new float[nx * nz];
            realTop = new float[nx * nz];
            foamCorner = new float[(nx + 1) * (nz + 1)];
            scanned = -1000L;
        }
        for (int j = 0; j < nz; j++) {
            for (int i = 0; i < nx; i++) {
                foamAt[j * nx + i] = foam(w, i, j, partial, sea, vel);
            }
        }
        for (int j = 0; j <= nz; j++) {
            for (int i = 0; i <= nx; i++) {
                float sum = 0.0F;
                int n = 0;
                for (int dj = -1; dj <= 0; dj++) {
                    for (int di = -1; di <= 0; di++) {
                        int ci = i + di;
                        int cj = j + dj;
                        if (ci >= 0 && cj >= 0 && ci < nx && cj < nz) {
                            sum += foamAt[cj * nx + ci];
                            n++;
                        }
                    }
                }
                foamCorner[j * (nx + 1) + i] = n == 0 ? 0.0F : sum / n;
            }
        }
        long now = level.getGameTime();
        if (now - scanned >= 3 || now < scanned) {
            scanned = now;
            for (int j = 0; j < nz; j++) {
                for (int i = 0; i < nx; i++) {
                    // The highest real water in any of the cell's columns.
                    double top = Double.NEGATIVE_INFINITY;
                    if (w.bed(i, j) >= sea - 7.0) {
                        double bx = w.originX + i * ShallowWater.CELL;
                        double bz = w.originZ + j * ShallowWater.CELL;
                        for (int c = 0; c < 4; c++) {
                            top = Math.max(top, realWaterTop(level, bx + 0.5 + (c & 1), bz + 0.5 + (c >> 1), sea));
                        }
                    }
                    realTop[j * nx + i] = top == Double.NEGATIVE_INFINITY ? Float.NaN : (float) top;
                }
            }
        }
        quads = 0;
        int skippedSea = 0;
        int realNoScan = 0;
        int realTotal = 0;
        for (int c = 0; c < nx * nz; c++) {
            if (!Float.isNaN(realTop[c])) {
                realTotal++;
            }
        }
        int edge = ShallowWater.SPONGE / 2;
        double ox = Math.floor(w.originX / 512.0) * 512.0;
        double oz = Math.floor(w.originZ / 512.0) * 512.0;
        for (int j = edge; j < nz - edge; j++) {
            for (int i = edge; i < nx - edge; i++) {
                float d = w.depth(i, j, partial);
                float real = realTop[j * nx + i];
                if (d <= ShallowWater.DRY) {
                    if (!Float.isNaN(real)) {
                        // Real flood water this run of the water has dry: drawn as the same torrent.
                        flat(out, w, i, j, real, (float) Math.max(0.15, foamAt[j * nx + i]), camX, camY, camZ);
                    }
                    continue;
                }
                double bed = w.bed(i, j);
                double s = bed + d;
                boolean land = bed >= sea - 0.5;
                // Over the sea, only where it differs from the calm sea the blocks already show;
                // a drawn-back sea only over the shallows, where the server bares the bottom.
                if (!land && !Float.isNaN(real)) {
                    skippedSea++;
                }
                if (!land && Math.abs(s - sea) < 0.04 && Float.isNaN(real)) {
                    continue;
                }
                if (!land && s < sea && bed < sea - 7.0) {
                    continue;
                }
                w.velocity(i, j, vel);
                double speed = Math.hypot(vel[0], vel[1]);
                // 0 over deep sea, 0.6 over the shelf, 1 over the land: how stirred up and muddy.
                float mud = (float) (land ? 1.0 : Noise.smoothstep(-8.0, -1.0, bed - sea) * 0.6);
                float fast = (float) Noise.clamp(speed / 0.7, 0.0, 1.0);
                float angle = (float) Math.floorMod((long) Math.round(Math.atan2(vel[1], vel[0]) * 8.0), 51L) / 8.0F;
                double x0 = w.originX + i * ShallowWater.CELL;
                double z0 = w.originZ + j * ShallowWater.CELL;
                double x1 = x0 + ShallowWater.CELL;
                double z1 = z0 + ShallowWater.CELL;
                double h00 = height(i, j, nx, s, sea);
                double h10 = height(i + 1, j, nx, s, sea);
                double h11 = height(i + 1, j + 1, nx, s, sea);
                double h01 = height(i, j + 1, nx, s, sea);
                if (s > sea - 0.1) {
                    // Over real flood water (the server's water may stand a little differently
                    // from this one's, and spills), ride just above the water blocks' tops: each
                    // corner over the highest of the cells that meet there, so no water shows
                    // between them.
                    h00 = Math.max(h00, realAround(i, j, nx, nz));
                    h10 = Math.max(h10, realAround(i + 1, j, nx, nz));
                    h11 = Math.max(h11, realAround(i + 1, j + 1, nx, nz));
                    h01 = Math.max(h01, realAround(i, j + 1, nx, nz));
                }
                // The normal from the surface's slope across the column.
                double gx = ((h10 + h11) - (h00 + h01)) * 0.5 / ShallowWater.CELL;
                double gz = ((h01 + h11) - (h00 + h10)) * 0.5 / ShallowWater.CELL;
                double nl = Math.sqrt(gx * gx + 1.0 + gz * gz);
                float nxv = (float) (-gx / nl);
                float nyv = (float) (1.0 / nl);
                float nzv = (float) (-gz / nl);
                // Over the sea it fades into the calm sea the blocks show as it comes back to its
                // level, so there's no edge where it stops.
                // Over real flood water it's solid, hiding the blocks.
                double seen = Float.isNaN(real) ? d : Math.max(d, 1.0);
                float a00 = shown(h00, sea, land, seen);
                float a01 = shown(h01, sea, land, seen);
                float a11 = shown(h11, sea, land, seen);
                float a10 = shown(h10, sea, land, seen);
                int cw = nx + 1;
                float f00 = foamCorner[j * cw + i];
                float f01 = foamCorner[(j + 1) * cw + i];
                float f11 = foamCorner[(j + 1) * cw + i + 1];
                float f10 = foamCorner[j * cw + i + 1];
                double near = Math.hypot(x0 + 1.0 - camX, z0 + 1.0 - camZ);
                // Close by, in quarters: smoother, and the foam follows the water more finely.
                int split = near < 28.0 ? 2 : 1;
                for (int sj = 0; sj < split; sj++) {
                    for (int si = 0; si < split; si++) {
                        double u0 = (double) si / split;
                        double u1 = (double) (si + 1) / split;
                        double v0 = (double) sj / split;
                        double v1 = (double) (sj + 1) / split;
                        quad(out, x0, z0, ox, oz, camX, camY, camZ, u0, u1, v0, v1, h00, h10, h11, h01, f00, f10, f11, f01, a00, a10, a11, a01,
                            mud, fast, nxv, nyv, nzv, angle);
                    }
                }
                quads++;
                if (Float.isNaN(real) && s > sea + 0.5) {
                    realNoScan++;
                }
                if (land) {
                    skirts(out, w, i, j, Math.min(Math.min(h00, h01), Math.min(h10, h11)), foamAt[j * nx + i], ox, oz, camX, camY, camZ);
                }
            }
        }
        uncovered = "real water columns " + realTotal + ", of them over sea columns " + skippedSea + "; raised water with no real water seen "
            + realNoScan;
    }

    /**
     * Where the flood ends against dry ground lower than its surface, a face of muddy water down to
     * the ground: the front of the water, hiding the sides of the water blocks under it.
     */
    private void skirts(MeshBuffer out, ShallowWater w, int i, int j, double top, float foam, double ox, double oz, double camX, double camY,
                        double camZ) {
        int nx = w.nx;
        for (int k = 0; k < 4; k++) {
            int ni = i + (k == 0 ? 1 : k == 1 ? -1 : 0);
            int nj = j + (k == 2 ? 1 : k == 3 ? -1 : 0);
            if (ni < 0 || nj < 0 || ni >= nx || nj >= w.nz) {
                continue;
            }
            if (w.depth(ni, nj) > ShallowWater.DRY || !Float.isNaN(realTop[nj * nx + ni])) {
                continue;
            }
            double bottom = Math.max(w.bed(i, j), w.bed(ni, nj)) - 0.05;
            if (top - bottom < 0.15) {
                continue;
            }
            double x0 = w.originX + i * ShallowWater.CELL;
            double z0 = w.originZ + j * ShallowWater.CELL;
            double ax;
            double az;
            double bx;
            double bz;
            if (k == 0) {
                ax = x0 + ShallowWater.CELL;
                az = z0;
                bx = ax;
                bz = z0 + ShallowWater.CELL;
            } else if (k == 1) {
                ax = x0;
                az = z0 + ShallowWater.CELL;
                bx = x0;
                bz = z0;
            } else if (k == 2) {
                ax = x0 + ShallowWater.CELL;
                az = z0 + ShallowWater.CELL;
                bx = x0;
                bz = az;
            } else {
                ax = x0;
                az = z0;
                bx = x0 + ShallowWater.CELL;
                bz = z0;
            }
            float nxv = k == 0 ? 1 : k == 1 ? -1 : 0;
            float nzv = k == 2 ? 1 : k == 3 ? -1 : 0;
            float f = Math.max(0.35F, foam);
            out.vertex(ax - camX, top - camY, az - camZ, ax - ox, az - oz, f, 1.0F, 0.3F, 1.0F, nxv, 0, nzv, 0, 0);
            out.vertex(bx - camX, top - camY, bz - camZ, bx - ox, bz - oz, f, 1.0F, 0.3F, 1.0F, nxv, 0, nzv, 0, 0);
            out.vertex(bx - camX, bottom - camY, bz - camZ, bx - ox, bz - oz + 0.7, f, 1.0F, 0.3F, 1.0F, nxv, 0, nzv, 0, 0);
            out.vertex(ax - camX, bottom - camY, az - camZ, ax - ox, az - oz + 0.7, f, 1.0F, 0.3F, 1.0F, nxv, 0, nzv, 0, 0);
            quads++;
        }
    }

    /** White water in a column: where the front is steep and breaking, or the water runs fast and shallow. */
    private static float foam(ShallowWater w, int i, int j, float partial, double sea, double[] vel) {
        float d = w.depth(i, j, partial);
        if (d <= ShallowWater.DRY) {
            return 0.0F;
        }
        int nx = w.nx;
        int nz = w.nz;
        w.velocity(i, j, vel);
        double speed = Math.hypot(vel[0], vel[1]);
        double sx = (w.surface(Math.min(nx - 1, i + 1), j) - w.surface(Math.max(0, i - 1), j)) / (2.0 * ShallowWater.CELL);
        double sz = (w.surface(i, Math.min(nz - 1, j + 1)) - w.surface(i, Math.max(0, j - 1))) / (2.0 * ShallowWater.CELL);
        double slope = Math.hypot(sx, sz);
        double shallowFast = Noise.smoothstep(0.3, 0.7, speed) * (1.0 - Noise.smoothstep(0.8, 2.5, d));
        boolean land = w.bed(i, j) >= sea - 0.5;
        return (float) Noise.clamp(Noise.smoothstep(0.15, 0.5, slope) + 0.45 * shallowFast + (land && d < 0.5 ? 0.08 : 0.0), 0.0, 1.0);
    }

    /** A column of real flood water drawn flat at its top, muddy, as the rest of the flood. */
    private void flat(MeshBuffer out, ShallowWater w, int i, int j, float top, float foam, double camX, double camY, double camZ) {
        double x0 = w.originX + i * ShallowWater.CELL;
        double z0 = w.originZ + j * ShallowWater.CELL;
        double x1 = x0 + ShallowWater.CELL;
        double z1 = z0 + ShallowWater.CELL;
        double ox = Math.floor(w.originX / 512.0) * 512.0;
        double oz = Math.floor(w.originZ / 512.0) * 512.0;
        int nx = w.nx;
        int nz = w.nz;
        double y00 = Math.max(top, realAround(i, j, nx, nz)) - camY;
        double y01 = Math.max(top, realAround(i, j + 1, nx, nz)) - camY;
        double y11 = Math.max(top, realAround(i + 1, j + 1, nx, nz)) - camY;
        double y10 = Math.max(top, realAround(i + 1, j, nx, nz)) - camY;
        out.vertex(x0 - camX, y00, z0 - camZ, x0 - ox, z0 - oz, foam, 1.0F, 0.1F, 1.0F, 0, 1, 0, 0, 0);
        out.vertex(x0 - camX, y01, z1 - camZ, x0 - ox, z1 - oz, foam, 1.0F, 0.1F, 1.0F, 0, 1, 0, 0, 0);
        out.vertex(x1 - camX, y11, z1 - camZ, x1 - ox, z1 - oz, foam, 1.0F, 0.1F, 1.0F, 0, 1, 0, 0, 0);
        out.vertex(x1 - camX, y10, z0 - camZ, x1 - ox, z0 - oz, foam, 1.0F, 0.1F, 1.0F, 0, 1, 0, 0, 0);
        quads++;
    }

    /** The highest real flood water in the cells meeting at a corner, or −∞. */
    private double realAround(int ci, int cj, int nx, int nz) {
        double best = Double.NEGATIVE_INFINITY;
        for (int dj = -1; dj <= 0; dj++) {
            for (int di = -1; di <= 0; di++) {
                int i = ci + di;
                int j = cj + dj;
                if (i >= 0 && j >= 0 && i < nx && j < nz) {
                    float r = realTop[j * nx + i];
                    if (!Float.isNaN(r)) {
                        best = Math.max(best, r);
                    }
                }
            }
        }
        return best;
    }

    /** Just above the top of real water standing above the sea's level in a column, or −∞. */
    private static double realWaterTop(net.minecraft.client.multiplayer.ClientLevel level, double x, double z, double sea) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, bx, bz);
        if (top <= sea) {
            return Double.NEGATIVE_INFINITY;
        }
        var state = level.getBlockState(new net.minecraft.core.BlockPos(bx, top - 1, bz));
        if (!state.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) {
            return Double.NEGATIVE_INFINITY;
        }
        return top - 1 + state.getFluidState().getHeight(level, new net.minecraft.core.BlockPos(bx, top - 1, bz)) + 0.03;
    }

    /** One piece of a column's surface, from u0..u1 across and v0..v1 along it, everything bilinear between its corners. */
    private static void quad(MeshBuffer out, double x0, double z0, double ox, double oz, double camX, double camY, double camZ, double u0,
                             double u1, double v0, double v1, double h00, double h10, double h11, double h01, float f00, float f10, float f11,
                             float f01, float a00, float a10, float a11, float a01, float mud, float fast, float nxv, float nyv, float nzv,
                             float angle) {
        double[][] uv = {{u0, v0}, {u0, v1}, {u1, v1}, {u1, v0}};
        for (double[] c : uv) {
            double u = c[0];
            double v = c[1];
            double h = bl(h00, h10, h11, h01, u, v);
            float f = (float) bl(f00, f10, f11, f01, u, v);
            float a = (float) bl(a00, a10, a11, a01, u, v);
            double x = x0 + u * ShallowWater.CELL;
            double z = z0 + v * ShallowWater.CELL;
            out.vertex(x - camX, h - camY, z - camZ, x - ox, z - oz, f, mud, fast, a, nxv, nyv, nzv, 0, angle);
        }
    }

    private static double bl(double c00, double c10, double c11, double c01, double u, double v) {
        return (c00 * (1.0 - u) + c10 * u) * (1.0 - v) + (c01 * (1.0 - u) + c11 * u) * v;
    }

    /** How solidly the surface is drawn at a corner of this height. */
    private static float shown(double h, double sea, boolean land, double depth) {
        if (land) {
            return (float) Noise.smoothstep(0.02, 0.25, depth);
        }
        return (float) Noise.smoothstep(0.05, 0.9, Math.abs(h - sea));
    }

    /**
     * Height of a corner: where real water blocks stand under the surface (above the sea's level,
     * where the server floods) it rides just above their tops, so it isn't hidden inside them.
     */
    private double height(int i, int j, int nx, double fallback, double sea) {
        float c = corner[j * (nx + 1) + i];
        double h = Float.isNaN(c) ? fallback : c;
        if (h > sea - 0.1) {
            h = Math.max(h, Math.floor(h - 0.5) + 0.92);
        }
        return h;
    }
}
