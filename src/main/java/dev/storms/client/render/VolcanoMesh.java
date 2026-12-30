package dev.storms.client.render;

import dev.storms.client.ClientVolcanoes;
import dev.storms.physics.Noise;
import dev.storms.sim.Volcano;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * A volcano, drawn. In the lava pass: each lava flow as a ribbon draped over the ground it has
 * covered, a glowing channel down its middle crusting over toward its edges ({@code lava.fsh}),
 * creeping on at the front; the lava lake churning in the caldera; and the fountain of magma
 * playing over it. In the smoke pass (the fire pipeline): the ash column boiling up miles high,
 * the cloud of ash spreading out from its top over the land, and the billowing clouds of
 * pyroclastic flows racing down the flanks.
 */
public final class VolcanoMesh {
    public static final int FLOW = 0;
    public static final int LAKE = 1;
    public static final int FOUNTAIN = 2;
    private static final int ACROSS = 5;
    private static final int LAKE_RINGS = 7;
    private static final int LAKE_SEGMENTS = 40;

    private final FireMesh smoke = new FireMesh();
    private final double[] vx = new double[ACROSS];
    private final double[] vy = new double[ACROSS];
    private final double[] vz = new double[ACROSS];
    private final double[] px = new double[ACROSS];
    private final double[] py = new double[ACROSS];
    private final double[] pz = new double[ACROSS];

    /** The lava: flows, lakes and fountains. */
    void buildLava(MeshBuffer out, ClientLevel level, double camX, double camY, double camZ, double partial, double range) {
        for (Volcano v : ClientVolcanoes.volcanoes()) {
            if (Math.hypot(v.x - camX, v.z - camZ) > range + 400.0) {
                continue;
            }
            for (Volcano.LavaFlow f : v.flows) {
                flow(out, level, f, camX, camY, camZ, range);
            }
            lake(out, v, camX, camY, camZ);
            fountain(out, v, camX, camY, camZ);
        }
    }

    /** The ash column, its cloud, and the pyroclastic flows. */
    void buildAsh(MeshBuffer out, ClientLevel level, double camX, double camY, double camZ, double partial) {
        int i = 0;
        for (Volcano v : ClientVolcanoes.volcanoes()) {
            double[] w = ClientVolcanoes.wind(i++);
            double ws = Math.max(0.1, Math.hypot(w[0], w[1]));
            double wx = w[0] / ws;
            double wz = w[1] / ws;
            double e = v.eruption();
            double vent = v.lakeY();
            if (e > 0.02) {
                // The column: convection carries it straight up for miles before the wind bends it.
                double height = v.columnHeight();
                double base = 12.0 + 20.0 * e;
                double top = 70.0 + 130.0 * e;
                float burn = (float) (0.7 * e);
                smoke.plume(out, v.x, vent, v.z, height, base, top, wx, wz, 0.18, FireMesh.SMOKE, burn, 0.55F, 0.97F, v.seed,
                    camX, camY, camZ);
                smoke.plume(out, v.x + wz * 8.0, vent + 10.0, v.z - wx * 8.0, height * 0.85, base * 0.8, top * 0.8, wx, wz, 0.22,
                    FireMesh.SMOKE, burn, 0.45F, 0.92F, v.seed * 31 + 1, camX, camY, camZ);
                smoke.plume(out, v.x - wz * 8.0, vent + 5.0, v.z + wx * 8.0, height * 0.7, base * 0.9, top * 0.7, wx, wz, 0.12,
                    FireMesh.SMOKE, burn, 0.6F, 0.9F, v.seed * 17 + 5, camX, camY, camZ);
            }
            double radius = v.ashCloudRadius();
            double density = v.ashCloudDensity();
            if (radius > 10.0 && density > 0.02) {
                // The umbrella of ash spreading from the column's top, drifting off downwind.
                double y = v.summitY + Math.max(60.0, v.columnHeight() * 0.85);
                for (int layer = 0; layer < 3; layer++) {
                    double s = radius * (1.0 - 0.18 * layer);
                    double shift = radius * (0.3 + 0.08 * layer);
                    FireMesh.deck(out, v.x + wx * shift, y - layer * 14.0, v.z + wz * shift, s, layer * 1.3 + 0.4, 0.28F,
                        (float) Math.min(0.95, density * (layer == 0 ? 1.0 : 0.75)), v.seed + layer, camX, camY, camZ);
                }
            }
            for (Volcano.Pyroclastic p : v.pyroclastic) {
                pyroclastic(out, level, v, p, partial, camX, camY, camZ);
            }
        }
    }

    // ---- Lava flows -----------------------------------------------------------------------------

    /**
     * A lava flow as a coat over the blocks it covers: a sheet on top of each column, and where
     * the ground steps down, a fall of lava down the step. Each corner knows how far across the
     * flow and how far along it lies, for the shader.
     */
    private void flow(MeshBuffer out, ClientLevel level, Volcano.LavaFlow f, double camX, double camY, double camZ, double range) {
        double front = Math.min(f.front, f.count - 1);
        int last = (int) Math.floor(front);
        if (last < 1) {
            return;
        }
        COLUMNS.clear();
        for (int i = 0; i <= last; i++) {
            if (Math.hypot(f.xs[i] - camX, f.zs[i] - camZ) > range) {
                continue;
            }
            // Narrowing into a rounded toe at the front.
            double toe = Math.min(1.0, (front - i) / 3.0 + 0.4);
            double half = f.widths[i] * 0.5 * Math.sqrt(toe) + 0.6;
            int r = (int) Math.ceil(half);
            int cx = (int) Math.floor(f.xs[i]);
            int cz = (int) Math.floor(f.zs[i]);
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    double ox = cx + dx + 0.5 - f.xs[i];
                    double oz = cz + dz + 0.5 - f.zs[i];
                    double d2 = ox * ox + oz * oz;
                    if (d2 > half * half) {
                        continue;
                    }
                    long key = ((long) (cx + dx) << 32) ^ ((cz + dz) & 0xFFFFFFFFL);
                    long old = COLUMNS.getOrDefault(key, -1L);
                    // Each column belongs to the point of the path nearest it.
                    if (old < 0 || d2 < (old >>> 32) / 1000.0) {
                        COLUMNS.put(key, ((long) Math.min(Integer.MAX_VALUE, (long) (d2 * 1000.0)) << 32) | i);
                    }
                }
            }
        }
        float seed = (float) (Math.floorMod(f.seed, 997L) / 10.0);
        for (var e : COLUMNS.entrySet()) {
            long key = e.getKey();
            int bx = (int) (key >> 32);
            int bz = (int) key;
            int i = (int) (e.getValue() & 0xFFFFFFFFL);
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            if (top > f.ys[i] + 3.0 || top < f.ys[i] - 6.0) {
                continue;
            }
            int prev = Math.max(0, i - 1);
            int next = Math.min(f.count - 1, i + 1);
            double tx = f.xs[next] - f.xs[prev];
            double tz = f.zs[next] - f.zs[prev];
            double len = Math.max(1e-4, Math.hypot(tx, tz));
            tx /= len;
            tz /= len;
            double width = Math.max(1.0, f.widths[i]);
            float heat = (float) f.heat(i);
            double drop = next > i ? f.ys[i] - f.ys[next] : 0.0;
            float speed = (float) Math.max(0.1, Math.min(1.0, drop * 0.8 + 0.15)) * (f.advancing() ? 1.0F : 0.2F);
            float near = (float) Math.max(0.0, 1.0 - (front - i) / 6.0);
            double y = top + 0.04;
            // The sheet on top.
            for (int c = 0; c < 4; c++) {
                double x = bx + (c == 1 || c == 2 ? 1.0 : 0.0);
                double z = bz + (c >= 2 ? 1.0 : 0.0);
                coatVertex(out, f, i, x, y, z, tx, tz, width, 0.0, speed, heat, near, seed, camX, camY, camZ);
            }
            // Falls down the sides where the ground steps down.
            for (int side = 0; side < 4; side++) {
                int nx = bx + (side == 0 ? 1 : side == 1 ? -1 : 0);
                int nz = bz + (side == 2 ? 1 : side == 3 ? -1 : 0);
                int below = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, nx, nz);
                if (below >= top) {
                    continue;
                }
                double low = Math.max(below, top - 6) + 0.04;
                double ex0;
                double ez0;
                double ex1;
                double ez1;
                switch (side) {
                    case 0 -> { ex0 = bx + 1.01; ez0 = bz; ex1 = bx + 1.01; ez1 = bz + 1.0; }
                    case 1 -> { ex0 = bx - 0.01; ez0 = bz + 1.0; ex1 = bx - 0.01; ez1 = bz; }
                    case 2 -> { ex0 = bx + 1.0; ez0 = bz + 1.01; ex1 = bx; ez1 = bz + 1.01; }
                    default -> { ex0 = bx; ez0 = bz - 0.01; ex1 = bx + 1.0; ez1 = bz - 0.01; }
                }
                double fall = top - low;
                coatVertex(out, f, i, ex0, y, ez0, tx, tz, width, 0.0, speed, heat, near, seed, camX, camY, camZ);
                coatVertex(out, f, i, ex1, y, ez1, tx, tz, width, 0.0, speed, heat, near, seed, camX, camY, camZ);
                coatVertex(out, f, i, ex1, low, ez1, tx, tz, width, fall, speed, heat, near, seed, camX, camY, camZ);
                coatVertex(out, f, i, ex0, low, ez0, tx, tz, width, fall, speed, heat, near, seed, camX, camY, camZ);
            }
        }
    }

    private static final java.util.HashMap<Long, Long> COLUMNS = new java.util.HashMap<>();

    /** A corner of the coat: across the flow 0..1 and along it in blocks, measured from point {@code i}. */
    private static void coatVertex(MeshBuffer out, Volcano.LavaFlow f, int i, double x, double y, double z, double tx, double tz,
                                   double width, double fall, float speed, float heat, float near, float seed,
                                   double camX, double camY, double camZ) {
        double ox = x - f.xs[i];
        double oz = z - f.zs[i];
        double along = i + ox * tx + oz * tz + fall * 0.5;
        double across = 0.5 + (ox * -tz + oz * tx) / width;
        out.vertex(x - camX, y - camY, z - camZ, across, along + seed, speed, heat, near, 1.0F, 0, 1, 0, FLOW, seed);
    }

    /** The lava lake in the caldera, once the summit has caved in to hold it. */
    private void lake(MeshBuffer out, Volcano v, double camX, double camY, double camZ) {
        if (v.growth() < 0.86 || v.done()) {
            return;
        }
        float heat = (float) (v.phase == Volcano.Phase.DORMANT ? 0.5 * Math.max(0.0, 1.0 - (double) v.phaseTicks / Volcano.COOL_TICKS)
            : v.phase == Volcano.Phase.BUILDING ? 0.45 : 0.55 + 0.45 * v.eruption());
        double y = v.lakeY() + 0.35;
        double r = v.calderaRadius + 0.5;
        float seed = (float) (Math.floorMod(v.seed, 997L) / 10.0);
        for (int ring = 0; ring < LAKE_RINGS; ring++) {
            double r0 = r * ring / LAKE_RINGS;
            double r1 = r * (ring + 1) / LAKE_RINGS;
            for (int s = 0; s < LAKE_SEGMENTS; s++) {
                double a0 = Math.PI * 2.0 * s / LAKE_SEGMENTS;
                double a1 = Math.PI * 2.0 * (s + 1) / LAKE_SEGMENTS;
                lakeVertex(out, v, r0, a0, y, heat, seed, camX, camY, camZ);
                lakeVertex(out, v, r1, a0, y, heat, seed, camX, camY, camZ);
                lakeVertex(out, v, r1, a1, y, heat, seed, camX, camY, camZ);
                lakeVertex(out, v, r0, a1, y, heat, seed, camX, camY, camZ);
            }
        }
    }

    private static void lakeVertex(MeshBuffer out, Volcano v, double r, double a, double y, float heat, float seed,
                                   double camX, double camY, double camZ) {
        double ox = Math.cos(a) * r;
        double oz = Math.sin(a) * r;
        out.vertex(v.x + ox - camX, y - camY, v.z + oz - camZ, ox + 50.0, oz + 50.0, 0.3F, heat, 0.0F, 1.0F, 0, 1, 0, LAKE, seed);
    }

    /** The fountain of magma playing over the lake while it erupts. */
    private static void fountain(MeshBuffer out, Volcano v, double camX, double camY, double camZ) {
        double e = v.eruption();
        if (v.phase != Volcano.Phase.ERUPTING || e < 0.3) {
            return;
        }
        double pulse = 0.65 + 0.35 * Noise.fractal(v.seed + 21, v.age / 25.0);
        double height = (14.0 + 60.0 * e) * pulse;
        double width = 10.0 + 14.0 * e;
        double y = v.lakeY() + 0.2;
        for (int k = 0; k < 2; k++) {
            double tx = v.x - camX;
            double tz = v.z - camZ;
            double len = Math.max(1e-3, Math.hypot(tx, tz));
            double w = width * (k == 0 ? 1.0 : 0.65);
            double h = height * (k == 0 ? 1.0 : 1.25);
            double rx = -tz / len * w * 0.5;
            double rz = tx / len * w * 0.5;
            float seed = (float) ((Math.floorMod(v.seed, 997L) + k * 37) / 10.0);
            out.vertex(v.x - rx - camX, y - camY, v.z - rz - camZ, 0, 0, 1, 1, 0, 1, 0, 1, 0, FOUNTAIN, seed);
            out.vertex(v.x + rx - camX, y - camY, v.z + rz - camZ, 1, 0, 1, 1, 0, 1, 0, 1, 0, FOUNTAIN, seed);
            out.vertex(v.x + rx - camX, y + h - camY, v.z + rz - camZ, 1, 1, 1, 1, 0, 1, 0, 1, 0, FOUNTAIN, seed);
            out.vertex(v.x - rx - camX, y + h - camY, v.z - rz - camZ, 0, 1, 1, 1, 0, 1, 0, 1, 0, FOUNTAIN, seed);
        }
    }

    // ---- Pyroclastic flows --------------------------------------------------------------------

    /**
     * A pyroclastic flow: a boiling bank of billows along its front as it pours down the
     * mountain, and the cloud it leaves behind lifting off the land.
     */
    private static void pyroclastic(MeshBuffer out, ClientLevel level, Volcano v, Volcano.Pyroclastic p, double partial,
                                    double camX, double camY, double camZ) {
        double t = v.age - p.start + partial;
        double front = p.front(t);
        double run = p.reach / p.speed;
        double after = Math.max(0.0, t - run);
        float fade = (float) Math.max(0.0, 1.0 - after / Math.max(1.0, p.lifetime() - run));
        if (fade <= 0.0F || front < v.calderaRadius) {
            return;
        }
        int billows = 26;
        for (int k = 0; k < billows; k++) {
            double h1 = Noise.hash(v.seed + p.start, k * 3) * 0.5 + 0.5;
            double h2 = Noise.hash(v.seed + p.start, k * 3 + 1) * 0.5 + 0.5;
            double h3 = Noise.hash(v.seed + p.start, k * 3 + 2) * 0.5 + 0.5;
            boolean head = k < 16;
            double a = p.angle + (h1 * 2.0 - 1.0) * p.spread * (head ? 0.9 : 0.6);
            double span = Math.max(1.0, front - v.calderaRadius);
            double d = head ? front - h2 * Math.min(35.0, span) : v.calderaRadius + h2 * span;
            double x = v.x + Math.cos(a) * d;
            double z = v.z + Math.sin(a) * d;
            double ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
            double size = (head ? 12.0 : 18.0) + 18.0 * (d / p.reach) + 8.0 * h3;
            double rise = after * 0.05 + (head ? 0.0 : (front - d) * 0.15);
            double y = ground + size * 0.35 + rise;
            float burn = (float) (0.75 * Math.max(0.0, 1.0 - d / (p.reach * 0.7)) * (head ? 1.0 : 0.4));
            float opacity = (float) ((head ? 0.95 : 0.6) * fade);
            billow(out, x, y, z, size, burn, opacity, (float) (h3 * 90.0), camX, camY, camZ);
        }
    }

    /** One billow: a round puff facing the camera. */
    private static void billow(MeshBuffer out, double x, double y, double z, double size, float burn, float opacity, float seed,
                               double camX, double camY, double camZ) {
        double dx = x - camX;
        double dy = y - camY;
        double dz = z - camZ;
        double len = Math.max(1e-3, Math.sqrt(dx * dx + dy * dy + dz * dz));
        dx /= len;
        dy /= len;
        dz /= len;
        // Right = up × view, then up = view × right.
        double rx = -dz;
        double rz = dx;
        double rl = Math.max(1e-3, Math.hypot(rx, rz));
        rx /= rl;
        rz /= rl;
        double ux = dy * rz;
        double uy = dz * rx - dx * rz;
        double uz = -dy * rx;
        double h = size * 0.5;
        out.vertex(x - rx * h - ux * h - camX, y - uy * h - camY, z - rz * h - uz * h - camZ, 0, 1, burn, 0.2F, 0, opacity, 0, 1, 0, 5, seed);
        out.vertex(x + rx * h - ux * h - camX, y - uy * h - camY, z + rz * h - uz * h - camZ, 1, 1, burn, 0.2F, 0, opacity, 0, 1, 0, 5, seed);
        out.vertex(x + rx * h + ux * h - camX, y + uy * h - camY, z + rz * h + uz * h - camZ, 1, 0, burn, 0.2F, 0, opacity, 0, 1, 0, 5, seed);
        out.vertex(x - rx * h + ux * h - camX, y + uy * h - camY, z - rz * h + uz * h - camZ, 0, 0, burn, 0.2F, 0, opacity, 0, 1, 0, 5, seed);
    }
}
