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
    private final double[] dir = new double[2];

    private CoastWater(ShallowWater water) {
        this.water = water;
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

    /** Whether the tsunamis have all been and gone over this stretch of coast. */
    public boolean done() {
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
        tsunamis = now;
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
            return sum;
        }

        @Override
        public void direction(double x, double z, double[] out) {
            double best = -1.0;
            out[0] = 1.0;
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
