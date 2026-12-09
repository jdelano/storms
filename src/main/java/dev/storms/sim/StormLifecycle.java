package dev.storms.sim;

import dev.storms.physics.EnhancedFujita;
import dev.storms.physics.Noise;
import dev.storms.physics.Vortex;
import java.util.function.Consumer;
import java.util.random.RandomGenerator;
import org.jspecify.annotations.Nullable;

/**
 * Evolution of storms and tornadoes over time. Pure logic: the server supplies terrain height and
 * randomness through {@link Environment}.
 */
public final class StormLifecycle {
    private StormLifecycle() {
    }

    /** Tunables (from the server config). */
    public record Settings(
        double speedMultiplier,
        double lifetimeMultiplier,
        double sizeMultiplier,
        double tornadoChance,
        double[] efWeights,
        int maxEF
    ) {
        public static Settings defaults() {
            return new Settings(1.0, 1.0, 1.0, 0.75, new double[]{20, 26, 24, 16, 10, 4}, 5);
        }
    }

    public interface Environment {
        double groundHeight(double x, double z);

        RandomGenerator random();

        Settings settings();

        /** Whether open sea lies under a point: hurricanes draw their strength from it. */
        default boolean overWater(double x, double z) {
            return false;
        }
    }

    public enum EventType {
        TORNADO_FORMED, TORNADO_MATURE, TORNADO_ROPING_OUT, TORNADO_DISSIPATED, STORM_DISSIPATED
    }

    public record Event(EventType type, StormState storm, TornadoState tornado) {
    }

    private static final double DT = 0.05;
    /** Mean wait, in ticks, for a mature tornadic supercell to put down a tornado. */
    public static final double TORNADOGENESIS_TICKS = 1500.0;

    // ------------------------------------------------------------------------------------------
    // Creation

    /**
     * Creates a developing supercell.
     *
     * @param heading direction of motion in radians (0 = +x east, π/2 = +z south)
     */
    public static StormState createStorm(int id, long seed, double x, double z, double heading, Environment env) {
        RandomGenerator r = env.random();
        Settings cfg = env.settings();
        StormState s = new StormState();
        s.id = id;
        s.seed = seed;
        s.x = x;
        s.z = z;
        double speed = (5.0 + 6.0 * r.nextDouble()) * cfg.speedMultiplier();
        s.vx = Math.cos(heading) * speed;
        s.vz = Math.sin(heading) * speed;
        double ground = env.groundHeight(x, z);
        s.cloudBaseY = targetCloudBase(ground, r.nextDouble());
        s.radius = (180.0 + 90.0 * r.nextDouble()) * Math.sqrt(cfg.sizeMultiplier());
        s.precipitation = 0.6 + 0.9 * r.nextDouble();
        s.phase = StormPhase.DEVELOPING;
        s.phaseDuration = scaled(600 + r.nextInt(600), cfg.lifetimeMultiplier());
        s.intensity = 0.05;
        s.tornadoCooldown = 300 + r.nextInt(900);
        // Whether it will make tornadoes is settled now, so a watch can go out as it forms.
        s.tornadic = cfg.tornadoChance() > 0.0 && r.nextDouble() < cfg.tornadoChance();
        return s;
    }

    /**
     * Creates a developing blizzard: wide (300 to 450 blocks across its snow), slow, with a low
     * cloud deck, and long-lived.
     *
     * @param heading direction of motion in radians (0 = +x east, π/2 = +z south)
     */
    public static StormState createBlizzard(int id, long seed, double x, double z, double heading, Environment env) {
        RandomGenerator r = env.random();
        Settings cfg = env.settings();
        StormState s = new StormState();
        s.kind = StormKind.BLIZZARD;
        s.id = id;
        s.seed = seed;
        s.x = x;
        s.z = z;
        double speed = (4.0 + 4.0 * r.nextDouble()) * cfg.speedMultiplier();
        s.vx = Math.cos(heading) * speed;
        s.vz = Math.sin(heading) * speed;
        s.cloudBaseY = blizzardCloudBase(env.groundHeight(x, z), r.nextDouble());
        s.radius = (300.0 + 150.0 * r.nextDouble()) * Math.sqrt(cfg.sizeMultiplier());
        s.precipitation = 1.0;
        s.phase = StormPhase.DEVELOPING;
        s.phaseDuration = scaled(900 + r.nextInt(600), cfg.lifetimeMultiplier());
        s.intensity = 0.05;
        return s;
    }

    /**
     * Creates a developing rain storm: a cluster of showers and thunderstorms 160 to 280 blocks
     * across its rain, moving a little faster than a supercell, under a lower, flatter deck.
     *
     * @param heading direction of motion in radians (0 = +x east, π/2 = +z south)
     */
    public static StormState createRainstorm(int id, long seed, double x, double z, double heading, Environment env) {
        RandomGenerator r = env.random();
        Settings cfg = env.settings();
        StormState s = new StormState();
        s.kind = StormKind.RAINSTORM;
        s.id = id;
        s.seed = seed;
        s.x = x;
        s.z = z;
        double speed = (6.0 + 6.0 * r.nextDouble()) * cfg.speedMultiplier();
        s.vx = Math.cos(heading) * speed;
        s.vz = Math.sin(heading) * speed;
        s.cloudBaseY = rainstormCloudBase(env.groundHeight(x, z), r.nextDouble());
        s.radius = (160.0 + 120.0 * r.nextDouble()) * Math.sqrt(cfg.sizeMultiplier());
        s.precipitation = 1.0;
        s.phase = StormPhase.DEVELOPING;
        s.phaseDuration = scaled(500 + r.nextInt(500), cfg.lifetimeMultiplier());
        s.intensity = 0.05;
        return s;
    }

    /**
     * Creates a developing sand storm: a wall of dust 500 to 700 blocks long, moving fast, that
     * rises 55 to 80 blocks above the ground.
     *
     * @param heading direction of motion in radians (0 = +x east, π/2 = +z south)
     */
    public static StormState createSandstorm(int id, long seed, double x, double z, double heading, Environment env) {
        RandomGenerator r = env.random();
        Settings cfg = env.settings();
        StormState s = new StormState();
        s.kind = StormKind.SANDSTORM;
        s.id = id;
        s.seed = seed;
        s.x = x;
        s.z = z;
        double speed = (9.0 + 6.0 * r.nextDouble()) * cfg.speedMultiplier();
        s.vx = Math.cos(heading) * speed;
        s.vz = Math.sin(heading) * speed;
        s.cloudBaseY = sandstormTop(env.groundHeight(x, z), r.nextDouble());
        s.radius = (240.0 + 110.0 * r.nextDouble()) * Math.sqrt(cfg.sizeMultiplier());
        s.precipitation = 1.0;
        s.phase = StormPhase.DEVELOPING;
        s.phaseDuration = scaled(300 + r.nextInt(300), cfg.lifetimeMultiplier());
        s.intensity = 0.05;
        return s;
    }

    /**
     * Creates a developing hurricane out over the sea: a storm 1400 to 1900 blocks across, moving
     * slowly, that will grow to sustain {@code peakWind} m/s winds in its eyewall.
     *
     * @param heading direction of motion in radians (0 = +x east, π/2 = +z south)
     */
    public static StormState createHurricane(int id, long seed, double x, double z, double heading, double peakWind, Environment env) {
        RandomGenerator r = env.random();
        Settings cfg = env.settings();
        StormState s = new StormState();
        s.kind = StormKind.HURRICANE;
        s.id = id;
        s.seed = seed;
        s.x = x;
        s.z = z;
        double speed = (5.0 + 4.0 * r.nextDouble()) * cfg.speedMultiplier();
        s.vx = Math.cos(heading) * speed;
        s.vz = Math.sin(heading) * speed;
        s.cloudBaseY = hurricaneCloudBase(env.groundHeight(x, z), r.nextDouble());
        s.radius = (700.0 + 250.0 * r.nextDouble()) * Math.sqrt(cfg.sizeMultiplier());
        s.precipitation = 1.0;
        s.maxWind = peakWind;
        s.phase = StormPhase.DEVELOPING;
        s.phaseDuration = scaled(600 + r.nextInt(600), cfg.lifetimeMultiplier());
        s.intensity = 0.05;
        return s;
    }

    /** The weakest a mature hurricane gets, as a fraction of its peak wind, as its eyewall is replaced. */
    static final double MATURE_HURRICANE_LOW = 0.94;

    /**
     * A peak wind, m/s, for a hurricane of the given category, 1 to 5, given a uniform random
     * number in [0, 1): one that keeps it in that category while it is mature and over the sea.
     */
    public static double peakWindFor(int category, double u) {
        double[] range = StormState.categoryWinds(category);
        double low = range[0] / MATURE_HURRICANE_LOW;
        return low + (range[1] - low) * u;
    }

    /**
     * A category from 1 to 5 for a hurricane, given a uniform random number in [0, 1): the stronger
     * ones are rarer, 30, 25, 22, 15 and 8 in a hundred.
     */
    public static int rollCategory(double u) {
        double[] cumulative = {0.30, 0.55, 0.77, 0.92};
        for (int i = 0; i < cumulative.length; i++) {
            if (u < cumulative[i]) {
                return i + 1;
            }
        }
        return 5;
    }

    /** A hurricane's ragged base hangs low over the sea: 40 to 52 blocks up. */
    static double hurricaneCloudBase(double ground, double rnd) {
        return Noise.clamp(Math.max(ground, 63.0) + 40.0 + 12.0 * rnd, 95.0, 250.0);
    }

    /**
     * How much of its peak wind a hurricane keeps for every 16 ticks it spends over land: cut off
     * from the warm sea, it loses half its strength in about four minutes.
     */
    static final double LANDFALL_DECAY = 0.99769;
    /** A hurricane that has weakened over land below this sustained wind, m/s, begins to break up. */
    static final double REMNANT_WIND = 20.0;

    /** The top of a sand storm's wall of dust (kept as its cloud base): 55 to 80 blocks up. */
    static double sandstormTop(double ground, double rnd) {
        return Noise.clamp(Math.max(ground, 63.0) + 55.0 + 25.0 * rnd, 100.0, 280.0);
    }

    /** A rain storm's base is lower than a supercell's: 48 to 62 blocks up. */
    static double rainstormCloudBase(double ground, double rnd) {
        return Noise.clamp(Math.max(ground, 63.0) + 48.0 + 14.0 * rnd, 95.0, 260.0);
    }

    /** A blizzard's deck hangs low over the ground, 26 to 40 blocks up. */
    static double blizzardCloudBase(double ground, double rnd) {
        return Noise.clamp(Math.max(ground, 63.0) + 26.0 + 14.0 * rnd, 90.0, 280.0);
    }

    static double targetCloudBase(double ground, double rnd) {
        return Noise.clamp(Math.max(ground, 63.0) + 66.0 + 14.0 * rnd, 100.0, 250.0);
    }

    private static int scaled(int ticks, double mult) {
        return Math.max(20, (int) Math.round(ticks * mult));
    }

    /** Draws a peak EF category from the configured weights. */
    public static EnhancedFujita rollRating(Environment env) {
        double[] w = env.settings().efWeights();
        int max = Math.min(5, env.settings().maxEF());
        double total = 0;
        for (int i = 0; i <= max; i++) {
            total += Math.max(0, w[i]);
        }
        double pick = env.random().nextDouble() * total;
        for (int i = 0; i <= max; i++) {
            pick -= Math.max(0, w[i]);
            if (pick <= 0) {
                return EnhancedFujita.byLevel(i);
            }
        }
        return EnhancedFujita.byLevel(max);
    }

    /** Core radius (m) of a tornado of each rating at its peak, before the random spread and size setting. */
    private static final double[] BASE_CORE_RADIUS = {5.5, 7.5, 9.5, 12.5, 16.0, 20.0};
    /** The random spread of a tornado's peak core radius, as a multiplier: from MIN to MIN + SPREAD. */
    private static final double CORE_SPREAD_MIN = 0.8;
    private static final double CORE_SPREAD = 0.5;
    /** Where in its rating's wind band a tornado peaks, as a fraction of the band: from MIN to MIN + SPREAD. */
    private static final double BAND_MIN = 0.15;
    private static final double BAND_SPREAD = 0.7;

    /**
     * How far from its centre a tornado of this rating could ever blow at {@code threshold} m/s
     * near the ground: at the top of its wind band and the widest it can be.
     */
    public static double maxGroundReach(EnhancedFujita rating, double sizeMultiplier, double threshold) {
        double vMax = rating.minWind() + (rating.maxWind() - rating.minWind()) * (BAND_MIN + BAND_SPREAD);
        double rc = BASE_CORE_RADIUS[rating.ordinal()] * (CORE_SPREAD_MIN + CORE_SPREAD) * sizeMultiplier;
        Vortex v = new Vortex();
        v.set(rc, vMax);
        return v.radiusAboveThreshold(threshold, 0.0, 2.0);
    }

    /** Spawns a tornado beneath the storm's mesocyclone that will peak at the given rating. */
    public static TornadoState spawnTornado(StormState storm, int id, EnhancedFujita rating, Environment env) {
        RandomGenerator r = env.random();
        Settings cfg = env.settings();
        TornadoState t = new TornadoState();
        t.id = id;
        t.seed = r.nextLong();
        double[] f = new double[2];
        storm.forward(f);
        // Tornadoes form on the rear flank, at the tip of the hook, just behind the updraft.
        t.x = storm.x - f[0] * 12.0 + f[1] * 6.0;
        t.z = storm.z - f[1] * 12.0 - f[0] * 6.0;
        t.topX = storm.x;
        t.topZ = storm.z;
        t.groundY = env.groundHeight(t.x, t.z);
        t.cloudBaseY = storm.cloudBaseY;
        t.vx = storm.vx;
        t.vz = storm.vz;

        int ef = rating.ordinal();
        double peakGround = rating.minWind() + (rating.maxWind() - rating.minWind()) * (BAND_MIN + BAND_SPREAD * r.nextDouble());
        // The storm's motion adds to the spin on one flank, so the vortex itself spins that much
        // slower: together they make the rating asked for.
        t.peakVMax = Math.max(22.0, peakGround - storm.speed());
        t.peakCoreRadius = BASE_CORE_RADIUS[ef] * (CORE_SPREAD_MIN + CORE_SPREAD * r.nextDouble()) * cfg.sizeMultiplier();

        // Condensation parameter D0 = g·LCL/vMax²: the funnel reaches the ground when D0 < P(0).
        // Strong tornadoes favour low-LCL (moist) environments → wide wedges; weak ones are often
        // partial funnels above a ground-level debris whirl.
        double p0 = Vortex.normalizedPressureDeficit(0);
        double d0lo = ef <= 1 ? 0.80 : ef <= 3 ? 0.62 : 0.42;
        double d0hi = ef <= 1 ? 1.45 : ef <= 3 ? 1.15 : 0.98;
        double d0 = p0 * (d0lo + (d0hi - d0lo) * r.nextDouble());
        t.lclDepth = d0 * t.peakVMax * t.peakVMax / Vortex.G;

        t.stage = TornadoStage.FORMING;
        t.stageDuration = scaled(320 + r.nextInt(300), Math.sqrt(cfg.lifetimeMultiplier()));
        t.coreRadius = t.peakCoreRadius * 0.55;
        t.vMax = t.peakVMax * 0.3;
        t.syncVortex();
        storm.tornado = t;
        storm.tornadoCount++;
        return t;
    }

    /** How long a storm of this kind stays at its height. */
    private static int matureDuration(StormKind kind, RandomGenerator r, Settings cfg) {
        // Blizzards rage for longer: up to a whole in-game day.
        return switch (kind) {
            case BLIZZARD -> scaled(9000 + r.nextInt(12000), cfg.lifetimeMultiplier());
            case RAINSTORM -> scaled(3000 + r.nextInt(5000), cfg.lifetimeMultiplier());
            case SANDSTORM -> scaled(2400 + r.nextInt(3600), cfg.lifetimeMultiplier());
            // A hurricane lasts as long as the sea feeds it: landfall cuts it short.
            case HURRICANE -> scaled(9000 + r.nextInt(9000), cfg.lifetimeMultiplier());
            case SUPERCELL -> scaled(4200 + r.nextInt(6000), cfg.lifetimeMultiplier());
        };
    }

    private static int matureDuration(int ef, RandomGenerator r, double mult) {
        int[] lo = {700, 1000, 1500, 2400, 3200, 3800};
        int[] hi = {1300, 1900, 3000, 4200, 6000, 7200};
        return scaled(lo[ef] + r.nextInt(hi[ef] - lo[ef]), mult);
    }

    // ------------------------------------------------------------------------------------------
    // Ticking

    /**
     * Advances a storm by one tick.
     *
     * @return {@code false} when the storm has fully dissipated and should be removed
     */
    public static boolean tick(StormState s, Environment env, IdSource ids, Consumer<Event> events) {
        RandomGenerator r = env.random();
        Settings cfg = env.settings();
        s.age++;
        s.phaseTicks++;
        if (s.tornadoCooldown > 0) {
            s.tornadoCooldown--;
        }

        // Motion: supercells drift slowly to the right of the mean wind ("right movers"), and
        // hurricanes curve slowly to the right as they go, as they do turning away from the tropics.
        double turn = s.kind.rotates() ? 0.00025 * Noise.smooth(s.seed, s.age / 900.0) + 0.00004
            : s.isHurricane() ? 0.00004 + 0.00006 * Noise.smooth(s.seed, s.age / 1500.0) : 0.0;
        double c = Math.cos(turn);
        double sn = Math.sin(turn);
        double nvx = s.vx * c - s.vz * sn;
        double nvz = s.vx * sn + s.vz * c;
        s.vx = nvx;
        s.vz = nvz;
        if (s.pinned) {
            holdNearAnchor(s);
        }
        s.x += s.vx * DT;
        s.z += s.vz * DT;

        if ((s.age & 15) == 0) {
            double rnd = 0.5 + 0.5 * Noise.smooth(s.seed + 3, s.age / 2000.0);
            double ground = env.groundHeight(s.x, s.z);
            double target = switch (s.kind) {
                case BLIZZARD -> blizzardCloudBase(ground, rnd);
                case RAINSTORM -> rainstormCloudBase(ground, rnd);
                case SANDSTORM -> sandstormTop(ground, rnd);
                case HURRICANE -> hurricaneCloudBase(ground, rnd);
                case SUPERCELL -> targetCloudBase(ground, rnd);
            };
            s.cloudBaseY += (target - s.cloudBaseY) * 0.05;
            if (s.isHurricane() && !s.pinned && !env.overWater(s.x, s.z)) {
                // Landfall: away from the warm sea that feeds it, the hurricane runs down. A
                // pinned one keeps its strength.
                s.maxWind = Math.max(15.0, s.maxWind * LANDFALL_DECAY);
                if (s.maxWind < REMNANT_WIND && s.phase == StormPhase.MATURE) {
                    s.phase = StormPhase.DISSIPATING;
                    s.phaseTicks = 0;
                    s.phaseDuration = scaled(900 + r.nextInt(600), cfg.lifetimeMultiplier());
                }
            }
        }

        double p = Math.min(1.0, s.phaseTicks / (double) s.phaseDuration);
        switch (s.phase) {
            case DEVELOPING -> {
                s.intensity = 0.05 + 0.95 * p * p * (3 - 2 * p);
                if (p >= 1.0) {
                    s.phase = StormPhase.MATURE;
                    s.phaseTicks = 0;
                    s.phaseDuration = matureDuration(s.kind, r, cfg);
                }
            }
            case MATURE -> {
                s.intensity = switch (s.kind) {
                    // A blizzard surges and slackens as bands of heavier snow pass through.
                    case BLIZZARD -> Noise.clamp(0.82 + 0.18 * Noise.smooth(s.seed + 11, s.age / 300.0), 0.0, 1.0);
                    // A rain storm waxes and wanes as its cells grow and rain themselves out.
                    case RAINSTORM -> Noise.clamp(0.78 + 0.2 * Noise.smooth(s.seed + 11, s.age / 300.0), 0.0, 1.0);
                    // A sand storm gusts harder and eases as its outflow surges.
                    case SANDSTORM -> Noise.clamp(0.85 + 0.15 * Noise.smooth(s.seed + 11, s.age / 200.0), 0.0, 1.0);
                    // A hurricane's eyewall weakens a little and recovers as it is replaced.
                    case HURRICANE -> Noise.clamp(0.5 * (1.0 + MATURE_HURRICANE_LOW)
                        + 0.5 * (1.0 - MATURE_HURRICANE_LOW) * Noise.smooth(s.seed + 11, s.age / 900.0), MATURE_HURRICANE_LOW, 1.0);
                    case SUPERCELL -> Noise.clamp(0.9 + 0.1 * Noise.smooth(s.seed + 11, s.age / 400.0), 0.0, 1.0);
                };
                if (s.kind.rotates() && s.tornado == null && s.tornadoCooldown <= 0) {
                    // A tornadic supercell puts one down in its first minute or two of maturity,
                    // almost always before it weakens, and may cycle and make another after it.
                    // A pinned one asked for tornadoes puts one down as soon as it can.
                    boolean forms = makesTornadoesOnDemand(s) ? cfg.tornadoChance() > 0.0
                        : s.tornadic && r.nextDouble() < 1.0 / TORNADOGENESIS_TICKS;
                    if (forms) {
                        TornadoState t = spawnTornado(s, ids.next(), rollRating(s, env), env);
                        events.accept(new Event(EventType.TORNADO_FORMED, s, t));
                    }
                }
                if (p >= 1.0 && s.pinned) {
                    // A pinned storm never weakens: it starts over on another spell at its height.
                    s.phaseTicks = 0;
                    s.phaseDuration = matureDuration(s.kind, r, cfg);
                } else if (p >= 1.0) {
                    s.phase = StormPhase.DISSIPATING;
                    s.phaseTicks = 0;
                    s.phaseDuration = scaled(900 + r.nextInt(900), cfg.lifetimeMultiplier());
                }
            }
            case DISSIPATING -> {
                s.intensity = Math.max(0.0, 0.92 * (1.0 - p));
                if (s.tornado != null && s.tornado.stage != TornadoStage.ROPE_OUT) {
                    beginRopeOut(s.tornado, r, cfg);
                    events.accept(new Event(EventType.TORNADO_ROPING_OUT, s, s.tornado));
                }
                if (p >= 1.0 && s.tornado == null) {
                    events.accept(new Event(EventType.STORM_DISSIPATED, s, null));
                    return false;
                }
            }
        }

        if (s.tornado != null) {
            if (!tickTornado(s, s.tornado, env, events)) {
                events.accept(new Event(EventType.TORNADO_DISSIPATED, s, s.tornado));
                s.tornado = null;
                // Cyclic tornadogenesis: a new mesocyclone may form after a lull.
                s.tornadoCooldown = 1200 + r.nextInt(2400);
            }
        }
        return true;
    }

    /** Forces the tornado into its dissipating rope stage. */
    public static void beginRopeOut(TornadoState t, RandomGenerator r, Settings cfg) {
        if (t.stage == TornadoStage.ROPE_OUT) {
            return;
        }
        // Rope out from whatever intensity it currently has.
        t.peakVMax = Math.max(t.vMax, 15.0);
        t.peakCoreRadius = t.coreRadius;
        t.stage = TornadoStage.ROPE_OUT;
        t.stageTicks = 0;
        t.stageDuration = scaled(500 + r.nextInt(500), Math.sqrt(cfg.lifetimeMultiplier()));
    }

    /** @return {@code false} when the tornado has dissipated */
    static boolean tickTornado(StormState s, TornadoState t, Environment env, Consumer<Event> events) {
        RandomGenerator r = env.random();
        Settings cfg = env.settings();
        t.age++;
        t.stageTicks++;
        double p = Math.min(1.0, t.stageTicks / (double) t.stageDuration);
        double ease = p * p * (3 - 2 * p);
        double time = t.age / 20.0;

        switch (t.stage) {
            case FORMING -> {
                t.vMax = t.peakVMax * (0.3 + 0.7 * ease);
                t.coreRadius = t.peakCoreRadius * (0.55 + 0.45 * ease);
                t.ropeFactor = 0.3 * (1.0 - ease);
                if (p >= 1.0) {
                    t.stage = TornadoStage.MATURE;
                    t.stageTicks = 0;
                    EnhancedFujita peak = t.peakRating();
                    t.stageDuration = matureDuration(peak.ordinal(), r, cfg.lifetimeMultiplier());
                    if (t.peakVMax > 70.0 && t.peakCoreRadius > 13.0) {
                        t.subVortices = 3 + r.nextInt(3);
                    } else if (t.peakVMax > 58.0 && r.nextDouble() < 0.35) {
                        t.subVortices = 2 + r.nextInt(2);
                    }
                    events.accept(new Event(EventType.TORNADO_MATURE, s, t));
                }
            }
            case MATURE -> {
                // Real tornadoes pulse: intensity and width fluctuate over tens of seconds.
                t.vMax = t.peakVMax * (1.0 + 0.07 * Noise.fractal(t.seed, time / 9.0));
                t.coreRadius = t.peakCoreRadius * (1.0 + 0.12 * Noise.fractal(t.seed + 1, time / 14.0));
                t.ropeFactor = 0.0;
                if (p >= 1.0) {
                    beginRopeOut(t, r, cfg);
                    events.accept(new Event(EventType.TORNADO_ROPING_OUT, s, t));
                }
            }
            case ROPE_OUT -> {
                t.vMax = t.peakVMax * Math.pow(1.0 - p, 1.3);
                t.coreRadius = t.peakCoreRadius * (1.0 - 0.65 * ease);
                t.ropeFactor = ease;
                if (p > 0.25) {
                    t.subVortices = 0;
                }
                if (p >= 1.0 || t.vMax < 8.0) {
                    return false;
                }
            }
        }

        // ---- Motion of the ground contact point.
        double[] f = new double[2];
        s.forward(f);
        double occlusion = t.stage == TornadoStage.ROPE_OUT ? t.ropeFactor : 0.0;
        // Home position: slightly behind and to the right of the updraft.
        double homeX = s.x - f[0] * (8.0 + 30.0 * occlusion) - f[1] * 4.0;
        double homeZ = s.z - f[1] * (8.0 + 30.0 * occlusion) + f[0] * 4.0;
        double meander = 2.2 + 0.08 * t.coreRadius;
        double mx = meander * Noise.fractal(t.seed + 5, time / 6.0);
        double mz = meander * Noise.fractal(t.seed + 6, time / 6.0);
        // During occlusion the vortex slows and curls to the left, away from the storm's motion.
        double leftX = f[1];
        double leftZ = -f[0];
        double spring = t.stage == TornadoStage.ROPE_OUT ? 0.03 : 0.12;
        double tvx = s.vx * (1.0 - 0.55 * occlusion) + leftX * 3.5 * occlusion + mx + (homeX - t.x) * spring;
        double tvz = s.vz * (1.0 - 0.55 * occlusion) + leftZ * 3.5 * occlusion + mz + (homeZ - t.z) * spring;
        // Smooth acceleration: a vortex has inertia.
        t.vx += (tvx - t.vx) * 0.04;
        t.vz += (tvz - t.vz) * 0.04;
        t.x += t.vx * DT;
        t.z += t.vz * DT;

        t.topX = s.x;
        t.topZ = s.z;
        t.cloudBaseY = s.cloudBaseY;
        if ((t.age & 3) == 0) {
            double g = env.groundHeight(t.x, t.z);
            t.groundY += (g - t.groundY) * 0.35;
        }

        // Suction vortices orbit at about half the speed of the parent flow at their radius.
        if (t.subVortices > 0) {
            double omega = 0.5 * t.vMax / Math.max(1.0, 0.8 * t.coreRadius);
            t.subVortexPhase = (t.subVortexPhase + omega * DT) % (Math.PI * 2.0);
        }
        t.syncVortex();
        return true;
    }

    // ------------------------------------------------------------------------------------------
    // Pinned storms

    /**
     * The radius, in blocks, of the turn a pinned storm makes back toward its anchor once it has
     * strayed past its pin radius. It decides how far the storm overshoots: never more than about
     * twice this.
     */
    static final double PIN_TURN_RADIUS = 14.0;
    /** A pinned storm outside its radius turns until it heads within this angle of its anchor (radians). */
    static final double PIN_AIM = Math.toRadians(30.0);
    /** The longest wait, in ticks, before a newly pinned supercell with a lowest rating puts down its first tornado. */
    static final int PIN_FIRST_TORNADO = 1200;

    /**
     * Pins a storm within {@code radius} blocks of (x, z) until {@link #unpin}: it turns back
     * whenever it strays further, never dies away, and a hurricane keeps its strength over land.
     * With a radius of 0 it stands still on the anchor. A supercell given a {@code lowestRating}
     * makes tornadoes of at least that rating one after another (none if tornadoChance is 0).
     */
    public static void pin(StormState s, double x, double z, int radius, @Nullable EnhancedFujita lowestRating, Environment env) {
        s.pinned = true;
        s.anchorX = x;
        s.anchorZ = z;
        s.pinRadius = Math.max(0, radius);
        s.lowestRating = s.kind == StormKind.SUPERCELL ? lowestRating : null;
        if (s.lowestRating != null) {
            s.tornadic = env.settings().tornadoChance() > 0.0;
            // Several pinned at once don't all touch down together.
            s.tornadoCooldown = env.random().nextInt(PIN_FIRST_TORNADO + 1);
        }
        holdNearAnchor(s);
    }

    /** Releases a pinned storm: it moves on as it is going and lives out the rest of its life as any other storm would. */
    public static void unpin(StormState s) {
        s.pinned = false;
        s.lowestRating = null;
    }

    /** Whether a storm is a pinned supercell asked for tornadoes: it makes them one after another, skipping the chance roll. */
    static boolean makesTornadoesOnDemand(StormState s) {
        return s.pinned && s.lowestRating != null && s.kind.rotates();
    }

    /**
     * Keeps a pinned storm near its anchor. Inside its radius it goes its own way. Once beyond it,
     * unless it is already heading in toward the anchor, its course turns smoothly back toward
     * the anchor at the same speed, no tighter than a circle {@link #PIN_TURN_RADIUS} blocks
     * across. With a radius of 0 it stays on the anchor and doesn't move.
     */
    static void holdNearAnchor(StormState s) {
        if (s.pinRadius <= 0) {
            s.x = s.anchorX;
            s.z = s.anchorZ;
            s.vx = 0.0;
            s.vz = 0.0;
            return;
        }
        double dx = s.anchorX - s.x;
        double dz = s.anchorZ - s.z;
        double d2 = dx * dx + dz * dz;
        double speed = s.speed();
        if (d2 <= (double) s.pinRadius * s.pinRadius || speed < 1e-9) {
            return;
        }
        double have = Math.atan2(s.vz, s.vx);
        double off = Math.atan2(dz, dx) - have;
        off = Math.atan2(Math.sin(off), Math.cos(off));
        if (Math.abs(off) <= PIN_AIM) {
            return;
        }
        double most = speed * DT / PIN_TURN_RADIUS;
        double turn = Math.copySign(Math.min(most, Math.abs(off) - PIN_AIM), off);
        s.vx = Math.cos(have + turn) * speed;
        s.vz = Math.sin(have + turn) * speed;
    }

    /**
     * A tornado rating for a storm's next tornado: drawn from the configured weights, then raised
     * to the storm's lowest rating if it has one, but never above maxEF.
     */
    public static EnhancedFujita rollRating(StormState s, Environment env) {
        EnhancedFujita roll = rollRating(env);
        if (s.lowestRating == null || roll.ordinal() >= s.lowestRating.ordinal()) {
            return roll;
        }
        int max = Math.max(0, Math.min(5, env.settings().maxEF()));
        return EnhancedFujita.byLevel(Math.min(max, s.lowestRating.ordinal()));
    }

    /** Supplies unique ids for new tornadoes. */
    @FunctionalInterface
    public interface IdSource {
        int next();
    }
}
