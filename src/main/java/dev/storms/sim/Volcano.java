package dev.storms.sim;

import dev.storms.physics.Noise;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A volcano, from waking to dormancy. Where there's no mountain to erupt from, it raises its own:
 * the ground heaves up in a great cone over {@link #BUILD_TICKS}, the summit caving in to a
 * caldera, while the earth shakes. Then it wakes, venting steam and ash, and erupts: magma
 * fountains from the caldera's lava lake and throws out lava bombs, an ash column climbs miles
 * high and spreads into a cloud over the land, lava flows creep down the flanks, and now and then
 * a pyroclastic flow, an avalanche of searing ash and gas, races down a side. It wanes, and the
 * flows stop and cool.
 *
 * <p>What the volcano does to the world, and how the lava finds its way downhill, go through
 * {@link Terrain}, so all of it can be tested on its own.
 */
public final class Volcano {
    public enum Phase { BUILDING, AWAKENING, ERUPTING, WANING, DORMANT }

    /** How long the mountain takes to rise. */
    public static final int BUILD_TICKS = 900;
    public static final int AWAKEN_TICKS = 260;
    public static final int ERUPT_TICKS = 4800;
    public static final int WANE_TICKS = 1200;
    /** How long the flows go on glowing once it's over. */
    public static final int COOL_TICKS = 1600;
    /** Gravity for lava bombs, blocks per tick². */
    public static final double GRAVITY = 0.04;
    public static final int MAX_FLOWS = 7;
    public static final int MAX_FLOW_POINTS = 260;

    /** The land, as a volcano sees it. */
    public interface Terrain {
        /** The ground's height (top of the highest solid block, plus one) at a column. */
        double height(int x, int z);

        /** Whether the column is under water. */
        boolean water(int x, int z);
    }

    public int id;
    public final long seed;
    /** The vent: the middle of the caldera. */
    public final double x;
    public final double z;
    /** The ground the mountain rises from. */
    public final int baseY;
    /** The crest of the caldera's rim. */
    public final int summitY;
    public final double baseRadius;
    public final double calderaRadius;
    /** Whether it raised its own mountain (or erupts from one that was there). */
    public final boolean builds;
    public Phase phase;
    public int phaseTicks;
    public int age;
    public final List<LavaFlow> flows = new ArrayList<>();
    public final List<Pyroclastic> pyroclastic = new ArrayList<>();
    private int nextFlowAt;
    private int nextPyroclasticAt;

    public Volcano(int id, long seed, double x, double z, int baseY, int summitY, double baseRadius, double calderaRadius, boolean builds) {
        this.id = id;
        this.seed = seed;
        this.x = x;
        this.z = z;
        this.baseY = baseY;
        this.summitY = summitY;
        this.baseRadius = baseRadius;
        this.calderaRadius = calderaRadius;
        this.builds = builds;
        this.phase = builds ? Phase.BUILDING : Phase.AWAKENING;
    }

    /** The mountain's height. */
    public int height() {
        return summitY - baseY;
    }

    /** How deep the caldera is below its rim. */
    public double calderaDepth() {
        return Math.min(18.0, 4.0 + calderaRadius * 0.7);
    }

    /** The top of the caldera floor, where the lava lake lies. */
    public double lakeY() {
        return summitY - calderaDepth() + 1.0;
    }

    /**
     * The mountain's height above {@link #baseY}, fully grown, at a distance {@code r} from the
     * vent and a bearing {@code angle}: a caldera, a steep inner wall up to the rim, and flanks
     * that fall away ever more gently, scored with gullies and ridges running down them.
     */
    public double profile(double r, double angle) {
        double h = height();
        double rim = calderaRadius + 3.0;
        if (r <= calderaRadius) {
            // The caldera floor, dished a little.
            double floor = h - calderaDepth();
            return floor + 1.5 * (r / calderaRadius) * (r / calderaRadius);
        }
        if (r <= rim) {
            double t = (r - calderaRadius) / 3.0;
            double floor = h - calderaDepth() + 1.5;
            return floor + (h - floor) * Noise.smoothstep(0.0, 1.0, t);
        }
        if (r >= baseRadius) {
            return 0.0;
        }
        double t = (r - rim) / (baseRadius - rim);
        double flank = Math.pow(1.0 - t, 1.9);
        // Gullies and ridges, deeper down the middle of the flanks; the rim's crest wavers.
        double ridges = Noise.fractal2(seed, angle * 7.0 / Math.PI, r / 14.0) * 4.5 * Math.sin(Math.PI * Math.min(1.0, t * 1.4));
        double crest = Noise.smooth(seed + 3, angle * 4.0 / Math.PI) * 2.0 * (1.0 - t);
        return Math.max(0.0, h * flank + ridges + crest);
    }

    /** How far it has risen, 0..1. */
    public double growth() {
        if (phase != Phase.BUILDING) {
            return 1.0;
        }
        return Math.min(1.0, (double) phaseTicks / BUILD_TICKS);
    }

    /**
     * The mountain's height part-grown, {@code g} 0..1: the middle heaves up first and the bulge
     * spreads out, and the caldera opens only at the end, as the summit caves in.
     */
    public double profileAt(double r, double angle, double g) {
        return grow(profile(r, angle), r, g);
    }

    /** The height part-grown, {@code g} 0..1, where it will be {@code full} fully grown, at {@code r}. */
    public double grow(double full, double r, double g) {
        if (g >= 1.0) {
            return full;
        }
        double local = Noise.smoothstep(0.0, 1.0, g * 1.35 - 0.35 * r / baseRadius);
        if (r < calderaRadius + 3.0) {
            // Until the summit caves in, it's a dome over where the caldera will be.
            double dome = height() * (1.0 - 0.12 * (r / (calderaRadius + 3.0)));
            double collapse = Noise.smoothstep(0.82, 1.0, g);
            full = dome + (full - dome) * collapse;
        }
        return full * local;
    }

    /** 0..1 how hard it's erupting now: building up, pulsing, dying away. */
    public double eruption() {
        return switch (phase) {
            case BUILDING -> 0.0;
            case AWAKENING -> 0.25 * phaseTicks / AWAKEN_TICKS;
            case ERUPTING -> {
                double rise = Math.min(1.0, phaseTicks / 300.0);
                double pulse = 0.78 + 0.22 * Noise.fractal(seed + 7, age / 120.0);
                yield 0.25 + 0.75 * rise * pulse;
            }
            case WANING -> 0.4 * (1.0 - (double) phaseTicks / WANE_TICKS);
            case DORMANT -> 0.0;
        };
    }

    /** 0..1 how hard the ground shakes near the volcano. */
    public double tremor() {
        return switch (phase) {
            case BUILDING -> 0.55 + 0.45 * Math.sin(Math.PI * Math.min(1.0, (double) phaseTicks / BUILD_TICKS));
            case AWAKENING -> 0.4 + 0.3 * phaseTicks / AWAKEN_TICKS;
            case ERUPTING -> 0.2 + 0.3 * eruption();
            case WANING -> 0.15 * (1.0 - (double) phaseTicks / WANE_TICKS);
            case DORMANT -> 0.0;
        };
    }

    /** How high the ash column climbs above the summit. */
    public double columnHeight() {
        return 30.0 + 260.0 * Math.sqrt(eruption());
    }

    /** How far the cloud of ash has spread from the vent. */
    public double ashCloudRadius() {
        return switch (phase) {
            case BUILDING -> 0.0;
            case AWAKENING -> 40.0 * phaseTicks / AWAKEN_TICKS;
            case ERUPTING -> 40.0 + Math.min(1.0, phaseTicks / 2400.0) * 420.0;
            case WANING, DORMANT -> 460.0;
        };
    }

    /** 0..1 how thick the ash cloud is: it thins out once the eruption is over. */
    public double ashCloudDensity() {
        return switch (phase) {
            case BUILDING -> 0.0;
            case AWAKENING -> 0.3 * phaseTicks / AWAKEN_TICKS;
            case ERUPTING -> 0.3 + 0.7 * Math.min(1.0, phaseTicks / 600.0);
            case WANING -> 1.0 - 0.5 * phaseTicks / WANE_TICKS;
            case DORMANT -> Math.max(0.0, 0.5 * (1.0 - (double) phaseTicks / COOL_TICKS));
        };
    }

    /** Whether it's all over: the flows cooled, the ash settled. */
    public boolean done() {
        return phase == Phase.DORMANT && phaseTicks >= COOL_TICKS;
    }

    /**
     * The lava bombs thrown out of the vent on a tick: the same on the server (which drops them
     * where they land) and on every client (which draws them flying). Each is {vx, vy, vz},
     * blocks per tick, from the lava lake.
     */
    public List<double[]> bombsAt(long tick) {
        List<double[]> out = new ArrayList<>();
        double e = eruption();
        if (phase != Phase.ERUPTING || e < 0.3) {
            return out;
        }
        long h = Noise.mix(seed ^ tick * 0x9E3779B97F4A7C15L);
        double rate = 0.6 * e * e;
        double roll = ((h >>> 11) & 0xFFFF) / 65536.0;
        int n = roll < rate * 0.25 ? 2 : roll < rate ? 1 : 0;
        for (int i = 0; i < n; i++) {
            double a = Noise.hash(h, i * 3) * Math.PI;
            double elevation = Math.toRadians(58.0 + 27.0 * (Noise.hash(h, i * 3 + 1) * 0.5 + 0.5));
            double speed = (1.3 + 1.4 * (Noise.hash(h, i * 3 + 2) * 0.5 + 0.5)) * (0.6 + 0.4 * e);
            double horizontal = Math.cos(elevation) * speed;
            out.add(new double[]{Math.cos(a) * horizontal, Math.sin(elevation) * speed, Math.sin(a) * horizontal});
        }
        return out;
    }

    /**
     * Where a lava bomb thrown from the vent with velocity {@code v} lands, and when: {x, y, z,
     * ticks}. It falls back into the caldera if it doesn't clear the rim.
     */
    public double[] landing(double[] v, Terrain terrain) {
        double px = x;
        double py = lakeY() + 1.0;
        double pz = z;
        double vx = v[0];
        double vy = v[1];
        double vz = v[2];
        for (int t = 1; t < 600; t++) {
            px += vx;
            py += vy;
            pz += vz;
            vy -= GRAVITY;
            if (vy < 0) {
                double ground = terrain.height((int) Math.floor(px), (int) Math.floor(pz));
                if (py <= ground) {
                    return new double[]{px, ground, pz, t};
                }
            }
        }
        return new double[]{px, py, pz, 600};
    }

    /** Moves it on by {@code dt} ticks, starting lava flows and pyroclastic flows as it erupts. */
    public void step(int dt, Random random, Terrain terrain) {
        age += dt;
        phaseTicks += dt;
        switch (phase) {
            case BUILDING -> {
                if (phaseTicks >= BUILD_TICKS) {
                    next(Phase.AWAKENING);
                }
            }
            case AWAKENING -> {
                if (phaseTicks >= AWAKEN_TICKS) {
                    next(Phase.ERUPTING);
                    nextFlowAt = 60;
                    nextPyroclasticAt = 900 + random.nextInt(600);
                }
            }
            case ERUPTING -> {
                if (phaseTicks >= nextFlowAt && flows.size() < MAX_FLOWS) {
                    startFlow(random, terrain);
                    nextFlowAt = phaseTicks + 500 + random.nextInt(700);
                }
                if (phaseTicks >= nextPyroclasticAt) {
                    pyroclastic.add(new Pyroclastic(random.nextDouble() * Math.PI * 2.0, age, 0.55 + random.nextDouble() * 0.45,
                        Math.min(240.0, baseRadius * 1.5 + 40.0 + random.nextDouble() * 60.0), 0.35 + random.nextDouble() * 0.3));
                    nextPyroclasticAt = phaseTicks + 700 + random.nextInt(1100);
                }
                if (phaseTicks >= ERUPT_TICKS) {
                    next(Phase.WANING);
                }
            }
            case WANING -> {
                if (phaseTicks >= WANE_TICKS) {
                    next(Phase.DORMANT);
                }
            }
            case DORMANT -> {
            }
        }
        for (LavaFlow f : flows) {
            f.advance(dt, phase == Phase.ERUPTING || phase == Phase.WANING && phaseTicks < WANE_TICKS / 2);
        }
        pyroclastic.removeIf(p -> age - p.start > p.lifetime());
    }

    private void next(Phase p) {
        phase = p;
        phaseTicks = 0;
    }

    /** Lava spills over the rim at the lowest point it can find and runs off downhill. */
    public LavaFlow startFlow(Random random, Terrain terrain) {
        double best = Double.MAX_VALUE;
        double angle = 0.0;
        for (int i = 0; i < 8; i++) {
            double a = random.nextDouble() * Math.PI * 2.0;
            // Away from flows already running, mostly.
            double crowd = 0.0;
            for (LavaFlow f : flows) {
                double d = Math.abs(Math.atan2(Math.sin(a - f.angle), Math.cos(a - f.angle)));
                crowd += Math.max(0.0, 0.8 - d) * 20.0;
            }
            double r = calderaRadius + 3.0;
            double h = terrain.height((int) Math.floor(x + Math.cos(a) * r), (int) Math.floor(z + Math.sin(a) * r)) + crowd;
            if (h < best) {
                best = h;
                angle = a;
            }
        }
        LavaFlow f = new LavaFlow(flows.size(), angle, seed + flows.size() * 7919L);
        f.trace(this, terrain);
        flows.add(f);
        return f;
    }

    /**
     * A lava flow: the path it takes from the rim down the mountain and on across the land,
     * found by following the slope, and how far along it the front has crept.
     */
    public static final class LavaFlow {
        public final int index;
        public final double angle;
        public final long seed;
        public final double[] xs = new double[MAX_FLOW_POINTS];
        public final double[] zs = new double[MAX_FLOW_POINTS];
        public final double[] ys = new double[MAX_FLOW_POINTS];
        public final float[] widths = new float[MAX_FLOW_POINTS];
        public int count;
        /** How far along the path the front has got, in points (a point a block). */
        public double front;
        /** Ticks since it stopped advancing; it cools from then. */
        public int stoppedFor;
        public boolean reachedWater;

        public LavaFlow(int index, double angle, long seed) {
            this.index = index;
            this.angle = angle;
            this.seed = seed;
        }

        public LavaFlow(int index, double angle, long seed, int count, double front, int stoppedFor) {
            this(index, angle, seed);
            this.count = count;
            this.front = front;
            this.stoppedFor = stoppedFor;
        }

        public boolean advancing() {
            return front < count - 1 && stoppedFor == 0;
        }

        /** Follows the slope down from the rim, a block a step, holding its course on the flat. */
        void trace(Volcano v, Terrain terrain) {
            // From a vent breaking out on the flank just below the rim.
            double r = v.calderaRadius + 5.0;
            double px = v.x + Math.cos(angle) * r;
            double pz = v.z + Math.sin(angle) * r;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            int flat = 0;
            double ponded = 0.0;
            int max = (int) Math.min(MAX_FLOW_POINTS, v.baseRadius + 60 + Noise.hash(seed, 1) * 40.0 + 60.0);
            for (int i = 0; i < max; i++) {
                int bx = (int) Math.floor(px);
                int bz = (int) Math.floor(pz);
                double here = terrain.height(bx, bz);
                xs[count] = px;
                zs[count] = pz;
                ys[count] = here;
                double along = (double) i / max;
                // Narrow near the vent, spreading wide as it runs out onto gentler ground.
                widths[count] = (float) Math.min(30.0,
                    (6.0 + 9.0 * Math.min(1.0, i / 40.0)) * (0.8 + 0.35 * Noise.smooth(seed + 2, i / 9.0)) * (1.0 + 0.5 * along));
                count++;
                if (terrain.water(bx, bz)) {
                    reachedWater = true;
                    break;
                }
                // Downhill, from the slope around here.
                double gx = terrain.height(bx + 2, bz) - terrain.height(bx - 2, bz);
                double gz = terrain.height(bx, bz + 2) - terrain.height(bx, bz - 2);
                double slope = Math.hypot(gx, gz) / 4.0;
                double wander = Noise.smooth(seed + 5, i / 11.0) * 0.35;
                double nx = dx * 0.8 - gx * 0.25 + -dz * wander * 0.3;
                double nz = dz * 0.8 - gz * 0.25 + dx * wander * 0.3;
                double len = Math.hypot(nx, nz);
                if (len < 1e-6) {
                    break;
                }
                double tx = px + nx / len;
                double tz = pz + nz / len;
                double next = terrain.height((int) Math.floor(tx), (int) Math.floor(tz));
                if (next > here + 1.5) {
                    // A bump ahead: it turns for the lowest way on, looking further round if it has
                    // to, and ponds up behind a low rise to spill over it. Only a real basin stops it.
                    double bestH = Double.MAX_VALUE;
                    double bx2 = 0.0;
                    double bz2 = 0.0;
                    for (double reach : new double[]{1.5, 3.0}) {
                        for (int k = 0; k < 16; k++) {
                            double a = k * Math.PI / 8.0;
                            double cxk = Math.cos(a);
                            double czk = Math.sin(a);
                            if (cxk * dx + czk * dz < (reach < 2.0 ? -0.2 : -0.6)) {
                                continue;
                            }
                            // A way on is only as low as its highest point: the next step, and the ground beyond.
                            double h = Math.max(terrain.height((int) Math.floor(px + cxk * reach), (int) Math.floor(pz + czk * reach)),
                                terrain.height((int) Math.floor(px + cxk), (int) Math.floor(pz + czk)));
                            if (h < bestH) {
                                bestH = h;
                                bx2 = cxk;
                                bz2 = czk;
                            }
                        }
                        if (bestH <= here + 1.5) {
                            break;
                        }
                    }
                    double rise = bestH - here;
                    if (rise > 3.0 || rise > 1.5 && ponded + rise > 10.0) {
                        break;
                    }
                    if (rise > 1.5) {
                        ponded += rise;
                    }
                    nx = bx2;
                    nz = bz2;
                    len = 1.0;
                    tx = px + nx;
                    tz = pz + nz;
                    next = terrain.height((int) Math.floor(tx), (int) Math.floor(tz));
                }
                flat = slope < 0.08 && next >= here - 0.1 ? flat + 1 : 0;
                if (flat > 22) {
                    break;
                }
                dx = nx / len;
                dz = nz / len;
                px = tx;
                pz = tz;
            }
        }

        /** Creeps on: quickly down the steep flanks, slowly on the flat, slower as it cools. */
        void advance(int dt, boolean fed) {
            if (!fed || front >= count - 1) {
                stoppedFor += dt;
                return;
            }
            int i = (int) front;
            double drop = i + 1 < count ? ys[i] - ys[i + 1] : 0.0;
            double speed = (0.035 + 0.11 * Math.max(0.0, Math.min(1.5, drop))) * (1.0 - 0.55 * front / Math.max(1, count));
            front = Math.min(count - 1, front + speed * dt);
        }

        /** 0..1 how hot it still is at a point along it: hottest at the vent and the front. */
        public double heat(int point) {
            // Fed from the vent, its channel stays molten all the way down; once it stops, it cools.
            double cooling = Math.max(0.0, 1.0 - stoppedFor / (double) COOL_TICKS);
            return cooling * (0.82 + 0.18 * Math.exp(-(front - point) / 30.0));
        }
    }

    /**
     * A pyroclastic flow: a cloud of searing ash and gas pouring down one side of the mountain
     * and out across the land, faster than anyone can run, along a bearing, spreading as it goes.
     */
    public static final class Pyroclastic {
        public final double angle;
        public final int start;
        /** Blocks per tick at the start. */
        public final double speed;
        /** How far from the vent it reaches. */
        public final double reach;
        /** How wide it spreads, radians either side. */
        public final double spread;

        public Pyroclastic(double angle, int start, double speed, double reach, double spread) {
            this.angle = angle;
            this.start = start;
            this.speed = speed;
            this.reach = reach;
            this.spread = spread;
        }

        /** How far from the vent its front is, {@code t} ticks after it started. */
        public double front(double t) {
            // It slows as it runs out of momentum on the flat.
            double tau = reach / speed;
            return Math.min(reach, reach * (1.0 - Math.exp(-t / tau * 1.6)) / (1.0 - Math.exp(-1.6)));
        }

        /** How long it lasts: the run, then the cloud lingering and lifting off. */
        public int lifetime() {
            return (int) (reach / speed * 1.2) + 400;
        }
    }
}
