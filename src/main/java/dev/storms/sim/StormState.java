package dev.storms.sim;

import dev.storms.physics.EnhancedFujita;
import dev.storms.physics.Noise;
import dev.storms.physics.Vortex;
import org.jspecify.annotations.Nullable;

/**
 * State of one supercell thunderstorm and its (optional) tornado. Shared between server and client.
 *
 * <p>Geometry follows the textbook "classic supercell" seen from above, in storm-relative
 * coordinates where {@code forward} is the direction of motion and {@code left} is 90° to its left:
 * <ul>
 *   <li>The rotating updraft (mesocyclone) sits at the storm centre ({@link #x}, {@link #z}),
 *       under a rain-free base with a lowered, rotating wall cloud.</li>
 *   <li>The forward-flank downdraft holds the heavy rain and hail core, ahead and to the left.</li>
 *   <li>The rear-flank downdraft wraps rain cyclonically around the back of the mesocyclone.
 *       This is the "hook echo" where tornadoes form.</li>
 * </ul>
 */
public final class StormState {
    public int id;
    public long seed;
    /**
     * A supercell (everything described above), a blizzard ({@link StormKind#BLIZZARD}), an
     * ordinary rain storm ({@link StormKind#RAINSTORM}), a sand storm ({@link StormKind#SANDSTORM})
     * or a hurricane ({@link StormKind#HURRICANE}).
     */
    public StormKind kind = StormKind.SUPERCELL;
    /** Mesocyclone (main updraft) position. */
    public double x;
    public double z;
    /** Storm motion, m/s. */
    public double vx;
    public double vz;
    public double cloudBaseY;
    /** Radius of the storm's base/precipitation shield, blocks. */
    public double radius;
    /** 0..1 — updraft strength / maturity. Drives darkness, rain, hail and lightning. */
    public double intensity;
    /** Precipitation efficiency: <1 low-precipitation supercell, >1 high-precipitation (rain-wrapped). */
    public double precipitation = 1.0;
    public StormPhase phase = StormPhase.DEVELOPING;
    public int phaseTicks;
    public int phaseDuration = 1200;
    public int age;
    /** Ticks before the storm may produce another tornado. */
    public int tornadoCooldown;
    public int tornadoCount;
    /**
     * Whether this supercell will produce tornadoes, decided as it forms: such a storm puts the
     * country around it under a tornado watch ({@link TornadoOutlook}). Other supercells only
     * thunder, and other kinds of storm never make tornadoes.
     */
    public boolean tornadic;
    /**
     * A hurricane's peak sustained wind at full strength, m/s. It falls once the hurricane is over
     * land. Other kinds of storm don't use it.
     */
    public double maxWind;
    /**
     * Whether a command has pinned the storm: it stays within {@link #pinRadius} blocks of
     * ({@link #anchorX}, {@link #anchorZ}) and never dies away until it is unpinned. Natural
     * spawning doesn't count it, and it puts out no tornado watch.
     */
    public boolean pinned;
    public double anchorX;
    public double anchorZ;
    /** How far, in blocks, a pinned storm may wander from its anchor (it may overshoot a little as it turns back). */
    public int pinRadius;
    /**
     * For a pinned supercell, the weakest rating its tornadoes may have, or null for none. A
     * supercell pinned with one makes tornadoes one after another.
     */
    public @Nullable EnhancedFujita lowestRating;
    /** Server-side counter for ticks without any player nearby. */
    public transient int unobservedTicks;

    public @Nullable TornadoState tornado;

    public boolean isBlizzard() {
        return kind == StormKind.BLIZZARD;
    }

    public boolean isRainstorm() {
        return kind == StormKind.RAINSTORM;
    }

    public boolean isSandstorm() {
        return kind == StormKind.SANDSTORM;
    }

    public boolean isHurricane() {
        return kind == StormKind.HURRICANE;
    }

    /**
     * Whether this storm brings thunder and lightning. Every supercell does; about two rain storms
     * in three do, and the rest are just rain.
     */
    public boolean thundery() {
        return switch (kind) {
            case SUPERCELL -> true;
            case BLIZZARD -> false;
            case RAINSTORM -> ((seed >>> 20) & 0xFF) < 170;
            case SANDSTORM -> false;
            case HURRICANE -> true;
        };
    }

    public double speed() {
        return Math.sqrt(vx * vx + vz * vz);
    }

    /** Unit vector of motion {x, z}; defaults to north-east if stationary. */
    public void forward(double[] out) {
        double s = speed();
        if (s < 1e-6) {
            out[0] = Math.sqrt(0.5);
            out[1] = -Math.sqrt(0.5);
        } else {
            out[0] = vx / s;
            out[1] = vz / s;
        }
    }

    /** Coordinates of a point in storm-relative axes (forward, left) → world {x, z}. */
    public void stormPoint(double forwardDist, double leftDist, double[] out) {
        double[] f = new double[2];
        forward(f);
        // left of (fx, fz) seen from above, in x-east/z-south axes, is (fz, -fx)
        out[0] = x + f[0] * forwardDist + f[1] * leftDist;
        out[1] = z + f[1] * forwardDist - f[0] * leftDist;
    }

    /** Storm-relative coordinates {forward, left} of a world point. */
    public void relative(double px, double pz, double[] out) {
        double[] f = new double[2];
        forward(f);
        double dx = px - x;
        double dz = pz - z;
        out[0] = dx * f[0] + dz * f[1];
        out[1] = dx * f[1] - dz * f[0];
    }

    private static double ellipse(double fwd, double left, double cf, double cl, double rf, double rl) {
        double a = (fwd - cf) / rf;
        double b = (left - cl) / rl;
        return Math.exp(-(a * a + b * b));
    }

    /** Rain intensity 0..1 at a ground position; for a blizzard, how hard it snows. */
    public double rainAt(double px, double pz) {
        double[] rel = new double[2];
        relative(px, pz, rel);
        double f = rel[0];
        double l = rel[1];
        if (isBlizzard()) {
            return snowAt(f, l);
        }
        if (isRainstorm()) {
            return showersAt(f, l);
        }
        if (isSandstorm()) {
            return 0.0;
        }
        if (isHurricane()) {
            return hurricaneRain(px, pz);
        }
        double s = radius / 220.0;
        // Forward-flank core: broad, heavy.
        double ffd = ellipse(f, l, 95 * s, 55 * s, 150 * s, 95 * s);
        // Rear-flank downdraft rain curtain wrapping around the back of the mesocyclone.
        double rfd = 0.55 * ellipse(f, l, -45 * s, -25 * s, 70 * s, 60 * s);
        // Rain-free base under the updraft itself.
        double clear = 1.0 - 0.85 * ellipse(f, l, 0, -10 * s, 42 * s, 42 * s);
        double rain = (ffd + rfd * Math.min(1.6, precipitation)) * clear * precipitation;
        return Noise.clamp(rain * intensity, 0.0, 1.0);
    }

    /**
     * Snowfall 0..1 of a blizzard at storm-relative coordinates: heavy across most of the storm,
     * thinning toward its edges, and organised into bands that drift through with it.
     */
    private double snowAt(double f, double l) {
        double base = ellipse(f, l, 0.1 * radius, 0.0, radius * 0.72, radius * 0.6);
        if (base < 0.02) {
            return 0.0;
        }
        double bands = Noise.fractal2(seed, (f * 0.8 + l * 0.6) / 70.0, (l * 0.8 - f * 0.6) / 170.0);
        return Noise.clamp(base * 1.35 * (0.8 + 0.4 * bands) * intensity, 0.0, 1.0);
    }

    /**
     * Rain 0..1 of an ordinary rain storm at storm-relative coordinates: steady rain across the
     * storm, with heavier cells a few dozen blocks across that drift back through it as it moves
     * on, and lighter rain between them.
     */
    private double showersAt(double f, double l) {
        double base = ellipse(f, l, 0.05 * radius, 0.0, radius * 0.7, radius * 0.55);
        if (base < 0.02) {
            return 0.0;
        }
        double cells = Noise.fractal2(seed + 5, f / 55.0 + age / 3600.0, l / 55.0);
        double rain = base * (0.55 + 0.95 * Math.max(0.0, cells) - 0.3 * Math.max(0.0, -cells));
        return Noise.clamp(rain * intensity, 0.0, 1.0);
    }

    /**
     * Dust 0..1 in the air near the ground: only a sand storm raises it. Thickest just behind the
     * wall at its leading edge, thinning toward the back of the storm, with billows rolling
     * through it.
     */
    public double dustAt(double px, double pz) {
        if (!isSandstorm()) {
            return 0.0;
        }
        double[] rel = new double[2];
        relative(px, pz, rel);
        double f = rel[0];
        double l = rel[1];
        double lateral = dustSpan(l);
        if (lateral < 0.02) {
            return 0.0;
        }
        double behind = dustFront(l) - f;
        if (behind < -12.0) {
            return 0.0;
        }
        double billows = Noise.fractal2(seed + 9, f / 40.0 + age / 2400.0, l / 40.0);
        double dust = Noise.smoothstep(-12.0, 10.0, behind) * lateral * dustTail(behind) * (0.85 + 0.3 * billows);
        return Noise.clamp(dust * intensity * 1.15, 0.0, 1.0);
    }

    /**
     * How far ahead of the storm's centre (blocks, along its motion) a sand storm's wall stands at
     * {@code l} blocks to the left: an arc, furthest ahead in the middle and swept back at the ends.
     */
    public double dustFront(double l) {
        double q = l / (0.85 * radius);
        return radius * (0.55 - 0.3 * q * q);
    }

    /** 0..1 across a sand storm's width: flat in the middle, falling off at its ends. */
    private double dustSpan(double l) {
        double q = l / (0.85 * radius);
        return Math.exp(-q * q * q * q);
    }

    /** 0..1 how much dust is left {@code behind} blocks behind a sand storm's wall. */
    private double dustTail(double behind) {
        return Math.exp(-Math.max(0.0, behind - 0.35 * radius) / (0.45 * radius));
    }

    // ---- Hurricanes ----------------------------------------------------------------------------

    /** Saffir–Simpson category (1 to 5) for a sustained wind in m/s; 0 below hurricane strength. */
    public static int category(double wind) {
        if (wind < 33.0) {
            return 0;
        }
        if (wind < 43.0) {
            return 1;
        }
        if (wind < 50.0) {
            return 2;
        }
        if (wind < 58.0) {
            return 3;
        }
        return wind < 70.0 ? 4 : 5;
    }

    /** The range of sustained wind (m/s) of a Saffir–Simpson category, {low, high}. */
    public static double[] categoryWinds(int category) {
        return switch (Math.max(1, Math.min(5, category))) {
            case 1 -> new double[]{33.0, 42.5};
            case 2 -> new double[]{43.0, 49.5};
            case 3 -> new double[]{50.0, 57.5};
            case 4 -> new double[]{58.0, 69.5};
            default -> new double[]{70.0, 82.0};
        };
    }

    /** A hurricane's sustained wind now, m/s: its peak, as far as it has grown or decayed. */
    public double hurricaneWind() {
        return maxWind * intensity;
    }

    /** A hurricane's category now: 1 to 5, or 0 once it has weakened to a tropical storm. */
    public int category() {
        return category(hurricaneWind());
    }

    /** Distance from a hurricane's centre to its eyewall, where the wind is strongest, blocks. */
    public double eyewallRadius() {
        return 0.1 * radius;
    }

    /** Radius of a hurricane's eye, where the wind drops away and the sky clears, blocks. */
    public double eyeRadius() {
        return 0.55 * eyewallRadius();
    }

    /**
     * How a hurricane's wind varies with distance {@code r} from its centre, 0..1 of the
     * strongest: next to nothing in the eye, rising steeply through the eyewall's inner edge to
     * its peak at the eyewall, then falling off slowly outward, so that gales reach far beyond it.
     */
    public double hurricaneProfile(double r) {
        double q = r / eyewallRadius();
        if (q < 1.0) {
            return Noise.smoothstep(0.45, 1.0, q);
        }
        return Math.pow(q, -0.6) * (1.0 - Noise.smoothstep(0.8 * radius, 1.1 * radius, r));
    }

    /**
     * How fast a hurricane's clouds circle its centre {@code r} blocks out, rad/s, cyclonically.
     * Far slower than the wind itself, or the eyewall would spin round in seconds.
     */
    public double hurricaneSpin(double r) {
        return 0.15 * hurricaneWind() * hurricaneProfile(r) / Math.max(r, 0.6 * eyewallRadius());
    }

    /**
     * A hurricane's rain, 0..1: none in the eye, torrential in the eyewall round it, heavy under
     * the dense overcast near the centre, and further out in bands that spiral in toward the eye.
     */
    private double hurricaneRain(double px, double pz) {
        double dx = px - x;
        double dz = pz - z;
        double r = Math.sqrt(dx * dx + dz * dz);
        if (r > radius * 1.05) {
            return 0.0;
        }
        double q = r / eyewallRadius();
        double eye = Noise.smoothstep(0.6, 0.9, q);
        if (eye <= 0.0) {
            return 0.0;
        }
        double wall = Math.exp(-((q - 1.05) / 0.38) * ((q - 1.05) / 0.38));
        double overcast = 0.5 * (1.0 - Noise.smoothstep(0.2 * radius, 0.4 * radius, r));
        double outer = 1.0 - Noise.smoothstep(0.65 * radius, 1.0 * radius, r);
        double bands = rainBands(dx, dz, r) * outer;
        double rain = Math.max(wall, overcast + 0.85 * bands) + 0.08 * outer;
        return Noise.clamp(rain * eye * (0.35 + 0.65 * intensity), 0.0, 1.0);
    }

    /**
     * 0..1 where a hurricane's spiral rain bands are, {@code (dx, dz)} from its centre. Two main
     * bands wind in cyclonically (anticlockwise seen from above) as logarithmic spirals, and the
     * whole pattern slowly turns with the storm.
     */
    public double rainBands(double dx, double dz, double r) {
        double q = Math.max(1.0, r / eyewallRadius());
        // Seen from above, x east and z south: cyclonic means the angle atan2(dz, dx) decreasing.
        double theta = Math.atan2(dz, dx);
        double psi = theta - 3.4 * Math.log(q) + 0.012 * age / 20.0 + (seed & 0xFF) / 40.0;
        double band = Math.max(0.0, Math.cos(2.0 * psi));
        double ragged = Noise.fractal2(seed + 23, dx / 70.0, dz / 70.0);
        return Noise.clamp(band * band * (0.8 + 0.5 * ragged), 0.0, 1.0);
    }

    /** 0..1 how much of a hurricane's sky is cloud: all of it near the centre but for the eye, broken further out. */
    private double hurricaneCover(double px, double pz) {
        double dx = px - x;
        double dz = pz - z;
        double r = Math.sqrt(dx * dx + dz * dz);
        if (r > radius * 1.1) {
            return 0.0;
        }
        double q = r / eyewallRadius();
        double eye = Noise.smoothstep(0.45, 0.8, q);
        double overcast = 1.0 - Noise.smoothstep(0.35 * radius, 0.6 * radius, r);
        double outer = 1.0 - Noise.smoothstep(0.75 * radius, 1.1 * radius, r);
        double cover = Math.max(overcast, outer * (0.35 + 0.9 * rainBands(dx, dz, r)));
        return Noise.clamp(cover * eye * Math.max(0.3, intensity) * 1.2, 0.0, 1.0);
    }

    /**
     * A hurricane's wind near the ground: circling the eye cyclonically and spiralling 20° inward,
     * strongest at the eyewall, with the storm's own motion added (so the wind is stronger on the
     * side to the right of its track), and gusting.
     */
    private void hurricaneWind(double px, double py, double pz, double[] out) {
        double dx = px - x;
        double dz = pz - z;
        double r = Math.sqrt(dx * dx + dz * dz);
        if (r < 1e-3 || r > radius * 1.1) {
            return;
        }
        double profile = hurricaneProfile(r);
        double low = Noise.clamp(1.0 - (py - cloudBaseY - 20.0) / 120.0, 0.5, 1.0);
        double gust = 1.0 + 0.22 * Noise.fractal2(seed + 31, (px + 0.3 * pz) / 30.0 + age / 25.0, (pz - 0.3 * px) / 30.0);
        double speed = hurricaneWind() * profile * low * gust;
        double ux = dx / r;
        double uz = dz / r;
        double c = Math.cos(Math.toRadians(20.0));
        double sn = Math.sin(Math.toRadians(20.0));
        // Cyclonic tangent (uz, -ux), turned 20° toward the centre (-ux, -uz).
        out[0] = (uz * c - ux * sn) * speed + 0.5 * vx * profile;
        out[2] = (-ux * c - uz * sn) * speed + 0.5 * vz * profile;
    }

    /** Hail intensity 0..1: large hail falls just ahead of the updraft, along the edge of the core. */
    public double hailAt(double px, double pz) {
        if (!kind.rotates()) {
            return 0.0;
        }
        double[] rel = new double[2];
        relative(px, pz, rel);
        double s = radius / 220.0;
        double hail = ellipse(rel[0], rel[1], 48 * s, 30 * s, 42 * s, 36 * s);
        return Noise.clamp(hail * intensity * intensity * 1.2, 0.0, 1.0);
    }

    /** 0..1 how much of the sky is covered by the storm's base at a position. */
    public double coverageAt(double px, double pz) {
        double[] rel = new double[2];
        relative(px, pz, rel);
        if (isSandstorm()) {
            // Dust overhead, not cloud.
            return Noise.clamp(dustAt(px, pz) * 1.3, 0.0, 1.0);
        }
        if (isHurricane()) {
            return hurricaneCover(px, pz);
        }
        if (!kind.rotates()) {
            // One unbroken grey deck over the whole storm.
            double deck = ellipse(rel[0], rel[1], 0.1 * radius, 0.0, radius * 0.95, radius * 0.8);
            return Noise.clamp(deck * 2.0 * Math.max(0.2, intensity), 0.0, 1.0);
        }
        double s = radius / 220.0;
        double base = ellipse(rel[0], rel[1], 40 * s, 10 * s, radius * 0.95, radius * 0.75);
        return Noise.clamp(base * 1.4 * Math.max(0.15, intensity), 0.0, 1.0);
    }

    /** Angular velocity of the wall cloud / mesocyclone, rad/s (visible rotation). */
    public double mesoAngularVelocity() {
        if (isHurricane()) {
            // At the eyewall; the rest of a hurricane turns at its own rate (see hurricaneSpin).
            return hurricaneSpin(eyewallRadius());
        }
        if (!kind.rotates()) {
            // A blizzard's or a rain storm's deck barely turns: there is no rotating updraft.
            return 0.008;
        }
        return 0.035 + 0.06 * intensity;
    }

    /**
     * Storm-scale wind (m/s) near the ground: rotating inflow into the mesocyclone plus gusty
     * outflow from the rain cores. Weak compared to a tornado, but it bends rain and pushes items.
     */
    public void stormWind(double px, double py, double pz, double[] out) {
        double dx = px - x;
        double dz = pz - z;
        double r = Math.sqrt(dx * dx + dz * dz);
        out[0] = 0;
        out[1] = 0;
        out[2] = 0;
        if (r > radius * 1.6) {
            return;
        }
        if (isHurricane()) {
            hurricaneWind(px, py, pz, out);
            return;
        }
        if (isBlizzard()) {
            blizzardWind(px, py, pz, out);
            return;
        }
        if (isRainstorm()) {
            outflow(px, py, pz, out);
            return;
        }
        if (isSandstorm()) {
            haboobWind(px, py, pz, out);
            return;
        }
        if (r < 1e-3) {
            return;
        }
        double mesoRc = 75.0;
        double vt = 13.0 * intensity * Vortex.profile(r / mesoRc);
        double inflow = 4.5 * intensity * Math.exp(-r / 160.0) * Noise.clamp(1.0 - (py - cloudBaseY + 80.0) / 80.0, 0.0, 1.0);
        double ux = dx / r;
        double uz = dz / r;
        out[0] = vt * uz - inflow * ux;
        out[2] = -vt * ux - inflow * uz;
        // Outflow gusts spreading from the rain core near the ground.
        double rain = rainAt(px, pz);
        if (rain > 0.05) {
            double[] rel = new double[2];
            relative(px, pz, rel);
            double[] f = new double[2];
            forward(f);
            double gust = 9.0 * rain * intensity;
            out[0] += f[0] * gust;
            out[2] += f[1] * gust;
        }
    }

    /**
     * A blizzard's wind: strong and steady, blowing a little to the left of the way the storm
     * moves (it curls round the low pressure at the storm's heart), strongest where the snow is
     * heaviest and easing off toward the edges. Gusts come from the turbulence added on top.
     */
    private void blizzardWind(double px, double py, double pz, double[] out) {
        double[] rel = new double[2];
        relative(px, pz, rel);
        double reach = ellipse(rel[0], rel[1], 0.1 * radius, 0.0, radius * 0.85, radius * 0.75);
        // A blizzard's wind is a near-surface gale: it weakens with height above the ground.
        double low = Noise.clamp(1.0 - (py - cloudBaseY + 20.0) / 60.0, 0.35, 1.0);
        double speed = (9.0 + 7.0 * snowAt(rel[0], rel[1])) * intensity * Math.min(1.0, reach * 2.2) * low;
        double[] f = new double[2];
        forward(f);
        // 20 degrees to the left of the motion: left of (fx, fz) is (fz, -fx).
        double c = Math.cos(Math.toRadians(20.0));
        double sn = Math.sin(Math.toRadians(20.0));
        out[0] = (f[0] * c + f[1] * sn) * speed;
        out[2] = (f[1] * c - f[0] * sn) * speed;
    }

    /**
     * A rain storm's wind: rain-cooled air pouring out from under the heavier cells, mostly the
     * way the storm moves, gusting hardest where it rains hardest. Calm where it is dry.
     */
    private void outflow(double px, double py, double pz, double[] out) {
        double rain = rainAt(px, pz);
        if (rain < 0.05) {
            return;
        }
        double low = Noise.clamp(1.0 - (py - cloudBaseY + 30.0) / 60.0, 0.3, 1.0);
        double gust = (3.0 + 10.0 * rain) * intensity * low;
        double[] f = new double[2];
        forward(f);
        out[0] = f[0] * gust;
        out[2] = f[1] * gust;
    }

    /**
     * A sand storm's wind: a gale blowing the way the storm moves, hardest in the gust front just
     * behind the wall, steadier further back, and calm ahead of the wall until it arrives.
     */
    private void haboobWind(double px, double py, double pz, double[] out) {
        double[] rel = new double[2];
        relative(px, pz, rel);
        double lateral = dustSpan(rel[1]);
        double behind = dustFront(rel[1]) - rel[0];
        if (lateral < 0.02 || behind < -25.0) {
            return;
        }
        double gustFront = Math.exp(-((behind - 20.0) / 45.0) * ((behind - 20.0) / 45.0));
        double low = Noise.clamp(1.0 - (py - cloudBaseY + 20.0) / 80.0, 0.3, 1.0);
        double speed = (11.0 + 13.0 * gustFront) * Noise.smoothstep(-25.0, 5.0, behind) * lateral
            * Math.sqrt(dustTail(behind)) * intensity * low;
        double[] f = new double[2];
        forward(f);
        out[0] = f[0] * speed;
        out[2] = f[1] * speed;
    }

    /**
     * How many layers of snow a blizzard piles up on a column, 1 to 8. Wind sweeps some places
     * bare and heaps snow in others, so drifts come in uneven bands around the configured depth.
     *
     * @param heaviness 0..1 how heavy the snow is there
     */
    public static int snowDriftLayers(long seed, int x, int z, int depth, double heaviness) {
        double drift = Noise.fractal2(seed + 77, x / 11.0, z / 23.0);
        double layers = depth * heaviness * (1.0 + 0.5 * drift);
        return Math.max(1, Math.min(8, (int) Math.round(layers)));
    }

    public StormState copy() {
        StormState s = new StormState();
        s.copyFrom(this);
        return s;
    }

    public void copyFrom(StormState o) {
        id = o.id;
        seed = o.seed;
        kind = o.kind;
        x = o.x;
        z = o.z;
        vx = o.vx;
        vz = o.vz;
        cloudBaseY = o.cloudBaseY;
        radius = o.radius;
        intensity = o.intensity;
        precipitation = o.precipitation;
        phase = o.phase;
        phaseTicks = o.phaseTicks;
        phaseDuration = o.phaseDuration;
        age = o.age;
        tornadoCooldown = o.tornadoCooldown;
        tornadoCount = o.tornadoCount;
        tornadic = o.tornadic;
        maxWind = o.maxWind;
        pinned = o.pinned;
        anchorX = o.anchorX;
        anchorZ = o.anchorZ;
        pinRadius = o.pinRadius;
        lowestRating = o.lowestRating;
        if (o.tornado == null) {
            tornado = null;
        } else {
            if (tornado == null || tornado.id != o.tornado.id) {
                tornado = new TornadoState();
            }
            tornado.copyFrom(o.tornado);
        }
    }
}
