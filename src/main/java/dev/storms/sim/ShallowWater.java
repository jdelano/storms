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
    private final float[] still;
    private final double[] dir = new double[2];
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
        this.qx = new float[nx * nz];
        this.qz = new float[nx * nz];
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

    /** The ground's height under a column. */
    public float bed(int i, int j) {
        return bed[j * nx + i];
    }

    /** Changes the ground under a column (a wall knocked down, a hole dug): the water stays as deep. */
    public void setBed(int i, int j, float height) {
        bed[j * nx + i] = height;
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
        ticks++;
    }

    private void fluxes(double dt) {
        for (int j = 0; j < nz; j++) {
            for (int i = 0; i < nx; i++) {
                int c = j * nx + i;
                double ea = bed[c] + depth[c];
                if (i + 1 < nx) {
                    qx[c] = (float) face(qx[c], c, c + 1, ea, dt);
                } else {
                    qx[c] = 0.0F;
                }
                if (j + 1 < nz) {
                    qz[c] = (float) face(qz[c], c, c + nx, ea, dt);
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
        for (int j = 0; j < nz; j++) {
            for (int i = 0; i < nx; i++) {
                int c = j * nx + i;
                double net = -qx[c] - qz[c];
                if (i > 0) {
                    net += qx[c - 1];
                }
                if (j > 0) {
                    net += qz[c - nx];
                }
                depth[c] = (float) Math.max(0.0, depth[c] + net * dt / CELL);
            }
        }
    }

    /**
     * Along the edges, over what's open sea when still, pulls the water toward the waves arriving
     * from far out: the sea's height there and the current a long wave of that height carries.
     */
    private void force(Forcing forcing, double dt) {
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
                double eta = forcing.elevation(x, z);
                double target = Math.max(0.0, h0 + eta);
                depth[c] += (float) ((target - depth[c]) * w);
                // A long wave carries a current u = η·√(g/h) the way it travels.
                forcing.direction(x, z, dir);
                double q = eta * Math.sqrt(G * Math.max(h0, 1.0));
                qx[c] += (float) ((q * dir[0] - qx[c]) * w);
                qz[c] += (float) ((q * dir[1] - qz[c]) * w);
            }
        }
    }
}
