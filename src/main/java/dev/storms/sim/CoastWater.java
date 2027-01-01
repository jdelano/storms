package dev.storms.sim;

import java.util.List;

/**
 * The stretch of sea and coast around a player where a tsunami is worked out as water really
 * moves ({@link ShallowWater}), from just before the sea starts to draw back there until the waves
 * have been and gone. The server runs one to flood the land with real water and sweep things
 * along; the client runs the same to draw the water. Its corner is snapped to a lattice so both
 * set it in the same place, over the same ground, and so work out the same water.
 */
public final class CoastWater {
    /** Columns across. */
    public static final int SIZE = 144;
    /** Blocks across. */
    public static final double SPAN = SIZE * ShallowWater.CELL;
    /** The lattice its corner is snapped to, blocks. */
    private static final double SNAP = 32.0;
    /** How long before the drawback reaches its edge it's set up, seconds. */
    public static final double LEAD_SECONDS = 6.0;

    /** The ground over (or under the water at) a column: the top of its highest solid block. */
    public interface Ground {
        double floor(int x, int z);
    }

    public final ShallowWater water;
    private List<Tsunami> tsunamis = List.of();
    private List<StormState> hurricanes = List.of();
    private final double[] dir = new double[2];
    /** Which way the open sea lies across this stretch of coast (from its middle toward its open water), or zeros. */
    private final double seaX;
    private final double seaZ;

    private CoastWater(ShallowWater water) {
        this.water = water;
        double sx = 0.0;
        double sz = 0.0;
        double half = SIZE * 0.5;
        for (int j = 0; j < SIZE; j++) {
            for (int i = 0; i < SIZE; i++) {
                if (water.depth(i, j) >= 3.0) {
                    sx += i + 0.5 - half;
                    sz += j + 0.5 - half;
                }
            }
        }
        double l = Math.hypot(sx, sz);
        this.seaX = l < SIZE ? 0.0 : sx / l;
        this.seaZ = l < SIZE ? 0.0 : sz / l;
    }

    /** Whether a hurricane's storm surge may reach a coast grid round (px, pz). */
    public static boolean surgeNear(StormState s, double px, double pz) {
        return s.isHurricane() && Math.hypot(px - s.x, pz - s.z) < s.radius * 1.1 + SPAN * 0.6;
    }

    /** Where the corner goes for a player at {@code p} (x or z). */
    public static double corner(double p) {
        return Math.floor((p - SPAN * 0.5) / SNAP) * SNAP;
    }

    /** Sets one up around a player, reading the ground over it. */
    public static CoastWater around(double px, double pz, double sea, Ground ground) {
        double ox = corner(px);
        double oz = corner(pz);
        float[] bed = new float[SIZE * SIZE];
        for (int j = 0; j < SIZE; j++) {
            for (int i = 0; i < SIZE; i++) {
                int x = (int) Math.floor(ox + (i + 0.5) * ShallowWater.CELL);
                int z = (int) Math.floor(oz + (j + 0.5) * ShallowWater.CELL);
                bed[j * SIZE + i] = (float) ground.floor(x, z);
            }
        }
        return new CoastWater(new ShallowWater(SIZE, SIZE, ox, oz, sea, bed));
    }

    /** Whether one set up for a player at (px, pz) now would be this one. */
    public boolean sameAs(double px, double pz) {
        return corner(px) == water.originX && corner(pz) == water.originZ;
    }

    /** Whether a tsunami's drawback will reach a coast grid around (px, pz) within the lead time. */
    public static boolean coming(Tsunami t, double px, double pz) {
        double d = Math.max(0.0, Math.hypot(px - t.x, pz - t.z) - SPAN * 0.75);
        double since = t.secondsSinceArrival(d, t.age);
        return since > -LEAD_SECONDS && since < t.trainSeconds() + 30.0;
    }

    /** Whether the tsunamis have all been and gone over this stretch of coast, and no hurricane's surge is near. */
    public boolean done() {
        double mx = water.originX + SPAN * 0.5;
        double mz = water.originZ + SPAN * 0.5;
        for (StormState s : hurricanes) {
            if (surgeNear(s, mx, mz)) {
                return false;
            }
        }
        double cx = water.originX + SPAN * 0.5;
        double cz = water.originZ + SPAN * 0.5;
        for (Tsunami t : tsunamis) {
            double d = Math.hypot(cx - t.x, cz - t.z) + SPAN * 0.75;
            if (t.secondsSinceArrival(d, t.age) < t.trainSeconds() + 40.0) {
                return false;
            }
        }
        return true;
    }

    /** Runs the water on a tick, with the waves of these tsunamis arriving from far out. */
    public void tick(List<Tsunami> now) {
        tick(now, List.of());
    }

    /**
     * Runs the water on a tick, with the waves of these tsunamis arriving from far out and the sea
     * piled up by these hurricanes' storm surge.
     */
    public void tick(List<Tsunami> now, List<StormState> storms) {
        tsunamis = now;
        hurricanes = storms;
        water.tick(forcing);
    }

    /** Whether a world position is well inside, clear of the band along the edges held to the far-off sea. */
    public boolean covers(double x, double z) {
        double margin = (ShallowWater.SPONGE + 2) * ShallowWater.CELL;
        return x >= water.originX + margin && z >= water.originZ + margin && x < water.originX + SPAN - margin
            && z < water.originZ + SPAN - margin;
    }

    private final ShallowWater.Forcing forcing = new ShallowWater.Forcing() {
        @Override
        public double elevation(double x, double z) {
            double sum = 0.0;
            for (Tsunami t : tsunamis) {
                sum += t.farField(x, z);
            }
            double surge = 0.0;
            for (StormState s : hurricanes) {
                surge = Math.max(surge, StormSurge.at(s, x, z, seaX, seaZ));
            }
            return sum + surge;
        }

        @Override
        public void direction(double x, double z, double[] out) {
            // A surge rises slowly: no current is pushed in with it, only with a tsunami's waves.
            double best = 0.05;
            out[0] = 0.0;
            out[1] = 0.0;
            for (Tsunami t : tsunamis) {
                double h = Math.abs(t.farField(x, z));
                if (h > best) {
                    best = h;
                    double dx = x - t.x;
                    double dz = z - t.z;
                    double l = Math.max(1e-6, Math.hypot(dx, dz));
                    out[0] = dx / l;
                    out[1] = dz / l;
                }
            }
        }
    };
}
