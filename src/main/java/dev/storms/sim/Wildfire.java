package dev.storms.sim;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * A wildfire, on a grid of cells {@link #CELL} blocks across. A cell catches from a burning
 * neighbour by how much there is to burn in it and how the wind blows: fast downwind, slowly
 * against it, not at all where there's nothing to burn (water, sand, rock, bare ground, a burn
 * scar). In a strong wind, sparks carried ahead start spot fires beyond the front. A cell burns
 * for a while, the longer the more fuel it holds (grass flashes over, a wood's crowns burn on),
 * then it's burned out. Rain falling on a burning cell douses it, and it smokes heavily for a
 * while after.
 *
 * <p>The world is reached only through {@link Land}, so the spread can be tested on its own.
 */
public final class Wildfire {
    /** Blocks along each side of a cell. */
    public static final int CELL = 4;
    /** How far from where it started a fire may reach, blocks. */
    public static final double MAX_RADIUS = 520.0;
    public static final int MAX_BURNING = 900;
    public static final int MAX_CELLS = 40000;
    /** How long a doused cell goes on smoking, ticks. */
    public static final int SMOKE_TICKS = 1600;

    public enum State { BURNING, BURNED, DOUSED, BARE }

    public static final class Cell {
        public State state;
        /** How much there is to burn, 0..1. */
        public float fuel;
        /** How much of it is tree crowns, 0..1: the flames stand taller. */
        public float crown;
        /** The ground's height. */
        public int top;
        /** Ticks since it caught (burning), or since it was doused. */
        public int age;
        /** How long it burns, ticks. */
        public int burnTime;
        /** How hard it burned when doused: the more, the bigger the plume. */
        public float smoke;

        /** How fiercely it burns now, 0..1: building up, raging, dying down. */
        public float intensity() {
            if (state != State.BURNING) {
                return 0.0F;
            }
            float t = (float) age / Math.max(1, burnTime);
            float rise = Math.min(1.0F, t / 0.18F);
            float fall = t < 0.6F ? 1.0F : Math.max(0.0F, 1.0F - (t - 0.6F) / 0.4F);
            return rise * fall;
        }

        /** How heavily a doused cell is smoking now, 0..1. */
        public float smoking() {
            if (state != State.DOUSED) {
                return 0.0F;
            }
            return smoke * Math.max(0.0F, 1.0F - (float) age / SMOKE_TICKS);
        }
    }

    /** What the fire burns through: how much fuel each cell holds, and where rain falls. */
    public interface Land {
        /**
         * Fills {@code out} with {fuel 0..1, crown 0..1, ground height} for a cell, and answers
         * whether the land there could be looked at (false where it isn't loaded).
         */
        boolean sample(int cx, int cz, float[] out);

        /** Whether rain is falling hard enough on a cell to put the fire out. */
        boolean raining(int cx, int cz);
    }

    /** What happens to cells, for the world to follow: the land burning, a fire put out. */
    public interface Listener {
        void caught(int cx, int cz, Cell cell);

        default void doused(int cx, int cz, Cell cell) {
        }
    }

    public int id;
    public long seed;
    public int age;
    public final double originX;
    public final double originZ;
    /** The wind it was last driven by, m/s. */
    public double windX;
    public double windZ;
    private final Map<Long, Cell> cells = new HashMap<>();
    private final List<Long> burning = new ArrayList<>();
    private final List<Long> smoking = new ArrayList<>();
    private final float[] sample = new float[3];
    private int burned;

    public Wildfire(int id, long seed, double x, double z) {
        this.id = id;
        this.seed = seed;
        this.originX = x;
        this.originZ = z;
    }

    public static long key(int cx, int cz) {
        return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
    }

    public static int keyX(long key) {
        return (int) (key >> 32);
    }

    public static int keyZ(long key) {
        return (int) key;
    }

    public Cell cell(int cx, int cz) {
        return cells.get(key(cx, cz));
    }

    public Collection<Long> burning() {
        return burning;
    }

    public Collection<Long> smoking() {
        return smoking;
    }

    public Map<Long, Cell> cells() {
        return cells;
    }

    /** Cells burned out (or doused) so far. */
    public int burnedCount() {
        return burned;
    }

    /** Whether it has burned itself out, and the smoke of any doused patch has cleared. */
    public boolean done() {
        return burning.isEmpty() && smoking.isEmpty();
    }

    /** Sets the cell containing block (x, z) alight, if there's anything there to burn. */
    public boolean igniteAt(double x, double z, Land land, Random random, Listener listener) {
        return ignite((int) Math.floor(x / CELL), (int) Math.floor(z / CELL), land, random, listener);
    }

    public boolean ignite(int cx, int cz, Land land, Random random, Listener listener) {
        long k = key(cx, cz);
        Cell c = cells.get(k);
        if (c != null && c.state != State.BARE) {
            return false;
        }
        if (!land.sample(cx, cz, sample) || sample[0] < 0.05F) {
            return false;
        }
        c = new Cell();
        c.fuel = sample[0];
        c.crown = sample[1];
        c.top = (int) sample[2];
        light(k, c, cx, cz, random, listener);
        return true;
    }

    private void light(long k, Cell c, int cx, int cz, Random random, Listener listener) {
        c.state = State.BURNING;
        c.age = 0;
        c.burnTime = (int) ((180 + 700 * c.crown + 220 * c.fuel) * (0.8 + 0.4 * random.nextDouble()));
        cells.put(k, c);
        burning.add(k);
        listener.caught(cx, cz, c);
    }

    /**
     * Moves the fire on by {@code dt} ticks.
     *
     * @param windX the wind, m/s
     * @param dryness 1 for ordinary dry weather: more spreads faster, less slower
     */
    public void step(int dt, double windX, double windZ, double dryness, Random random, Land land, Listener listener) {
        age += dt;
        this.windX = windX;
        this.windZ = windZ;
        double speed = Math.hypot(windX, windZ);
        double wx = speed > 1e-3 ? windX / speed : 0.0;
        double wz = speed > 1e-3 ? windZ / speed : 0.0;
        // How strongly the wind drives the spread downwind and holds it back upwind.
        double drive = Math.min(3.2, 0.3 + speed / 5.0);
        double seconds = dt / 20.0;

        List<Long> current = new ArrayList<>(burning);
        for (long k : current) {
            Cell c = cells.get(k);
            int cx = keyX(k);
            int cz = keyZ(k);
            c.age += dt;
            float heat = c.intensity();
            if (land.raining(cx, cz)) {
                c.state = State.DOUSED;
                c.smoke = Math.max(0.35F, heat) * (0.5F + 0.5F * c.fuel);
                c.age = 0;
                burning.remove(k);
                smoking.add(k);
                burned++;
                listener.doused(cx, cz, c);
                continue;
            }
            if (c.age >= c.burnTime) {
                c.state = State.BURNED;
                burning.remove(k);
                burned++;
                continue;
            }
            if (heat < 0.25F || burning.size() >= MAX_BURNING || cells.size() >= MAX_CELLS) {
                continue;
            }
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    double len = (dx != 0 && dz != 0) ? 1.414 : 1.0;
                    double along = (dx * wx + dz * wz) / len;
                    double wind = Math.exp(drive * along) / Math.exp(drive * 0.6);
                    double p = 0.22 * seconds * heat * dryness * wind / len;
                    spread(cx + dx, cz + dz, p, land, random, listener);
                }
            }
            // Spot fires: sparks carried far downwind on a strong wind, more from burning crowns.
            if (speed > 6.0 && random.nextDouble() < 0.004 * seconds * (speed / 8.0) * (0.3 + c.crown) * heat) {
                double dist = 4.0 + random.nextDouble() * 10.0;
                double ang = Math.atan2(wz, wx) + (random.nextDouble() - 0.5) * 0.6;
                spread(cx + (int) Math.round(Math.cos(ang) * dist), cz + (int) Math.round(Math.sin(ang) * dist), 1.0, land, random, listener);
            }
        }
        for (int i = smoking.size() - 1; i >= 0; i--) {
            Cell c = cells.get(smoking.get(i));
            c.age += dt;
            if (c.age >= SMOKE_TICKS) {
                smoking.remove(i);
            }
        }
    }

    private void spread(int cx, int cz, double p, Land land, Random random, Listener listener) {
        if (random.nextDouble() >= p) {
            return;
        }
        double bx = (cx + 0.5) * CELL - originX;
        double bz = (cz + 0.5) * CELL - originZ;
        if (bx * bx + bz * bz > MAX_RADIUS * MAX_RADIUS) {
            return;
        }
        long k = key(cx, cz);
        Cell c = cells.get(k);
        if (c != null) {
            return;
        }
        if (!land.sample(cx, cz, sample)) {
            return;
        }
        c = new Cell();
        c.fuel = sample[0];
        c.crown = sample[1];
        c.top = (int) sample[2];
        if (c.fuel < 0.05F) {
            c.state = State.BARE;
            cells.put(k, c);
            return;
        }
        // Thin fuel catches less readily.
        if (random.nextDouble() > 0.35 + 0.65 * c.fuel) {
            return;
        }
        light(k, c, cx, cz, random, listener);
    }
}
