package dev.storms.physics;

/**
 * Wind, pressure and condensation model of a single tornado vortex, in the frame that moves with
 * the vortex. Units are SI with 1 block = 1 metre: distances in metres, speeds in m/s, pressure in Pa.
 *
 * <h2>Tangential wind</h2>
 * A Burgers–Rott vortex, the classic exact solution of the Navier–Stokes equations for a steady
 * vortex sustained by axial stretching, normalised so the speed peaks at exactly {@code vMax} at
 * {@code coreRadius}:
 * <pre>  v(r) = vMax · (1 + 1/2α) · (Rc/r) · (1 − exp(−α r²/Rc²)),   α = 1.25643</pre>
 * Far from the core the flow decays like a potential vortex (1/r). Beyond about seven core radii
 * the parent circulation takes over, so the profile is tapered there.
 *
 * <h2>Secondary circulation</h2>
 * Surface friction breaks cyclostrophic balance in the lowest tens of metres, which drives strong
 * radial inflow (the "corner flow"). That inflow converges and turns upward into an intense core
 * updraft. A weak downdraft ring (the rear-flank downdraft's footprint) surrounds it.
 *
 * <h2>Pressure and the condensation funnel</h2>
 * In cyclostrophic balance, {@code dp/dr = ρ v²/r}, so the pressure deficit at radius r is
 * {@code ρ ∫ v²/r' dr'} from r to infinity. This is integrated numerically once into a table.
 * Air near the ground condenses (becomes visible) when its pressure falls by as much as it would
 * when lifted to the cloud base (the lifting condensation level), about {@code ρ g Δz}. Solving
 * {@code Δp(r) = ρ g · lclDepth · (1 − z/H)} at every height gives the visible funnel radius. That
 * reproduces real funnel behaviour: wide at the cloud base, narrowing toward the ground. Only
 * vortices with a large enough pressure deficit reach the ground; weaker ones show a partial
 * funnel above a ground-level debris whirl.
 */
public final class Vortex {
    public static final double ALPHA = 1.25643;
    public static final double AIR_DENSITY = 1.225;
    public static final double G = 9.81;
    /** Normalisation so the Burgers–Rott profile peaks at 1.0 for r = Rc. */
    public static final double NORM = 1.0 + 1.0 / (2.0 * ALPHA);
    /** Radius, in core radii, beyond which the vortex is tapered into the parent circulation. */
    public static final double TAPER = 7.0;
    /** Height above ground (m) below which surface friction slows the tangential wind. */
    public static final double SURFACE_LAYER = 8.0;

    private static final double TABLE_MAX = 80.0;
    private static final double TABLE_STEP = 0.002;
    private static final double[] PRESSURE_TABLE;

    static {
        int n = (int) Math.ceil(TABLE_MAX / TABLE_STEP) + 1;
        PRESSURE_TABLE = new double[n];
        // P(x) = ∫_x^∞ f(s)²/s ds   (dimensionless deficit; Δp = ρ vMax² P(r/Rc)).
        // Integrate inward from the outer edge with the trapezoid rule; the tapered tail beyond
        // TABLE_MAX contributes < 1e-9.
        PRESSURE_TABLE[n - 1] = 0.0;
        double prev = integrand((n - 1) * TABLE_STEP);
        for (int i = n - 2; i >= 0; i--) {
            double cur = integrand(i * TABLE_STEP);
            PRESSURE_TABLE[i] = PRESSURE_TABLE[i + 1] + 0.5 * (cur + prev) * TABLE_STEP;
            prev = cur;
        }
    }

    private static double integrand(double x) {
        if (x < 1e-9) {
            return 0.0;
        }
        double f = profile(x);
        return f * f / x;
    }

    /** Normalised tangential speed profile f(r/Rc); f(1) = 1. */
    public static double profile(double x) {
        double f;
        if (x < 1e-4) {
            f = NORM * ALPHA * x; // small-x limit of (1 − e^{−αx²})/x
        } else {
            f = NORM * (1.0 - Math.exp(-ALPHA * x * x)) / x;
        }
        double t = x / TAPER;
        double t2 = t * t;
        return f / (1.0 + t2 * t2);
    }

    /** Dimensionless central-to-r pressure deficit P(x); Δp = ρ vMax² P(x). Monotonically decreasing. */
    public static double normalizedPressureDeficit(double x) {
        if (x <= 0) {
            return PRESSURE_TABLE[0];
        }
        double idx = x / TABLE_STEP;
        int i = (int) idx;
        if (i >= PRESSURE_TABLE.length - 1) {
            return 0.0;
        }
        double frac = idx - i;
        return PRESSURE_TABLE[i] + (PRESSURE_TABLE[i + 1] - PRESSURE_TABLE[i]) * frac;
    }

    /** Inverse of {@link #normalizedPressureDeficit}: radius (in core radii) where P(x) = d. */
    public static double radiusForPressureDeficit(double d) {
        if (d >= PRESSURE_TABLE[0]) {
            return 0.0;
        }
        if (d <= 0) {
            return TABLE_MAX;
        }
        int lo = 0;
        int hi = PRESSURE_TABLE.length - 1;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (PRESSURE_TABLE[mid] > d) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        double a = PRESSURE_TABLE[lo];
        double b = PRESSURE_TABLE[hi];
        double frac = a == b ? 0.0 : (a - d) / (a - b);
        return (lo + frac) * TABLE_STEP;
    }

    // ---------------------------------------------------------------------------------------
    // Instance parameters

    /** Radius of maximum winds, m. */
    public double coreRadius = 15.0;
    /** Peak tangential wind, vortex-relative, at ~10 m above ground, m/s. */
    public double vMax = 60.0;
    /** Peak core updraft, m/s. */
    public double updraftMax = 45.0;
    /** Inflow angle at the surface, radians (angle between the wind and the tangential direction). */
    public double inflowAngle = Math.toRadians(35.0);
    /** E-folding depth of the inflow layer, m. */
    public double inflowDepth = 14.0;
    /** Height of the cloud base above the ground at the vortex, in blocks/m. */
    public double cloudBaseHeight = 80.0;
    /**
     * Physical depth (m) the air must be lifted to condense: the real-world height of the
     * lifting condensation level. Tornadic environments typically have low LCLs (400–1200 m).
     */
    public double lclDepth = 600.0;
    /** Number of satellite suction vortices (0 for a single-cell vortex). */
    public int subVortices = 0;
    /** Angular position of the first suction vortex, radians. */
    public double subVortexPhase = 0.0;

    public Vortex set(double coreRadius, double vMax) {
        this.coreRadius = Math.max(0.5, coreRadius);
        this.vMax = Math.max(0.0, vMax);
        // Updraft strength scales with circulation; single-cell vortices have the strongest core updraft.
        this.updraftMax = this.vMax * (this.subVortices > 0 ? 0.62 : 0.78);
        return this;
    }

    /** Surface-friction factor for the tangential wind at height z above ground. */
    public static double surfaceFactor(double z) {
        double t = Math.max(0.0, Math.min(1.0, z / SURFACE_LAYER));
        return 0.72 + 0.28 * t;
    }

    /** Vertical envelope: the vortex circulation fades out into the cloud above the cloud base. */
    public double topFactor(double z) {
        return 1.0 - Noise.smoothstep(cloudBaseHeight * 0.92, cloudBaseHeight * 1.25, z);
    }

    /** Tangential wind (m/s) at horizontal radius r (m) and height z above ground (m). */
    public double tangential(double r, double z) {
        return vMax * profile(r / coreRadius) * surfaceFactor(z) * topFactor(z);
    }

    /** Pressure deficit relative to the far environment at radius r, Pa. */
    public double pressureDeficit(double r) {
        return AIR_DENSITY * vMax * vMax * normalizedPressureDeficit(r / coreRadius);
    }

    /**
     * Radius (m) of the visible condensation funnel at height z above ground, or 0 if the
     * pressure deficit is too weak for condensation at that height.
     *
     * @param maxRadius cap applied where the funnel merges with the wall cloud
     */
    public double condensationRadius(double z, double maxRadius) {
        if (vMax < 1.0) {
            return 0.0;
        }
        double h = Math.max(0.0, Math.min(1.0, z / cloudBaseHeight));
        // Pressure deficit needed (normalised by ρ vMax²) to cool air at this height to saturation.
        double needed = G * lclDepth * (1.0 - h) / (vMax * vMax);
        double x = radiusForPressureDeficit(needed);
        return Math.min(maxRadius, x * coreRadius);
    }

    /** Lowest height above ground (m) at which the funnel is visible; 0 if it reaches the ground. */
    public double funnelBottom() {
        double p0 = normalizedPressureDeficit(0.0);
        double needAtGround = G * lclDepth / Math.max(1.0, vMax * vMax);
        if (needAtGround <= p0) {
            return 0.0;
        }
        // needed(z) = needAtGround * (1 - z/H) = p0  ->  z = H (1 - p0/needAtGround)
        return cloudBaseHeight * (1.0 - p0 / needAtGround);
    }

    /**
     * Wind vector (m/s) in the vortex-relative frame at horizontal offset (dx, dz) from the vortex
     * axis and height z above ground. Rotation is cyclonic (counter-clockwise seen from above,
     * which in Minecraft's x-east/z-south axes means the tangent of (dx, dz) is (dz, -dx)).
     *
     * @param out receives {x, y, z} wind components
     */
    public void wind(double dx, double dz, double z, double[] out) {
        double r = Math.sqrt(dx * dx + dz * dz);
        double x = r / coreRadius;
        double top = topFactor(z);
        double vt = vMax * profile(x) * surfaceFactor(z) * top;

        // Radial inflow: strongest at the surface, vanishing on the axis (mass must go up there).
        double beta = inflowAngle * Math.exp(-Math.max(0.0, z) / inflowDepth);
        double vr = -Math.tan(beta) * vt * (1.0 - Math.exp(-x * x));

        // Core updraft (zero at the ground, full strength above ~20 m), with a weak downdraft ring.
        double rise = 1.0 - Math.exp(-Math.max(0.0, z) / 8.0);
        double w = updraftMax * Math.exp(-(x / 1.15) * (x / 1.15)) * rise * top;
        double ring = (x - 3.2) / 1.6;
        w -= 0.12 * updraftMax * Math.exp(-ring * ring) * rise * top;

        double ux;
        double uz;
        if (r > 1e-6) {
            ux = dx / r;
            uz = dz / r;
        } else {
            ux = 1.0;
            uz = 0.0;
        }
        out[0] = vt * uz + vr * ux;
        out[1] = w;
        out[2] = -vt * ux + vr * uz;

        if (subVortices > 0 && x < 2.5) {
            addSubVortices(dx, dz, z, out);
        }
    }

    /** Satellite suction vortices orbiting near the core (multiple-vortex tornadoes). */
    private void addSubVortices(double dx, double dz, double z, double[] out) {
        double orbit = 0.8 * coreRadius;
        double subRc = Math.max(1.0, 0.2 * coreRadius);
        double subV = 0.32 * vMax * surfaceFactor(z) * topFactor(z);
        for (int i = 0; i < subVortices; i++) {
            double a = subVortexPhase + i * (Math.PI * 2.0 / subVortices);
            double sx = dx - Math.cos(a) * orbit;
            double sz = dz - Math.sin(a) * orbit;
            double rs = Math.sqrt(sx * sx + sz * sz);
            if (rs > 5.0 * subRc || rs < 1e-6) {
                continue;
            }
            double vt = subV * profile(rs / subRc);
            out[0] += vt * (sz / rs);
            out[2] += -vt * (sx / rs);
            out[1] += 0.25 * subV * Math.exp(-(rs / subRc) * (rs / subRc));
        }
    }

    /** Angular velocity (rad/s) of air circulating at radius r, i.e. v_t / r. */
    public double angularVelocity(double r, double z) {
        return tangential(Math.max(r, 0.25), z) / Math.max(r, 0.25);
    }

    /**
     * Largest radius (m) at which the ground-level wind, including the vortex's translation speed
     * added on its right flank, still reaches {@code threshold} m/s; 0 if nowhere.
     */
    public double radiusAboveThreshold(double threshold, double translationSpeed, double z) {
        double surface = surfaceFactor(z);
        double peak = vMax * surface + translationSpeed;
        if (peak < threshold) {
            return 0.0;
        }
        // The profile decreases monotonically outside the core; march outward then bisect.
        double lo = coreRadius;
        double hi = coreRadius;
        while (vMax * profile(hi / coreRadius) * surface + translationSpeed >= threshold && hi < coreRadius * TAPER * 2) {
            lo = hi;
            hi *= 1.5;
        }
        for (int i = 0; i < 30; i++) {
            double mid = 0.5 * (lo + hi);
            if (vMax * profile(mid / coreRadius) * surface + translationSpeed >= threshold) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return lo;
    }
}
