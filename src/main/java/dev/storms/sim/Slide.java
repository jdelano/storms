package dev.storms.sim;

import dev.storms.physics.Noise;

/**
 * A landslide or an avalanche: a mass breaking away from a steep slope and racing down it,
 * gathering speed while the slope is steep and losing it to friction on the flat until it stops
 * and piles up. Both are worked out the same way, as a block sliding along the path it takes: its
 * speed squared grows with every block it drops and shrinks with every block it runs, so where it
 * goes and how far depends on the land. A landslide (soil and rock) is held back by friction
 * more, and runs out shorter and slower; an avalanche (snow) runs fast and far.
 *
 * <p>The path is found once, at the start: down the slope, by its steepness. Where the slope is
 * steep the mass tears material away; where it has slowed on the gentle ground at the bottom it
 * lays it down.
 */
public final class Slide {
    public enum Kind { LANDSLIDE, AVALANCHE }

    public static final int MAX_POINTS = 320;
    /** Gravity for the slide, blocks per tick², scaled for a mass on a slope. */
    private static final double G = 0.06;

    public interface Terrain {
        double height(int x, int z);

        /** Whether the column is under water: a slide that reaches water stops there. */
        boolean water(int x, int z);
    }

    public int id;
    public final long seed;
    public final Kind kind;
    public final double[] xs = new double[MAX_POINTS];
    public final double[] zs = new double[MAX_POINTS];
    public final double[] ys = new double[MAX_POINTS];
    public final float[] widths = new float[MAX_POINTS];
    /** How fast it runs at each point, blocks per tick. */
    public final float[] speeds = new float[MAX_POINTS];
    public int count;
    /** How far its front has got, in points (a block apart). */
    public double front;
    public int age;
    /** Ticks since it stopped. */
    public int stoppedFor;
    /** The size it was started with: how wide the slab that breaks away is. */
    public final double width;

    public Slide(int id, long seed, Kind kind, double width) {
        this.id = id;
        this.seed = seed;
        this.kind = kind;
        this.width = width;
    }

    /** How much friction holds it back: the drop per block run it needs to keep going. */
    public double friction() {
        return kind == Kind.AVALANCHE ? 0.22 : 0.36;
    }

    /** The slope, as drop per block, it needs to start: about 30° for snow, 38° for soil. */
    public double releaseSlope() {
        return kind == Kind.AVALANCHE ? 0.55 : 0.75;
    }

    /** Whether the mass tears material away at point {@code i} (or lays it down). */
    public boolean eroding(int i) {
        if (i + 1 >= count) {
            return false;
        }
        return ys[i] - ys[i + 1] > 0.35 && speeds[i] < speeds[i + 1] + 0.5 || i < count / 3;
    }

    public boolean moving() {
        return front < count - 1;
    }

    /** Whether it's over, the dust settled. */
    public boolean done() {
        return !moving() && stoppedFor > 400;
    }

    /**
     * Follows the slope down from where it breaks away: by the steepest way down, holding its
     * course where the ground levels out, until friction stops it or it reaches water.
     */
    public void trace(double startX, double startZ, Terrain terrain) {
        double px = startX;
        double pz = startZ;
        double dx = 0.0;
        double dz = 0.0;
        double energy = 0.02;
        count = 0;
        for (int i = 0; i < MAX_POINTS; i++) {
            int bx = (int) Math.floor(px);
            int bz = (int) Math.floor(pz);
            double here = terrain.height(bx, bz);
            xs[count] = px;
            zs[count] = pz;
            ys[count] = here;
            double grow = Math.min(1.0, 0.45 + i / 25.0);
            widths[count] = (float) (width * grow * (0.85 + 0.3 * Noise.smooth(seed, i / 8.0)));
            speeds[count] = (float) Math.sqrt(2.0 * G * energy);
            count++;
            if (terrain.water(bx, bz)) {
                break;
            }
            // The way down: the slope around here, and some of the way it was already going.
            double gx = terrain.height(bx + 2, bz) - terrain.height(bx - 2, bz);
            double gz = terrain.height(bx, bz + 2) - terrain.height(bx, bz - 2);
            double nx = dx * 0.6 - gx * 0.25 + Noise.smooth(seed + 3, i / 10.0) * 0.06;
            double nz = dz * 0.6 - gz * 0.25 + Noise.smooth(seed + 5, i / 10.0) * 0.06;
            if (i == 0) {
                // Breaking away: straight down the steepest way from here.
                double best = Double.MAX_VALUE;
                for (int k = 0; k < 16; k++) {
                    double a = k * Math.PI / 8.0;
                    double h = terrain.height((int) Math.floor(px + Math.cos(a) * 2.0), (int) Math.floor(pz + Math.sin(a) * 2.0));
                    if (h < best) {
                        best = h;
                        nx = Math.cos(a);
                        nz = Math.sin(a);
                    }
                }
            }
            double len = Math.hypot(nx, nz);
            if (len < 1e-4) {
                break;
            }
            nx /= len;
            nz /= len;
            double tx = px + nx;
            double tz = pz + nz;
            double next = terrain.height((int) Math.floor(tx), (int) Math.floor(tz));
            if (next > here + 1.0) {
                break;
            }
            energy += (here - next) - friction();
            if (energy <= 0.0 && i > 2) {
                break;
            }
            energy = Math.max(energy, 0.0);
            dx = nx;
            dz = nz;
            px = tx;
            pz = tz;
        }
    }

    /** Moves the front on by {@code dt} ticks, at the speed the mass has where it is. */
    public void step(int dt) {
        age += dt;
        if (!moving()) {
            stoppedFor += dt;
            return;
        }
        int i = (int) front;
        double v = Math.max(0.12, speeds[Math.min(count - 1, i)]);
        front = Math.min(count - 1, front + v * dt);
    }

    /** Its speed at the front now, blocks per tick. */
    public double frontSpeed() {
        return moving() ? Math.max(0.12, speeds[Math.min(count - 1, (int) front)]) : 0.0;
    }
}
