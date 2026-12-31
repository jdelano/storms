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
    /** The flow's banks and its front, down to the ground. */
    public static final int BANK = 3;
    private static final int ACROSS = 9;
    private static final int LAKE_RINGS = 7;
    private static final int LAKE_SEGMENTS = 40;

    private final FireMesh smoke = new FireMesh();
    private final double[] vx = new double[ACROSS];
    private final double[] vy = new double[ACROSS];
    private final double[] vz = new double[ACROSS];
    private final double[] vg = new double[ACROSS];
    private final double[] px = new double[ACROSS];
    private final double[] py = new double[ACROSS];
    private final double[] pz = new double[ACROSS];
    private final double[] pg = new double[ACROSS];
    private final double[] pu = new double[ACROSS];
    private final double[] vu = new double[ACROSS];

    /** A flow's surface, built relative to its own origin and kept until the flow moves on. */
    private static final class Cached {
        final MeshBuffer mesh = new MeshBuffer();
        double front = -1.0;
        long tick;
        double ox;
        double oy;
        double oz;
        boolean seen;
    }

    private final java.util.HashMap<Long, Cached> flows = new java.util.HashMap<>();
    private final java.util.HashMap<Long, Integer> tops = new java.util.HashMap<>();
    private final java.util.HashMap<Long, Integer> corners = new java.util.HashMap<>();

    /**
     * The lava flows, each as a smooth surface over the land it covers (rebuilt only as its front
     * creeps on, or now and then as it cools), sent with the offset from its origin to the camera.
     */
    void emitFlows(com.mojang.blaze3d.vertex.VertexConsumer out, ClientLevel level, long tick, double camX, double camY, double camZ, double range) {
        for (Cached c : flows.values()) {
            c.seen = false;
        }
        for (Volcano v : ClientVolcanoes.volcanoes()) {
            if (Math.hypot(v.x - camX, v.z - camZ) > range + 400.0) {
                continue;
            }
            for (Volcano.LavaFlow f : v.flows) {
                long key = (long) v.id << 8 | f.index;
                Cached c = flows.computeIfAbsent(key, k -> new Cached());
                c.seen = true;
                if (Math.abs(f.front - c.front) >= 0.25 || tick - c.tick >= 20 || tick < c.tick) {
                    c.mesh.clear();
                    tops.clear();
                    corners.clear();
                    c.ox = Math.floor(f.xs[0]);
                    c.oy = Math.floor(f.ys[0]);
                    c.oz = Math.floor(f.zs[0]);
                    flow(c.mesh, level, f, c.ox, c.oy, c.oz);
                    c.front = f.front;
                    c.tick = tick;
                }
                c.mesh.emit(out, -1, 0.0F, c.ox - camX, c.oy - camY, c.oz - camZ);
            }
        }
        flows.values().removeIf(c -> !c.seen);
    }

    /** How many quads of lava flow are held, for the autotest. */
    int flowQuads() {
        int n = 0;
        for (Cached c : flows.values()) {
            n += c.mesh.quads();
        }
        return n;
    }

    /** The lava lakes and fountains, which are cheap to build every frame. */
    void buildLava(MeshBuffer out, ClientLevel level, double camX, double camY, double camZ, double partial, double range) {
        for (Volcano v : ClientVolcanoes.volcanoes()) {
            if (Math.hypot(v.x - camX, v.z - camZ) > range + 400.0) {
                continue;
            }
            lake(out, v, camX, camY, camZ);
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
            if (Math.hypot(v.x - camX, v.z - camZ) < 900.0) {
                spray(out, v, (dev.storms.client.ClientStormManager.clientTicks() + partial) / 20.0, camX, camY, camZ);
            }
        }
        ejecta(out, (float) partial, camX, camY, camZ);
    }

    /**
     * A lava fountain as it really looks: not a solid jet but hundreds of clots of incandescent lava
     * flung up on their own arcs, densest and hottest at the root where they leave the vent, thinning
     * out and cooling from yellow-orange to deep red as they rise, slow and fall back into the lake,
     * each blurred into a short streak along its flight as the eye sees it, with the air around the
     * fountain glowing with their light.
     *
     * @param now seconds on the client's own steady clock
     */
    private static void spray(MeshBuffer out, Volcano v, double now, double camX, double camY, double camZ) {
        double e = v.eruption();
        if (v.phase != Volcano.Phase.ERUPTING || e < 0.3) {
            return;
        }
        double g = Volcano.GRAVITY * 400.0;
        double top = 14.0 + 60.0 * e;
        double v0 = Math.sqrt(2.0 * g * top);
        double vent = v.lakeY() + 0.3;
        double mouth = 1.5 + 2.5 * e;
        double dist = Math.sqrt((v.x - camX) * (v.x - camX) + (vent - camY) * (vent - camY) + (v.z - camZ) * (v.z - camZ));
        int count = (int) ((120 + 240 * e) * (dist > 300.0 ? 0.5 : 1.0));
        float seed = (float) (Math.floorMod(v.seed, 997L) / 10.0);
        for (int k = 0; k < count; k++) {
            clot(out, v, 0, k, now, g, v0, 0.4, 1.0, 0.32, vent, mouth, 0.25, 0.95, e, seed, camX, camY, camZ);
        }
        // Its root: a dense, near white-hot column of lava where it leaves the vent, tearing apart
        // into clots as it rises.
        int root = (int) (60 * e);
        for (int k = 0; k < root; k++) {
            clot(out, v, 1, k, now, g, v0, 0.18, 0.5, 0.12, vent, mouth * 0.7, 0.7, 1.9, e, seed, camX, camY, camZ);
        }
        // The air around the fountain glows with its light.
        double pulse = 0.65 + 0.35 * Noise.fractal(v.seed + 21, now * 0.8);
        FireMesh.sprite(out, v.x, vent + top * pulse * 0.35, v.z, top * 0.8 + 16.0, (float) (0.6 + 0.4 * e), 0.0F, 1.0F, (float) (0.9 * e),
            FireMesh.SPATTER, seed, camX, camY, camZ);
        FireMesh.sprite(out, v.x, vent + 2.0, v.z, mouth * 5.0 + 8.0, 1.0F, 0.0F, 1.0F, (float) e, FireMesh.SPATTER, seed + 1, camX, camY,
            camZ);
    }

    /**
     * One clot of a fountain in flight. A clot is thrown up again and again, each throw in its own
     * direction and with the fountain's strength at the moment it left the vent, so that it flies one
     * smooth arc from the vent back down to the lake whatever the fountain does meanwhile.
     *
     * @param lo the least of the fountain's full speed it's thrown with
     * @param hi the most
     */
    private static void clot(MeshBuffer out, Volcano v, int set, int k, double now, double g, double v0, double lo, double hi, double tiltMax,
                             double vent, double mouth, double wLo, double wHi, double e, float seed, double camX, double camY, double camZ) {
        long id = v.seed * 31L + set * 7919L;
        double share = lo + (hi - lo) * Math.sqrt(rnd(id, k, 1));
        // Thrown again once its longest flight (at the fountain's strongest) is over.
        double longest = 2.0 * v0 * share / g;
        double cycle = now / longest + rnd(id, k, 4);
        long thrown = (long) Math.floor(cycle);
        double t = (cycle - thrown) * longest;
        double pulse = 0.65 + 0.35 * Noise.fractal(v.seed + 21, (now - t) * 0.8);
        long key = id + thrown * 0x632BE59BD9B4E019L;
        double tilt = Math.pow(rnd(key, k, 2), 1.6) * tiltMax;
        double az = rnd(key, k, 3) * Math.PI * 2.0;
        double speed = v0 * share * Math.sqrt(pulse);
        double up = speed * Math.cos(tilt);
        double side = speed * Math.sin(tilt);
        double flight = 2.0 * up / g;
        if (t >= flight) {
            // Already fallen back into the lake.
            return;
        }
        double phase = t / flight;
        double start = Math.sqrt(rnd(key, k, 5)) * mouth;
        double c = Math.cos(az);
        double s = Math.sin(az);
        double vy = up - g * t;
        double w = (wLo + (wHi - wLo) * rnd(key, k, 6)) * (0.8 + 0.5 * e);
        float heat = (float) Math.max(0.22, 1.0 - 0.6 * Math.pow(phase, 0.8) - 0.15 * rnd(key, k, 7));
        double blur = 1.0 / 22.0;
        FireMesh.streak(out, v.x + c * (start + side * t), vent + up * t - 0.5 * g * t * t, v.z + s * (start + side * t), c * side * blur,
            vy * blur, s * side * blur, w, heat, 0.0F, 1.0F, FireMesh.SPATTER, seed + k % 13, camX, camY, camZ);
    }

    /** Lava bombs and spatter in flight: glowing clots blurred along their arcs, the bombs trailing smoke. */
    private static void ejecta(MeshBuffer out, float partial, double camX, double camY, double camZ) {
        for (dev.storms.client.particle.LavaBombParticle p : dev.storms.client.particle.LavaBombParticle.live()) {
            double[] a = p.at(partial);
            double dx = a[0] - camX;
            double dy = a[1] - camY;
            double dz = a[2] - camZ;
            if (dx * dx + dy * dy + dz * dz > 700.0 * 700.0) {
                continue;
            }
            float seed = (float) (Math.floorMod(System.identityHashCode(p), 97) / 10.0);
            double blur = 1.1;
            FireMesh.streak(out, a[0], a[1], a[2], a[3] * blur, a[4] * blur, a[5] * blur, p.size(), p.heat(), p.bomb() ? 1.0F : 0.0F, 1.0F,
                FireMesh.SPATTER, seed, camX, camY, camZ);
            if (p.bomb()) {
                // A thin trail of smoke behind it, spreading and fading.
                for (int k = 1; k <= 3; k++) {
                    double back = k * 3.0;
                    double g = dev.storms.sim.Volcano.GRAVITY;
                    double x = a[0] - a[3] * back;
                    double y = a[1] - a[4] * back - 0.5 * g * back * back;
                    double z = a[2] - a[5] * back;
                    FireMesh.sprite(out, x, y, z, p.size() * (1.6 + 0.9 * k), 0.15F * p.heat(), 0.0F, 0.0F, 0.32F / k, FireMesh.BILLOW,
                        seed + k, camX, camY, camZ);
                }
            }
        }
    }

    private static double rnd(long seed, int k, int j) {
        long z = seed * 0x9E3779B97F4A7C15L + k * 0xBF58476D1CE4E5B9L + j * 0x94D049BB133111EBL;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z ^= z >>> 31;
        return (z >>> 11) * 0x1.0p-53;
    }

    private static double frac(double x) {
        return x - Math.floor(x);
    }

    // ---- Lava flows -----------------------------------------------------------------------------

    /**
     * A lava flow as one smooth surface: rows across it every half block down its length, each
     * draped over the land (never below the top of any block it covers, so it flows smoothly
     * over steps rather than following them) and bulging up in the middle as a real flow does,
     * with banks at its sides and front going down to the ground. Lumpy edges, a narrow start at
     * the vent and a rounded toe at the front.
     */
    private void flow(MeshBuffer out, ClientLevel level, Volcano.LavaFlow f, double ox, double oy, double oz) {
        double front = Math.min(f.front, f.count - 1);
        if (front < 1.0) {
            return;
        }
        float seed = (float) (Math.floorMod(f.seed, 997L) / 10.0);
        int rows = (int) Math.floor(front * 2.0);
        boolean have = false;
        float heat = 0.0F;
        float speed = 0.0F;
        float near = 0.0F;
        double along = 0.0;
        for (int r = 0; r <= rows + 1; r++) {
            double s = Math.min(front, r * 0.5);
            if (r > rows && s <= (rows) * 0.5 + 1e-3) {
                break;
            }
            int i = Math.min(f.count - 1, (int) Math.floor(s));
            int j = Math.min(f.count - 1, i + 1);
            double t = s - i;
            double cx = Noise.lerp(t, f.xs[i], f.xs[j]);
            double cz = Noise.lerp(t, f.zs[i], f.zs[j]);
            int prev = Math.max(0, i - 1);
            int next = Math.min(f.count - 1, i + 2);
            double tx = f.xs[next] - f.xs[prev];
            double tz = f.zs[next] - f.zs[prev];
            double len = Math.max(1e-4, Math.hypot(tx, tz));
            double nx = -tz / len;
            double nz = tx / len;
            double toe = Math.min(1.0, (front - s) / 3.0 + 0.3);
            double start = Math.min(1.0, s / 3.0 + 0.45);
            double width = Noise.lerp(t, f.widths[i], f.widths[j]) * Math.sqrt(toe) * start;
            double left = width * (0.85 + 0.3 * Noise.smooth(f.seed + 11, s / 3.0)) * 0.5;
            double right = width * (0.85 + 0.3 * Noise.smooth(f.seed + 13, s / 3.0)) * 0.5;
            // A real flow stands a block or two thick, its sides and front steep banks of rubble.
            double bulge = (0.5 + 1.3 * Math.min(1.0, width / 6.0)) * Math.sqrt(toe) * (0.55 + 0.45 * Math.min(1.0, s / 6.0));
            heat = (float) f.heat(i);
            double drop = f.ys[i] - f.ys[j];
            speed = (float) Math.max(0.1, Math.min(1.0, drop * 0.8 + 0.15)) * (f.advancing() ? 1.0F : 0.2F);
            near = (float) Math.max(0.0, 1.0 - (front - s) / 6.0);
            along = s;
            for (int k = 0; k < ACROSS; k++) {
                double o = (double) k / (ACROSS - 1) * 2.0 - 1.0;
                double lateral = o * (o < 0 ? left : right);
                double x = cx + nx * lateral;
                double z = cz + nz * lateral;
                vx[k] = x;
                vz[k] = z;
                // Never far above the ground the flow found: not up onto an island or overhang over it.
                double ground = Math.min(envelope(level, x, z), Noise.lerp(t, f.ys[i], f.ys[j]) + 4.0);
                // Its top is lumpy with clinker and pressure ridges, roughest toward the edges where
                // the crust has piled up.
                double lump = Noise.fractal2(f.seed + 5, x * 0.42, z * 0.42) * (0.18 + 0.3 * Math.abs(o)) * Math.min(1.0, bulge);
                vy[k] = ground + 0.06 + bulge * (1.0 - o * o * o * o * o * o) + lump;
                vg[k] = Math.min(top(level, (int) Math.floor(x), (int) Math.floor(z)), ground) - 0.9;
                vu[k] = (o + 1.0) * 0.5;
            }
            if (have) {
                double a0 = along - 0.5 + seed;
                double a1 = along + seed;
                for (int k = 0; k < ACROSS - 1; k++) {
                    v(out, px[k], py[k], pz[k], ox, oy, oz, pu[k], a0, speed, heat, near, FLOW, seed);
                    v(out, px[k + 1], py[k + 1], pz[k + 1], ox, oy, oz, pu[k + 1], a0, speed, heat, near, FLOW, seed);
                    v(out, vx[k + 1], vy[k + 1], vz[k + 1], ox, oy, oz, vu[k + 1], a1, speed, heat, near, FLOW, seed);
                    v(out, vx[k], vy[k], vz[k], ox, oy, oz, vu[k], a1, speed, heat, near, FLOW, seed);
                }
                // The banks at either side, from the surface's edge down into the ground.
                for (int side = 0; side < 2; side++) {
                    int k = side == 0 ? 0 : ACROSS - 1;
                    v(out, px[k], py[k], pz[k], ox, oy, oz, a0, 0.0, speed, heat, near, BANK, seed);
                    v(out, vx[k], vy[k], vz[k], ox, oy, oz, a1, 0.0, speed, heat, near, BANK, seed);
                    v(out, vx[k], vg[k], vz[k], ox, oy, oz, a1, vy[k] - vg[k], speed, heat, near, BANK, seed);
                    v(out, px[k], pg[k], pz[k], ox, oy, oz, a0, py[k] - pg[k], speed, heat, near, BANK, seed);
                }
            }
            System.arraycopy(vx, 0, px, 0, ACROSS);
            System.arraycopy(vy, 0, py, 0, ACROSS);
            System.arraycopy(vz, 0, pz, 0, ACROSS);
            System.arraycopy(vg, 0, pg, 0, ACROSS);
            System.arraycopy(vu, 0, pu, 0, ACROSS);
            have = true;
        }
        if (have) {
            // The front: a bank across the toe, down into the ground.
            double a = along + seed;
            for (int k = 0; k < ACROSS - 1; k++) {
                v(out, px[k], py[k], pz[k], ox, oy, oz, a + k * 0.4, 0.0, speed, heat, 1.0F, BANK, seed);
                v(out, px[k + 1], py[k + 1], pz[k + 1], ox, oy, oz, a + (k + 1) * 0.4, 0.0, speed, heat, 1.0F, BANK, seed);
                v(out, px[k + 1], pg[k + 1], pz[k + 1], ox, oy, oz, a + (k + 1) * 0.4, py[k + 1] - pg[k + 1], speed, heat, 1.0F, BANK, seed);
                v(out, px[k], pg[k], pz[k], ox, oy, oz, a + k * 0.4, py[k] - pg[k], speed, heat, 1.0F, BANK, seed);
            }
        }
    }

    private static void v(MeshBuffer out, double x, double y, double z, double ox, double oy, double oz, double u, double w, float speed,
                          float heat, float near, int part, float seed) {
        out.vertex(x - ox, y - oy, z - oz, u, w, speed, heat, near, 1.0F, 0, 1, 0, part, seed);
    }

    /** The top of the ground at a column (first air above it), under any trees and plants. */
    private int top(ClientLevel level, int x, int z) {
        long key = ((long) x << 32) ^ (z & 0xFFFFFFFFL);
        Integer cached = tops.get(key);
        if (cached != null) {
            return cached;
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int k = 0; k < 16 && y > level.getMinY() + 1; k++) {
            pos.set(x, y - 1, z);
            var st = level.getBlockState(pos);
            if (st.is(net.minecraft.tags.BlockTags.LOGS) || st.is(net.minecraft.tags.BlockTags.LEAVES)
                || st.is(dev.storms.registry.ModBlocks.CHARRED_LOG.get())) {
                y--;
            } else {
                break;
            }
        }
        tops.put(key, y);
        return y;
    }

    /** At a block corner: the highest of the four columns around it. */
    private int corner(ClientLevel level, int x, int z) {
        long key = ((long) x << 32) ^ (z & 0xFFFFFFFFL);
        Integer cached = corners.get(key);
        if (cached != null) {
            return cached;
        }
        int h = Math.max(Math.max(top(level, x - 1, z - 1), top(level, x, z - 1)), Math.max(top(level, x - 1, z), top(level, x, z)));
        corners.put(key, h);
        return h;
    }

    /**
     * A smooth surface over the land that no block pokes through: the corners' heights,
     * interpolated across each block.
     */
    private double envelope(ClientLevel level, double x, double z) {
        int ix = (int) Math.floor(x);
        int iz = (int) Math.floor(z);
        double fx = x - ix;
        double fz = z - iz;
        double a = corner(level, ix, iz);
        double b = corner(level, ix + 1, iz);
        double c = corner(level, ix, iz + 1);
        double d = corner(level, ix + 1, iz + 1);
        return Noise.lerp(fz, Noise.lerp(fx, a, b), Noise.lerp(fx, c, d));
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
                lakeVertex(out, v, r0, r, a0, y, heat, seed, camX, camY, camZ);
                lakeVertex(out, v, r1, r, a0, y, heat, seed, camX, camY, camZ);
                lakeVertex(out, v, r1, r, a1, y, heat, seed, camX, camY, camZ);
                lakeVertex(out, v, r0, r, a1, y, heat, seed, camX, camY, camZ);
            }
        }
    }

    /** Colour b: how far out toward the shore, for the shader's shore band. */
    private static void lakeVertex(MeshBuffer out, Volcano v, double r, double total, double a, double y, float heat, float seed,
                                   double camX, double camY, double camZ) {
        double ox = Math.cos(a) * r;
        double oz = Math.sin(a) * r;
        out.vertex(v.x + ox - camX, y - camY, v.z + oz - camZ, ox + 50.0, oz + 50.0, 0.3F, heat, (float) (r / total), 1.0F, 0, 1, 0, LAKE,
            seed);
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
