package dev.storms.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FunnelRideTest {
    private static Vortex vortex(double coreRadius, double vMax) {
        return new Vortex().set(coreRadius, vMax);
    }

    @Test
    void theCoreHoldsOnlyNearTheAxisAndOnlyInAStrongTornado() {
        Vortex strong = vortex(20, 70);
        assertEquals(1.0, FunnelRide.grip(strong, 5), 1e-9);
        assertEquals(1.0, FunnelRide.grip(strong, 20), 1e-9);
        double edge = FunnelRide.grip(strong, 35);
        assertTrue(edge > 0.0 && edge < 1.0, "fading at 1.75 core radii: " + edge);
        assertEquals(0.0, FunnelRide.grip(strong, 45), 1e-9);
        assertTrue(FunnelRide.grip(vortex(20, 33), 5) < 0.02, "an EF0 can't lift a person");
    }

    @Test
    void theClimbCirclesCyclonicallyTowardTheHelixAndRises() {
        Vortex v = vortex(20, 70);
        double[] out = new double[3];
        // Far out on the +x side: pulled in, and swept round toward -z (counter-clockwise seen from above).
        FunnelRide.rideVelocity(v, 30, 0, out);
        assertTrue(out[0] < -5, "inward: " + out[0]);
        assertTrue(out[2] < -5, "cyclonic: " + out[2]);
        assertTrue(out[1] >= 8 && out[1] <= 22, "climb " + out[1]);
        // On the helix: no radial motion, just circling and climbing.
        FunnelRide.rideVelocity(v, FunnelRide.ORBIT * 20, 0, out);
        assertEquals(0.0, out[0], 1e-9);
        assertEquals(-FunnelRide.MAX_SPIN, out[2], 1e-9);
    }

    @Test
    void theTopThrowsOutward() {
        Vortex v = vortex(20, 70);
        double[] out = new double[3];
        FunnelRide.ejectVelocity(v, 0, 10, out);
        assertEquals(FunnelRide.EJECT_SPEED, out[2], 1e-9);
        assertTrue(out[1] > 0);
        assertTrue(FunnelRide.atTop(60, 70));
        assertTrue(!FunnelRide.atTop(50, 70));
    }

    /**
     * A person caught at the foot of the funnel, steered as EntityWindPhysics steers them and
     * moved as vanilla moves an airborne mob, climbs to the top of the funnel within a few seconds
     * without leaving the core.
     */
    @Test
    void aPersonRidesToTheTopInAFewSeconds() {
        Vortex v = vortex(20, 70);
        Aerodynamics.Integrator it = Aerodynamics.Integrator.LIVING;
        double height = 75;
        double[] p = {25, 0, 0};
        double[] vel = {0, 0, 0};
        double[] target = new double[3];
        double widest = 0;
        int ticks = 0;
        while (!FunnelRide.atTop(p[1], height) && ticks < 400) {
            FunnelRide.rideVelocity(v, p[0], p[2], target);
            double ux = vel[0] + (target[0] * Aerodynamics.MS_TO_BT - vel[0]) * 0.18;
            double uy = vel[1] + (target[1] * Aerodynamics.MS_TO_BT - vel[1]) * 0.18;
            double uz = vel[2] + (target[2] * Aerodynamics.MS_TO_BT - vel[2]) * 0.18;
            double[] v1 = {ux / it.horizontalRetention(), uy / it.verticalRetention() + it.gravity(), uz / it.horizontalRetention()};
            p[0] += v1[0];
            p[1] += v1[1];
            p[2] += v1[2];
            vel[0] = v1[0] * it.horizontalRetention();
            vel[1] = (v1[1] - it.gravity()) * it.verticalRetention();
            vel[2] = v1[2] * it.horizontalRetention();
            if (ticks > 40) {
                widest = Math.max(widest, Math.hypot(p[0], p[2]));
            }
            ticks++;
        }
        assertTrue(ticks < 20 * 10, "reached the top in " + ticks + " ticks");
        assertTrue(ticks > 20 * 3, "not shot up instantly: " + ticks + " ticks");
        assertTrue(widest < 20 * FunnelRide.HOLD, "stayed in the core: " + widest);
    }
}
