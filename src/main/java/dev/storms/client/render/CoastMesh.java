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
    private int quads;
    /** For tests: real flood water columns left uncovered last frame, and why. */
    String uncovered = "";

    int quads() {
        return quads;
    }

    /**
     * Columns over the drawn-back shallows, in columns from the deep sea (whose water blocks stay
     * at the sea's level): 0 for the deep sea itself, up to {@link #RAMP}.
     */
    private byte[] toDeep = new byte[0];
    private float[] cornerNormal = new float[0];
    private float[] stirAt = new float[0];
    private float[] fastAt = new float[0];
    private float[] stirCorner = new float[0];
    private float[] flowX = new float[0];
    private float[] flowZ = new float[0];
    private float[] flowXCorner = new float[0];
    private float[] flowZCorner = new float[0];

    /**
     * The water's velocity at a vertex, packed for the shader into the one whole number it gets
     * (in sixtieths of a block a tick, each way), which it carries smoothly across the surface for
     * the foam to stream along.
     */
    private static float packFlow(double vx, double vz) {
        long qx = Math.clamp(Math.round(vx * 60.0), -63L, 63L);
        long qz = Math.clamp(Math.round(vz * 60.0), -63L, 63L);
        return ((qx + 64) * 128 + (qz + 64)) / 8.0F;
    }
    private float[] fastCorner = new float[0];
    private CoastWater toDeepOf;
    private long toDeepAt;
    private static final int RAMP = 3;

    /** Works out {@link #toDeep} for this water, now and then (the ground under it seldom changes). */
    private void measureToDeep(CoastWater coast, long now) {
        ShallowWater w = coast.water;
        int n = w.nx * w.nz;
        if (toDeepOf == coast && toDeep.length == n && now - toDeepAt < 100 && now >= toDeepAt) {
            return;
        }
        toDeepOf = coast;
        toDeepAt = now;
        if (toDeep.length != n) {
            toDeep = new byte[n];
        }
        java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>();
        for (int c = 0; c < n; c++) {
            boolean deep = w.bed(c % w.nx, c / w.nx) <= w.sea - 7.0;
            toDeep[c] = (byte) (deep ? 0 : RAMP);
            if (deep) {
                queue.add(c);
            }
        }
        while (!queue.isEmpty()) {
            int c = queue.poll();
            int k = toDeep[c] + 1;
            if (k >= RAMP) {
                continue;
            }
            int i = c % w.nx;
            int[] next = {i > 0 ? c - 1 : -1, i < w.nx - 1 ? c + 1 : -1, c - w.nx, c + w.nx};
            for (int m : next) {
                if (m >= 0 && m < n && toDeep[m] > k && w.bed(m % w.nx, m / w.nx) < w.sea) {
                    toDeep[m] = (byte) k;
                    queue.add(m);
                }
            }
        }
    }

    /** The fewest columns to the deep sea of the columns meeting at a corner. */
    private int toDeepAt(int ci, int cj, int nx, int nz) {
        int best = RAMP;
        for (int dj = -1; dj <= 0; dj++) {
            for (int di = -1; di <= 0; di++) {
                int i = ci + di;
                int j = cj + dj;
                if (i >= 0 && j >= 0 && i < nx && j < nz) {
                    best = Math.min(best, toDeep[j * nx + i]);
                }
            }
        }
        return best;
    }

    /**
     * Over the drawn-back shallows near the deep sea, the surface ramps back up to the sea's level
     * at the deep water's edge: the deep sea's water blocks stay up at its level, and the ramp
     * hides the cliff of water blocks along their edge, as the sea's real surface would slope.
     */
    private double ramp(double h, int ci, int cj, int nx, int nz, double sea) {
        int k = toDeepAt(ci, cj, nx, nz);
        // Its top a little under the top of the deep sea's water blocks, so the two don't fight.
        if (k >= RAMP || h >= sea - 0.3) {
            return h;
        }
        double top = sea - 0.3;
        return top + (h - top) * (k / (double) RAMP);
    }

    /** Columns from the edge of the stretch over which the water is eased down to the sea's level. */
    private static final int TAPER = 14;

    private static double edgeFade(int ci, int cj, int nx, int nz) {
        int e = Math.min(Math.min(ci, nx - ci), Math.min(cj, nz - cj));
        return Noise.smoothstep(ShallowWater.SPONGE / 2.0, TAPER, e);
    }

    private static double taper(double h, int ci, int cj, int nx, int nz, double sea) {
        int e = Math.min(Math.min(ci, nx - ci), Math.min(cj, nz - cj));
        double k = Noise.smoothstep(ShallowWater.SPONGE / 2.0, TAPER, e);
        return k >= 1.0 ? h : sea + (h - sea) * k;
    }

    /** The water last drawn, for the spray thrown off it. */
    private CoastWater lastCoast;
    private float lastPartial;
    private int sprays;

    int sprays() {
        return sprays;
    }

    /**
     * Spray torn off the water where it breaks: along a steep, fast front and where it slams
     * into what stands in its way, a mist of white water boiling up off the surface and falling
     * back, each puff worked out from the time so it drifts smoothly. Drawn with the fires'
     * soft sprites (as the water spraying through a wall is).
     */
    void spray(MeshBuffer out, double seconds, double camX, double camY, double camZ) {
        sprays = 0;
        CoastWater coast = lastCoast;
        if (coast == null || foamAt.length != coast.water.nx * coast.water.nz) {
            return;
        }
        ShallowWater w = coast.water;
        int nx = w.nx;
        double[] vel = new double[2];
        int reach = 48;
        int ci = w.column(camX);
        int cj = w.row(camZ);
        for (int j = Math.max(1, cj - reach); j < Math.min(w.nz - 1, cj + reach); j++) {
            for (int i = Math.max(1, ci - reach); i < Math.min(nx - 1, ci + reach); i++) {
                float f = foamAt[j * nx + i];
                float d = w.depth(i, j, lastPartial);
                if (f < 0.55F || d < 0.5F) {
                    continue;
                }
                w.velocity(i, j, vel);
                double speed = Math.hypot(vel[0], vel[1]);
                if (speed < 0.15) {
                    continue;
                }
                double s = w.bed(i, j) + d;
                long h = ((long) (w.originX + i * ShallowWater.CELL) * 73428767L) ^ ((long) (w.originZ + j * ShallowWater.CELL) * 912931L);
                int puffs = f > 0.8F ? 2 : 1;
                for (int k = 0; k < puffs; k++) {
                    double life = 1.1 + 0.6 * unit(h, k, 1);
                    double phase = seconds / life + unit(h, k, 2);
                    double u = phase - Math.floor(phase);
                    long cycle = (long) Math.floor(phase);
                    double jx = unit(h ^ cycle, k, 3) * ShallowWater.CELL;
                    double jz = unit(h ^ cycle, k, 4) * ShallowWater.CELL;
                    // Thrown up and forward with the water, then falling back into it.
                    double up = (0.6 + 1.6 * f) * Math.sin(Math.PI * Math.min(1.0, u * 1.2));
                    double ahead = u * 20.0 * speed * life * 0.25;
                    double x = w.originX + i * ShallowWater.CELL + jx + vel[0] / Math.max(speed, 1e-6) * ahead;
                    double z = w.originZ + j * ShallowWater.CELL + jz + vel[1] / Math.max(speed, 1e-6) * ahead;
                    double size = (1.0 + 2.2 * f) * (0.6 + 0.8 * u) * Math.min(1.5, 0.5 + d * 0.3);
                    float a = (float) (f * (1.0 - u) * Math.min(1.0, u * 6.0) * 0.75);
                    FireMesh.sprite(out, x, s + 0.2 + up, z, size, 1.0F, 0.0F, 1.0F, a, LeakMesh.SPRAY, (float) (unit(h, k, 5) * 9.0),
                        camX, camY, camZ);
                    sprays++;
                    if (sprays >= 1200) {
                        return;
                    }
                }
            }
        }
    }

    private static double unit(long h, int k, int salt) {
        long x = h * 6364136223846793005L + k * 1442695040888963407L + salt * 0x9E3779B97F4A7C15L;
        x ^= x >>> 31;
        x *= 0xBF58476D1CE4E5B9L;
        x ^= x >>> 29;
        return ((x >>> 11) & 0xFFFFF) / (double) 0x100000;
    }

    void build(MeshBuffer out, net.minecraft.client.multiplayer.ClientLevel level, CoastWater coast, float partial, double camX, double camY,
               double camZ) {
        ShallowWater w = coast.water;
        lastCoast = coast;
        lastPartial = partial;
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
        // A normal at each corner, from the slope of the surface round it, so the light runs
        // smoothly over the water instead of lighting each column as a flat facet.
        int cw0 = nx + 1;
        if (cornerNormal.length != cw0 * (nz + 1) * 3) {
            cornerNormal = new float[cw0 * (nz + 1) * 3];
        }
        for (int j = 0; j <= nz; j++) {
            for (int i = 0; i <= nx; i++) {
                float c = corner[j * cw0 + i];
                double gx = 0.0;
                double gz = 0.0;
                if (!Float.isNaN(c)) {
                    float l = corner[j * cw0 + Math.max(0, i - 1)];
                    float r = corner[j * cw0 + Math.min(nx, i + 1)];
                    float d = corner[Math.max(0, j - 1) * cw0 + i];
                    float u = corner[Math.min(nz, j + 1) * cw0 + i];
                    gx = ((Float.isNaN(r) ? c : r) - (Float.isNaN(l) ? c : l)) / (2.0 * ShallowWater.CELL);
                    gz = ((Float.isNaN(u) ? c : u) - (Float.isNaN(d) ? c : d)) / (2.0 * ShallowWater.CELL);
                }
                double nl = Math.sqrt(gx * gx + 1.0 + gz * gz);
                int k = (j * cw0 + i) * 3;
                cornerNormal[k] = (float) (-gx / nl);
                cornerNormal[k + 1] = (float) (1.0 / nl);
                cornerNormal[k + 2] = (float) (-gz / nl);
            }
        }
        double[] vel = new double[2];
        if (foamAt.length != nx * nz) {
            foamAt = new float[nx * nz];
            foamCorner = new float[(nx + 1) * (nz + 1)];
            stirAt = new float[nx * nz];
            fastAt = new float[nx * nz];
            stirCorner = new float[(nx + 1) * (nz + 1)];
            fastCorner = new float[(nx + 1) * (nz + 1)];
            flowX = new float[nx * nz];
            flowZ = new float[nx * nz];
            flowXCorner = new float[(nx + 1) * (nz + 1)];
            flowZCorner = new float[(nx + 1) * (nz + 1)];
        }
        for (int j = 0; j < nz; j++) {
            for (int i = 0; i < nx; i++) {
                int c = j * nx + i;
                foamAt[c] = foam(w, i, j, partial, sea, vel);
                // How stirred up: 0 over the deep sea, 0.6 over the shelf (and over the land, where
                // sea water has only just come in), up to 1 as the mud it has picked up running
                // over the ground browns it.
                double bed = w.bed(i, j);
                float silt = w.silt(i, j);
                float base = (float) (bed >= sea - 0.5 ? 0.6 : Noise.smoothstep(-8.0, -1.0, bed - sea) * 0.6);
                stirAt[c] = Math.max(base, (float) (0.6 + 0.4 * Math.sqrt(Noise.smoothstep(0.02, 0.7, silt))) * Math.min(1.0F, silt * 20.0F));
                w.velocity(i, j, vel);
                fastAt[c] = (float) Noise.clamp(Math.hypot(vel[0], vel[1]) / 0.7, 0.0, 1.0);
                flowX[c] = (float) vel[0];
                flowZ[c] = (float) vel[1];
            }
        }
        // And at the corners, over the wet columns round each, so the colour runs smoothly from
        // column to column instead of changing in steps (a pattern of diamonds).
        for (int j = 0; j <= nz; j++) {
            for (int i = 0; i <= nx; i++) {
                float ss = 0.0F;
                float fs = 0.0F;
                float vxs = 0.0F;
                float vzs = 0.0F;
                int n = 0;
                for (int dj = -1; dj <= 0; dj++) {
                    for (int di = -1; di <= 0; di++) {
                        int ci = i + di;
                        int cj = j + dj;
                        if (ci >= 0 && cj >= 0 && ci < nx && cj < nz && w.depth(ci, cj) > ShallowWater.DRY) {
                            ss += stirAt[cj * nx + ci];
                            fs += fastAt[cj * nx + ci];
                            vxs += flowX[cj * nx + ci];
                            vzs += flowZ[cj * nx + ci];
                            n++;
                        }
                    }
                }
                int k = j * (nx + 1) + i;
                stirCorner[k] = n == 0 ? 0.6F : ss / n;
                fastCorner[k] = n == 0 ? 0.0F : fs / n;
                flowXCorner[k] = n == 0 ? 0.0F : vxs / n;
                flowZCorner[k] = n == 0 ? 0.0F : vzs / n;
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
        quads = 0;
        int wetLand = 0;
        int edge = ShallowWater.SPONGE / 2;
        double ox = Math.floor(w.originX / 512.0) * 512.0;
        double oz = Math.floor(w.originZ / 512.0) * 512.0;
        measureToDeep(coast, level.getGameTime());
        // Only where the world is drawn: beyond it, over no sea, the water would hang against the sky.
        double drawn = (net.minecraft.client.Minecraft.getInstance().options.getEffectiveRenderDistance() - 1) * 16.0;
        for (int j = edge; j < nz - edge; j++) {
            for (int i = edge; i < nx - edge; i++) {
                float d = w.depth(i, j, partial);
                if (d <= ShallowWater.DRY) {
                    continue;
                }
                double cx = w.originX + (i + 0.5) * ShallowWater.CELL - camX;
                double cz = w.originZ + (j + 0.5) * ShallowWater.CELL - camZ;
                if (Math.max(Math.abs(cx), Math.abs(cz)) > drawn) {
                    continue;
                }
                double bed = w.bed(i, j);
                double s = bed + d;
                boolean land = bed >= sea - 0.5;
                // Over the sea, only where it differs from the calm sea the blocks already show;
                // a drawn-back sea only over the shallows, where the server bares the bottom. But
                // wherever a corner stands up above the sea (the foot of a wave's face), the column
                // is drawn, or the face would end in mid-air in a row of teeth.
                double top = Math.max(Math.max(height(i, j, nx, s, sea), height(i + 1, j, nx, s, sea)),
                    Math.max(height(i + 1, j + 1, nx, s, sea), height(i, j + 1, nx, s, sea)));
                boolean under = top < sea + 0.04;
                if (!land && Math.abs(s - sea) < 0.04 && under) {
                    continue;
                }
                if (!land && s < sea && bed < sea - 7.0 && under) {
                    continue;
                }
                // A sea drawn back less than half a block: the server leaves its water blocks (it
                // takes them away only half a block down and more), and they show it.
                if (!land && s < sea && s > sea - 0.5 && under) {
                    continue;
                }
                w.velocity(i, j, vel);
                double speed = Math.hypot(vel[0], vel[1]);
                // 0 over deep sea, 0.6 over the shelf, 1 over the land: how stirred up and muddy.
                // How stirred up: 0 over the deep sea, 0.6 over the shelf (and over the land, where
                // sea water has only just come in), up to 1 as the mud it has picked up running over
                // the ground browns it.
                float mud = stirAt[j * nx + i];
                double x0 = w.originX + i * ShallowWater.CELL;
                double z0 = w.originZ + j * ShallowWater.CELL;
                double x1 = x0 + ShallowWater.CELL;
                double z1 = z0 + ShallowWater.CELL;
                double h00 = height(i, j, nx, s, sea);
                double h10 = height(i + 1, j, nx, s, sea);
                double h11 = height(i + 1, j + 1, nx, s, sea);
                double h01 = height(i, j + 1, nx, s, sea);
                // Toward the edges of the stretch worked out, the water settles to the sea's level,
                // so it meets the sea the blocks show round it without a cliff at its edge.
                h00 = taper(h00, i, j, nx, nz, sea);
                h10 = taper(h10, i + 1, j, nx, nz, sea);
                h11 = taper(h11, i + 1, j + 1, nx, nz, sea);
                h01 = taper(h01, i, j + 1, nx, nz, sea);
                // And toward where the world stops being drawn, so it doesn't end in a straight edge.
                double distant = Math.max(Math.abs(cx), Math.abs(cz));
                double keep = 1.0 - Noise.smoothstep(drawn - 40.0, drawn - 4.0, distant);
                if (keep < 1.0) {
                    h00 = sea + (h00 - sea) * keep;
                    h10 = sea + (h10 - sea) * keep;
                    h11 = sea + (h11 - sea) * keep;
                    h01 = sea + (h01 - sea) * keep;
                }
                boolean drawnBack = !land && s <= sea - 0.5;
                if (drawnBack) {
                    h00 = ramp(h00, i, j, nx, nz, sea);
                    h10 = ramp(h10, i + 1, j, nx, nz, sea);
                    h11 = ramp(h11, i + 1, j + 1, nx, nz, sea);
                    h01 = ramp(h01, i, j + 1, nx, nz, sea);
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
                double seen = d;
                float a00 = shown(h00, sea, land, seen);
                float a01 = shown(h01, sea, land, seen);
                float a11 = shown(h11, sea, land, seen);
                float a10 = shown(h10, sea, land, seen);
                // The face of a steep front drawn solid down to its foot, or its foot is a sawtooth.
                double steep = Math.max(Math.max(h00, h01), Math.max(h10, h11)) - Math.min(Math.min(h00, h01), Math.min(h10, h11));
                if (steep > 1.0) {
                    float solid = (float) (0.95 * Noise.smoothstep(1.0, 3.0, steep));
                    a00 = Math.max(a00, solid);
                    a01 = Math.max(a01, solid);
                    a11 = Math.max(a11, solid);
                    a10 = Math.max(a10, solid);
                }
                if (drawnBack) {
                    // Standing in for the sea taken away here: drawn solid, even up at its level.
                    a00 = Math.max(a00, 0.9F);
                    a01 = Math.max(a01, 0.9F);
                    a11 = Math.max(a11, 0.9F);
                    a10 = Math.max(a10, 0.9F);
                }
                // Faded out toward the stretch's edges and where the world stops being drawn, so
                // nothing of it ends in a straight line (the drawn-back sea and a wave's face too).
                a00 *= (float) (keep * edgeFade(i, j, nx, nz));
                a10 *= (float) (keep * edgeFade(i + 1, j, nx, nz));
                a11 *= (float) (keep * edgeFade(i + 1, j + 1, nx, nz));
                a01 *= (float) (keep * edgeFade(i, j + 1, nx, nz));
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
                            stirCorner, fastCorner, flowXCorner, flowZCorner, j * cw + i, cw, cornerNormal, (j * cw + i) * 3, cw * 3);
                    }
                }
                quads++;
                if (land) {
                    wetLand++;
                }
                if (land) {
                    skirts(out, w, i, j, Math.min(Math.min(h00, h01), Math.min(h10, h11)), foamAt[j * nx + i], ox, oz, camX, camY, camZ);
                }
            }
        }
        uncovered = "water over land in " + wetLand + " columns";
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
            if (w.depth(ni, nj) > ShallowWater.DRY) {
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

    /** One piece of a column's surface, from u0..u1 across and v0..v1 along it, everything bilinear between its corners. */
    private static void quad(MeshBuffer out, double x0, double z0, double ox, double oz, double camX, double camY, double camZ, double u0,
                             double u1, double v0, double v1, double h00, double h10, double h11, double h01, float f00, float f10, float f11,
                             float f01, float a00, float a10, float a11, float a01, float[] stirs, float[] fasts, float[] flowsX,
                             float[] flowsZ, int c00, int cw, float[] normals, int n00, int row) {
        double[][] uv = {{u0, v0}, {u0, v1}, {u1, v1}, {u1, v0}};
        for (double[] c : uv) {
            double u = c[0];
            double v = c[1];
            double h = bl(h00, h10, h11, h01, u, v);
            float f = (float) bl(f00, f10, f11, f01, u, v);
            float a = (float) bl(a00, a10, a11, a01, u, v);
            double x = x0 + u * ShallowWater.CELL;
            double z = z0 + v * ShallowWater.CELL;
            // The normal, bilinear between the corners' and made unit again.
            double nxv = bl(normals[n00], normals[n00 + 3], normals[n00 + row + 3], normals[n00 + row], u, v);
            double nyv = bl(normals[n00 + 1], normals[n00 + 4], normals[n00 + row + 4], normals[n00 + row + 1], u, v);
            double nzv = bl(normals[n00 + 2], normals[n00 + 5], normals[n00 + row + 5], normals[n00 + row + 2], u, v);
            double nl = Math.max(1e-6, Math.sqrt(nxv * nxv + nyv * nyv + nzv * nzv));
            float mud = (float) bl(stirs[c00], stirs[c00 + 1], stirs[c00 + cw + 1], stirs[c00 + cw], u, v);
            float fast = (float) bl(fasts[c00], fasts[c00 + 1], fasts[c00 + cw + 1], fasts[c00 + cw], u, v);
            double fx = bl(flowsX[c00], flowsX[c00 + 1], flowsX[c00 + cw + 1], flowsX[c00 + cw], u, v);
            double fz = bl(flowsZ[c00], flowsZ[c00 + 1], flowsZ[c00 + cw + 1], flowsZ[c00 + cw], u, v);
            out.vertex(x - camX, h - camY, z - camZ, x - ox, z - oz, f, mud, fast, a, (float) (nxv / nl), (float) (nyv / nl), (float) (nzv / nl), 0,
                packFlow(fx, fz));
        }
    }

    private static double bl(double c00, double c10, double c11, double c01, double u, double v) {
        return (c00 * (1.0 - u) + c10 * u) * (1.0 - v) + (c01 * (1.0 - u) + c11 * u) * v;
    }

    /** How solidly the surface is drawn at a corner of this height. */
    private static float shown(double h, double sea, boolean land, double depth) {
        if (land) {
            // A thin sheet left on the land as it drains fades away, not a film of mud.
            return (float) Noise.smoothstep(0.06, 0.35, depth);
        }
        // A sea only sloshing a little about its level is left to the blocks that show it.
        return (float) Noise.smoothstep(0.15, 1.0, Math.abs(h - sea));
    }

    /** Height of a corner: the mean surface of the wet columns round it. */
    private double height(int i, int j, int nx, double fallback, double sea) {
        float c = corner[j * (nx + 1) + i];
        return Float.isNaN(c) ? fallback : c;
    }
}
