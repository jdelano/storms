package dev.storms.sim;

/**
 * Water over the land as it really moves in a tsunami: the 2D shallow-water equations on a grid of
 * columns, each holding its depth of water over the ground, with the flow between neighbours
 * driven by the slope of the water's surface. A long wave runs at √(g·h), so it slows as the sea
 * shallows, bunches up and grows taller, steepens into a breaking bore, runs up the beach as far
 * as its momentum carries it, pours around buildings and down into hollows, and drains back out to
 * sea. Before it, the sea draws back off the shore.
 *
 * <p>Flows are kept on the faces between columns (a staggered grid). Each tick the flow across a
 * face is pushed by gravity down the surface's slope, in proportion to the depth over the higher
 * of the two beds, held back by friction with the ground (more of it in shallow water), and never
 * allowed to take more water out of a column than it holds, so the land stays dry until the water
 * reaches it. Depths then change by what flows in and out, so water is never made or lost. Along
 * the grid's edges a band of open sea is pulled toward the waves arriving from far out, which both
 * brings them in and lets waves reflected off the coast run out again.
 *
 * <p>Units are blocks and ticks. Gravity is scaled so a long wave crosses open sea 25 blocks deep at
 * {@link Tsunami#SPEED}, which keeps the waves at a pace a player can watch.
 */
public final class ShallowWater {
    /** Blocks across a column of the grid. */
    public static final double CELL = 2.0;
    /** Gravity, blocks per tick²: a long wave runs at √(G·h). */
    public static final double G = Tsunami.SPEED * Tsunami.SPEED / 25.0;
    /** Water thinner than this is a wet film, not water that flows. */
    public static final double DRY = 0.03;
    /** Drag of the ground on the flow: Manning-like, so it tells most in shallow water. */
    private static final double FRICTION = 0.012;
    /** Steps a tick: keeps the fastest waves well within a column a step. */
    private static final int STEPS = 2;
    /**
     * How fast water standing on the land (above the still sea) soaks away into the ground, blocks
     * a tick: a puddle a block deep in half a minute, a thin sheet in moments, so the land dries
     * once the sea has gone back instead of staying under a film of water for ever.
     */
    public static final float SOAK = 0.0018F;
    /** Width of the band along the edges held to the arriving waves, in columns. */
    public static final int SPONGE = 8;

    /** How the waves arrive from far out: the sea's height above its level, and the current. */
    public interface Forcing {
        /** Height of the sea above its still level at a point now, blocks (negative as it draws back). */
        double elevation(double x, double z);

        /** Unit direction the waves travel at a point: {x, z}. */
        void direction(double x, double z, double[] out);
    }

    public final int nx;
    public final int nz;
    /** World position of the grid's corner (the low x, low z corner of column 0, 0). */
    public final double originX;
    public final double originZ;
    /** The sea's still level: the height of its surface, blocks. */
    public final double sea;
    private final float[] bed;
    private final float[] depth;
    private final float[] prev;
    /** Flow across the face from column (i, j) to (i + 1, j), and to (i, j + 1): blocks² a tick. */
    private final float[] qx;
    private final float[] qz;
    private final float[] oqx;
    private final float[] oqz;
    private final float[] still;
    /**
     * How muddy the water in each column is, 0 (clear sea) to 1 (a brown torrent): picked up where
     * it runs over the land, carried along with it, settling out slowly in deep water. A wave
     * coming in from the sea is clear; it browns only once it has churned over the ground, and the
     * backwash carries brown water back out to sea.
     */
    private final float[] silt;
    private final float[] osilt;
    private final double[] dir = new double[2];
    private final double[] mid = new double[2];
    /** Along the edges, 1 where land lies between a column and where the waves come from (within the grid). */
    private float[] shadow;
    private double shadowX;
    private double shadowZ;
    /**
     * No open water along the edges faces the waves straight on (a bay turned away from them, or
     * behind a headland): they come in round the land, through whatever deep water runs off the
     * edges.
     */
    private boolean roundabout;
    private int ticks;

    /**
     * A grid of {@code nx} by {@code nz} columns with its corner at (originX, originZ), over ground
     * whose height (the top of the highest solid block, so 64 for ground at y 63) is given per
     * column, and still sea filling everything below {@code sea}.
     */
    public ShallowWater(int nx, int nz, double originX, double originZ, double sea, float[] ground) {
        if (ground.length != nx * nz) {
            throw new IllegalArgumentException("ground must have nx * nz heights");
        }
        this.nx = nx;
        this.nz = nz;
        this.originX = originX;
        this.originZ = originZ;
        this.sea = sea;
        this.bed = ground.clone();
        this.depth = new float[nx * nz];
        this.prev = new float[nx * nz];
        this.still = new float[nx * nz];
        this.silt = new float[nx * nz];
        this.osilt = new float[nx * nz];
        this.qx = new float[nx * nz];
        this.qz = new float[nx * nz];
        this.oqx = new float[nx * nz];
        this.oqz = new float[nx * nz];
        for (int c = 0; c < bed.length; c++) {
            depth[c] = (float) Math.max(0.0, sea - bed[c]);
            still[c] = depth[c];
            prev[c] = depth[c];
        }
    }

    /** Ticks it has run. */
    public int ticks() {
        return ticks;
    }

    /** For tests: whether the waves are let in round the land, and how many edge columns are in the lee of it. */
    public String edges() {
        int shaded = 0;
        if (shadow != null) {
            for (float f : shadow) {
                if (f > 0.5F) {
                    shaded++;
                }
            }
        }
        return (roundabout ? "round the land" : "straight in") + ", " + shaded + " edge columns in the lee";
    }

    /**
     * Takes over the water of another grid on the same lattice where the two overlap: the height
     * of its surface and its flow. What this one covers and the other didn't starts as still sea.
     */
    public void continueFrom(ShallowWater o) {
        double di = (o.originX - originX) / CELL;
        double dj = (o.originZ - originZ) / CELL;
        int oi = (int) Math.round(di);
        int oj = (int) Math.round(dj);
        if (Math.abs(di - oi) > 1e-6 || Math.abs(dj - oj) > 1e-6) {
            return;
        }
        for (int j = 0; j < nz; j++) {
            int j2 = j - oj;
            if (j2 < 0 || j2 >= o.nz) {
                continue;
            }
            for (int i = 0; i < nx; i++) {
                int i2 = i - oi;
                if (i2 < 0 || i2 >= o.nx) {
                    continue;
                }
                int c = j * nx + i;
                int c2 = j2 * o.nx + i2;
                float s = o.depth[c2] > DRY ? o.bed[c2] + o.depth[c2] : Math.min(o.bed[c2], (float) sea);
                depth[c] = Math.max(0.0F, s - bed[c]);
                prev[c] = depth[c];
                qx[c] = o.qx[c2];
                qz[c] = o.qz[c2];
                silt[c] = o.silt[c2];
            }
        }
        ticks = o.ticks;
    }

    /** The ground's height under a column. */
    public float bed(int i, int j) {
        return bed[j * nx + i];
    }

    /** Changes the ground under a column (a wall knocked down, a hole dug): the water stays as deep. */
    public void setBed(int i, int j, float height) {
        bed[j * nx + i] = height;
    }

    /** How muddy the water in a column is, 0 (clear) to 1. */
    public float silt(int i, int j) {
        return silt[j * nx + i];
    }

    /** Water depth in a column now. */
    public float depth(int i, int j) {
        return depth[j * nx + i];
    }

    /** Water depth in a column a fraction of the way from the last tick to this one. */
    public float depth(int i, int j, float partial) {
        int c = j * nx + i;
        return prev[c] + (depth[c] - prev[c]) * partial;
    }

    /** Height of the water's surface over a column (its ground, if dry). */
    public double surface(int i, int j) {
        int c = j * nx + i;
        return bed[c] + depth[c];
    }

    /** The current in a column, blocks a tick: {x, z}; zero where it's too shallow to say. */
    public void velocity(int i, int j, double[] out) {
        int c = j * nx + i;
        double h = depth[c];
        if (h < 0.1) {
            out[0] = 0.0;
            out[1] = 0.0;
            return;
        }
        double fx = 0.5 * (qx[c] + (i > 0 ? qx[c - 1] : qx[c]));
        double fz = 0.5 * (qz[c] + (j > 0 ? qz[c - nx] : qz[c]));
        out[0] = fx / h;
        out[1] = fz / h;
    }

    /** Whether a world position is inside the grid. */
    public boolean contains(double x, double z) {
        double fi = (x - originX) / CELL;
        double fj = (z - originZ) / CELL;
        return fi >= 0 && fj >= 0 && fi < nx && fj < nz;
    }

    /** Column index for a world x (may be outside the grid). */
    public int column(double x) {
        return (int) Math.floor((x - originX) / CELL);
    }

    /** Row index for a world z (may be outside the grid). */
    public int row(double z) {
        return (int) Math.floor((z - originZ) / CELL);
    }

    /**
     * Height of the water's surface at a world position, smoothly between columns, or NaN where
     * there's no water (or it's outside the grid).
     */
    public double surfaceAt(double x, double z) {
        double fi = (x - originX) / CELL - 0.5;
        double fj = (z - originZ) / CELL - 0.5;
        int i0 = (int) Math.floor(fi);
        int j0 = (int) Math.floor(fj);
        double tx = fi - i0;
        double tz = fj - j0;
        double sum = 0.0;
        double weight = 0.0;
        for (int dj = 0; dj <= 1; dj++) {
            for (int di = 0; di <= 1; di++) {
                int i = Math.min(nx - 1, Math.max(0, i0 + di));
                int j = Math.min(nz - 1, Math.max(0, j0 + dj));
                int c = j * nx + i;
                if (depth[c] <= DRY) {
                    continue;
                }
                double w = (di == 0 ? 1.0 - tx : tx) * (dj == 0 ? 1.0 - tz : tz);
                sum += (bed[c] + depth[c]) * w;
                weight += w;
            }
        }
        return weight <= 1e-6 ? Double.NaN : sum / weight;
    }

    /** Water depth at a world position (0 where dry or outside the grid). */
    public double depthAt(double x, double z) {
        int i = column(x);
        int j = row(z);
        if (i < 0 || j < 0 || i >= nx || j >= nz) {
            return 0.0;
        }
        return depth[j * nx + i];
    }

    /** All the water in the grid, blocks³: for tests. */
    public double volume() {
        double v = 0.0;
        for (float d : depth) {
            v += d;
        }
        return v * CELL * CELL;
    }

    /** Runs the water on by a tick, with the waves arriving from far out given by {@code forcing} (or none). */
    public void tick(Forcing forcing) {
        System.arraycopy(depth, 0, prev, 0, depth.length);
        double dt = 1.0 / STEPS;
        for (int s = 0; s < STEPS; s++) {
            if (forcing != null) {
                force(forcing, dt);
            }
            fluxes(dt);
            limit(dt);
            transport(dt);
        }
        for (int c = 0; c < depth.length; c++) {
            if (depth[c] > 0.0F && bed[c] >= sea) {
                depth[c] = Math.max(0.0F, depth[c] - SOAK);
            }
        }
        stir();
        ticks++;
    }

    /**
     * How much of each face's own flow it keeps, step to step, the rest blended from the faces on
     * either side of it along the flow: a touch of numerical diffusion that stops the flow breaking
     * up into a zigzag from column to column at a steep front (de Almeida et al., 2012), which
     * otherwise shows as spikes of water standing up out of the flood.
     */
    private static final double KEEP = 0.8;

    private void fluxes(double dt) {
        System.arraycopy(qx, 0, oqx, 0, qx.length);
        System.arraycopy(qz, 0, oqz, 0, qz.length);
        double side = 0.5 * (1.0 - KEEP);
        for (int j = 0; j < nz; j++) {
            for (int i = 0; i < nx; i++) {
                int c = j * nx + i;
                double ea = bed[c] + depth[c];
                if (i + 1 < nx) {
                    double before = i > 0 ? oqx[c - 1] : oqx[c];
                    double after = i + 2 < nx ? oqx[c + 1] : oqx[c];
                    qx[c] = (float) face(KEEP * oqx[c] + side * (before + after), c, c + 1, ea, dt);
                } else {
                    qx[c] = 0.0F;
                }
                if (j + 1 < nz) {
                    double before = j > 0 ? oqz[c - nx] : oqz[c];
                    double after = j + 2 < nz ? oqz[c + nx] : oqz[c];
                    qz[c] = (float) face(KEEP * oqz[c] + side * (before + after), c, c + nx, ea, dt);
                } else {
                    qz[c] = 0.0F;
                }
            }
        }
    }

    /** The flow across one face, from column a to column b, a step on. */
    private double face(double q, int a, int b, double ea, double dt) {
        double eb = bed[b] + depth[b];
        // The water able to cross: what stands above the higher of the two beds.
        double h = Math.max(ea, eb) - Math.max(bed[a], bed[b]);
        if (h <= DRY) {
            return 0.0;
        }
        q -= dt * G * h * (eb - ea) / CELL;
        // Friction with the ground, worst in shallow water: drag ∝ u², as q|q|/h².
        double drag = FRICTION * Math.abs(q) / (h * h) * dt;
        return q / (1.0 + drag);
    }

    /** Scales back the flows out of any column that would lose more water than it holds. */
    private void limit(double dt) {
        for (int j = 0; j < nz; j++) {
            for (int i = 0; i < nx; i++) {
                int c = j * nx + i;
                double out = 0.0;
                if (qx[c] > 0) {
                    out += qx[c];
                }
                if (qz[c] > 0) {
                    out += qz[c];
                }
                if (i > 0 && qx[c - 1] < 0) {
                    out -= qx[c - 1];
                }
                if (j > 0 && qz[c - nx] < 0) {
                    out -= qz[c - nx];
                }
                double leaving = out * dt / CELL;
                if (leaving <= depth[c] || leaving <= 0.0) {
                    continue;
                }
                float k = (float) (depth[c] / leaving);
                if (qx[c] > 0) {
                    qx[c] *= k;
                }
                if (qz[c] > 0) {
                    qz[c] *= k;
                }
                if (i > 0 && qx[c - 1] < 0) {
                    qx[c - 1] *= k;
                }
                if (j > 0 && qz[c - nx] < 0) {
                    qz[c - nx] *= k;
                }
            }
        }
    }

    private void transport(double dt) {
        System.arraycopy(silt, 0, osilt, 0, silt.length);
        for (int j = 0; j < nz; j++) {
            for (int i = 0; i < nx; i++) {
                int c = j * nx + i;
                double net = -qx[c] - qz[c];
                // The mud goes with the water, each face carrying the mud of the column it comes from.
                double mud = -qx[c] * (qx[c] > 0 ? osilt[c] : i + 1 < nx ? osilt[c + 1] : osilt[c])
                    - qz[c] * (qz[c] > 0 ? osilt[c] : j + 1 < nz ? osilt[c + nx] : osilt[c]);
                if (i > 0) {
                    net += qx[c - 1];
                    mud += qx[c - 1] * (qx[c - 1] > 0 ? osilt[c - 1] : osilt[c]);
                }
                if (j > 0) {
                    net += qz[c - nx];
                    mud += qz[c - nx] * (qz[c - nx] > 0 ? osilt[c - nx] : osilt[c]);
                }
                double before = depth[c];
                double after = Math.max(0.0, before + net * dt / CELL);
                depth[c] = (float) after;
                if (after > DRY) {
                    silt[c] = (float) Math.clamp((osilt[c] * before + mud * dt / CELL) / after, 0.0, 1.0);
                }
            }
        }
    }

    /**
     * The water picks up mud where it runs over the land (faster, the faster it runs), churns a
     * little sand up where it breaks fast over the shallows, and lets it settle out in deep water.
     */
    private void stir() {
        for (int j = 0; j < nz; j++) {
            for (int i = 0; i < nx; i++) {
                int c = j * nx + i;
                double d = depth[c];
                if (d <= DRY) {
                    continue;
                }
                double ux = (qx[c] + (i > 0 ? qx[c - 1] : qx[c])) * 0.5 / d;
                double uz = (qz[c] + (j > 0 ? qz[c - nx] : qz[c])) * 0.5 / d;
                double speed = Math.hypot(ux, uz);
                double rate;
                if (bed[c] >= sea) {
                    rate = 0.008 + 0.05 * Math.min(1.0, speed / 0.4);
                } else if (bed[c] > sea - 3.0) {
                    rate = 0.012 * Math.min(1.0, speed / 0.5);
                } else {
                    silt[c] *= 0.998F;
                    continue;
                }
                silt[c] += (float) ((1.0 - silt[c]) * rate);
            }
        }
    }

    /**
     * Works out which columns along the edges are in the lee of land, looking back the way waves
     * travelling (dx, dz) come from, as far as the grid goes.
     */
    private void shade(double dx, double dz) {
        if (shadow == null) {
            shadow = new float[nx * nz];
        }
        shadowX = dx;
        shadowZ = dz;
        int entries = 0;
        for (int j = 0; j < nz; j++) {
            int ej = Math.min(j, nz - 1 - j);
            for (int i = 0; i < nx; i++) {
                int e = Math.min(ej, Math.min(i, nx - 1 - i));
                int c = j * nx + i;
                shadow[c] = 0.0F;
                if (e >= SPONGE || still[c] < 1.0) {
                    continue;
                }
                double fi = i + 0.5;
                double fj = j + 0.5;
                while (true) {
                    fi -= dx;
                    fj -= dz;
                    int ii = (int) Math.floor(fi);
                    int jj = (int) Math.floor(fj);
                    if (ii < 0 || jj < 0 || ii >= nx || jj >= nz) {
                        break;
                    }
                    if (bed[jj * nx + ii] > sea + 1.0) {
                        shadow[c] = 1.0F;
                        break;
                    }
                }
                double ex = (i == e ? -1.0 : 0.0) + (nx - 1 - i == e ? 1.0 : 0.0);
                double ez = (j == e ? -1.0 : 0.0) + (nz - 1 - j == e ? 1.0 : 0.0);
                if (shadow[c] == 0.0F && still[c] >= 6.0 && -(ex * dx + ez * dz) > 0.2) {
                    entries++;
                }
            }
        }
        roundabout = entries < 6;
        if (roundabout) {
            java.util.Arrays.fill(shadow, 0.0F);
        }
    }

    /**
     * Along the edges, over what's open sea when still, pulls the water toward the waves arriving
     * from far out: the sea's height there and the current a long wave of that height carries.
     * Only where the waves come in: over deep water on the side they come from. Everywhere else
     * along the edges (the far side, shallow water, a lake or river that runs off the edge) the
     * water is only let out and settled back to the still sea, so no wave comes in from behind
     * the land, or from where there's no open sea for it to cross.
     */
    private void force(Forcing forcing, double dt) {
        forcing.direction(originX + nx * CELL * 0.5, originZ + nz * CELL * 0.5, mid);
        boolean travelling = mid[0] != 0.0 || mid[1] != 0.0;
        if (travelling && (shadow == null || mid[0] * shadowX + mid[1] * shadowZ < 0.985)) {
            shade(mid[0], mid[1]);
        }
        for (int j = 0; j < nz; j++) {
            int ej = Math.min(j, nz - 1 - j);
            for (int i = 0; i < nx; i++) {
                int e = Math.min(ej, Math.min(i, nx - 1 - i));
                if (e >= SPONGE) {
                    continue;
                }
                int c = j * nx + i;
                double h0 = still[c];
                if (h0 < 1.0) {
                    continue;
                }
                double s = (SPONGE - e) / (double) SPONGE;
                double w = 0.25 * s * s * dt;
                double x = originX + (i + 0.5) * CELL;
                double z = originZ + (j + 0.5) * CELL;
                // The nearest edge's outward normal.
                double ex = (i == e ? -1.0 : 0.0) + (nx - 1 - i == e ? 1.0 : 0.0);
                double ez = (j == e ? -1.0 : 0.0) + (nz - 1 - j == e ? 1.0 : 0.0);
                double el = Math.hypot(ex, ez);
                forcing.direction(x, z, dir);
                double facing = 1.0;
                if (el > 0.0 && (dir[0] != 0.0 || dir[1] != 0.0) && !roundabout) {
                    // Where they leave the grid, they're only let out.
                    facing = Math.clamp((-(ex * dir[0] + ez * dir[1]) / el + 0.35) / 0.35, 0.0, 1.0);
                }
                double open = Math.clamp((h0 - 2.0) / 4.0, 0.0, 1.0);
                if (travelling) {
                    open *= 1.0 - shadow[c];
                }
                double eta = forcing.elevation(x, z) * facing * open;
                double target = Math.max(0.0, h0 + eta);
                depth[c] += (float) ((target - depth[c]) * w);
                // A long wave carries a current u = η·√(g/h) the way it travels.
                double q = eta * Math.sqrt(G * Math.max(h0, 1.0));
                qx[c] += (float) ((q * dir[0] - qx[c]) * w);
                qz[c] += (float) ((q * dir[1] - qz[c]) * w);
            }
        }
    }
}
