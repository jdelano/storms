package dev.storms.sim;

import dev.storms.physics.EnhancedFujita;
import dev.storms.physics.Noise;
import dev.storms.physics.Vortex;

/**
 * Complete state of one tornado. Shared by the server simulation and the client (which receives
 * it over the network), so every derived quantity — wind, funnel shape, axis tilt — is computed
 * identically on both sides.
 */
public final class TornadoState {
    public int id;
    public long seed;

    /** Ground contact point (where the vortex touches the surface). */
    public double x;
    public double z;
    public double groundY;
    /** Where the vortex attaches to the wall cloud at cloud base. */
    public double topX;
    public double topZ;
    public double cloudBaseY;
    /** Velocity of the ground contact point, m/s. */
    public double vx;
    public double vz;

    public TornadoStage stage = TornadoStage.FORMING;
    public int stageTicks;
    public int stageDuration = 400;
    public int age;

    /** Current radius of maximum winds (m) and peak tangential wind (m/s, vortex relative). */
    public double coreRadius = 10;
    public double vMax = 20;
    /** Mature-stage targets. */
    public double peakVMax = 60;
    public double peakCoreRadius = 15;
    /** Physical depth to the lifting condensation level (m); sets funnel width and reach. */
    public double lclDepth = 500;
    public int subVortices;
    public double subVortexPhase;
    /** 0 = upright column, 1 = fully contorted rope during dissipation. */
    public double ropeFactor;

    /** Derived vortex model; refreshed by {@link #syncVortex()}. */
    public final transient Vortex vortex = new Vortex();

    public void syncVortex() {
        vortex.subVortices = subVortices;
        vortex.subVortexPhase = subVortexPhase;
        vortex.cloudBaseHeight = Math.max(20.0, cloudBaseY - groundY);
        vortex.lclDepth = lclDepth;
        vortex.set(coreRadius, vMax);
    }

    public double translationSpeed() {
        return Math.sqrt(vx * vx + vz * vz);
    }

    /** Peak ground-relative wind including translation (what an EF survey would measure). */
    public double peakGroundWind() {
        return vMax + translationSpeed();
    }

    public EnhancedFujita rating() {
        return EnhancedFujita.fromWindSpeed(peakGroundWind());
    }

    /** Peak rating this tornado reaches at maturity. */
    public EnhancedFujita peakRating() {
        EnhancedFujita ef = EnhancedFujita.fromWindSpeed(peakVMax + translationSpeed());
        return ef == null ? EnhancedFujita.EF0 : ef;
    }

    public double height() {
        return Math.max(20.0, cloudBaseY - groundY);
    }

    /**
     * Horizontal position of the vortex axis at absolute height y. The axis runs from the ground
     * contact point to the wall cloud along a smooth S-curve, and gets contorted as it ropes out.
     *
     * @param out receives {x, z}
     */
    public void axisCenter(double y, double[] out) {
        double h = Noise.clamp((y - groundY) / height(), 0.0, 1.0);
        double s = h * h * (3.0 - 2.0 * h);
        double ox = topX - x;
        double oz = topZ - z;
        double cx = x + ox * s;
        double cz = z + oz * s;
        if (ropeFactor > 0.001) {
            double len = Math.sqrt(ox * ox + oz * oz);
            double px;
            double pz;
            if (len > 1e-3) {
                px = -oz / len;
                pz = ox / len;
            } else {
                px = 1.0;
                pz = 0.0;
            }
            double t = age / 20.0;
            double amp = ropeFactor * (6.0 + 0.12 * height()) * Math.sin(Math.PI * h);
            double wiggle = Math.sin(2.6 * Math.PI * h + t * 0.35 + (seed & 0xFF)) * amp
                + Math.sin(5.3 * Math.PI * h - t * 0.6) * amp * 0.3;
            cx += px * wiggle;
            cz += pz * wiggle;
        }
        out[0] = cx;
        out[1] = cz;
    }

    /** Visible condensation funnel radius at absolute height y; 0 where no funnel is visible. */
    public double funnelRadius(double y) {
        double z = y - groundY;
        if (z < 0 || z > height()) {
            return 0.0;
        }
        return vortex.condensationRadius(z, maxFunnelRadius());
    }

    /** Where the funnel merges into the wall cloud. */
    public double maxFunnelRadius() {
        return Math.max(coreRadius * 3.2, 14.0);
    }

    /** Radius within which the vortex's wind field is evaluated at all. */
    public double influenceRadius() {
        return coreRadius * 9.0 + 16.0;
    }

    public TornadoState copy() {
        TornadoState t = new TornadoState();
        t.copyFrom(this);
        return t;
    }

    public void copyFrom(TornadoState o) {
        id = o.id;
        seed = o.seed;
        x = o.x;
        z = o.z;
        groundY = o.groundY;
        topX = o.topX;
        topZ = o.topZ;
        cloudBaseY = o.cloudBaseY;
        vx = o.vx;
        vz = o.vz;
        stage = o.stage;
        stageTicks = o.stageTicks;
        stageDuration = o.stageDuration;
        age = o.age;
        coreRadius = o.coreRadius;
        vMax = o.vMax;
        peakVMax = o.peakVMax;
        peakCoreRadius = o.peakCoreRadius;
        lclDepth = o.lclDepth;
        subVortices = o.subVortices;
        subVortexPhase = o.subVortexPhase;
        ropeFactor = o.ropeFactor;
        syncVortex();
    }
}
