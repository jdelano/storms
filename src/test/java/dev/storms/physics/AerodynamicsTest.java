package dev.storms.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AerodynamicsTest {
    static final Aerodynamics.Body PERSON = new Aerodynamics.Body(70, 0.75, 0.5, 1.0);
    static final Aerodynamics.Body COW = new Aerodynamics.Body(600, 1.8, 1.4, 1.05);

    /** Runs the forcing + a faithful copy of vanilla's airborne LivingEntity integration. */
    static double[] simulate(Aerodynamics.Body body, Aerodynamics.Integrator it, double[] windMs, int ticks) {
        double[] v = {0, 0, 0};
        double[] w = {windMs[0] * Aerodynamics.MS_TO_BT, windMs[1] * Aerodynamics.MS_TO_BT, windMs[2] * Aerodynamics.MS_TO_BT};
        double[] d = new double[3];
        for (int i = 0; i < ticks; i++) {
            Aerodynamics.step(body, it, v, w, true, 1.0, d);
            v[0] += d[0];
            v[1] += d[1];
            v[2] += d[2];
            // vanilla: v = (v1 - g) * f
            v[0] *= it.horizontalRetention();
            v[1] = (v[1] - it.gravity()) * it.verticalRetention();
            v[2] *= it.horizontalRetention();
        }
        return new double[]{v[0] * Aerodynamics.BT_TO_MS, v[1] * Aerodynamics.BT_TO_MS, v[2] * Aerodynamics.BT_TO_MS};
    }

    @Test
    void terminalVelocitiesAreRealistic() {
        // Skydivers fall at ~55 m/s belly-down; tumbling bodies somewhat faster.
        double vt = PERSON.terminalVelocity();
        assertTrue(vt > 45 && vt < 70, "person terminal velocity " + vt);
        assertTrue(COW.terminalVelocity() > vt * 1.3);
    }

    @Test
    void stillAirFallReachesRealTerminalVelocityUnderMinecraftGravity() {
        // With the vanilla drag cancelled and forces scaled, a person falling in still air inside
        // the storm's wind field settles at their real terminal velocity.
        double[] v = simulate(PERSON, Aerodynamics.Integrator.LIVING, new double[]{0, 0, 0}, 400);
        assertEquals(-PERSON.terminalVelocity(), v[1], 1.0);
    }

    @Test
    void liftOffHappensExactlyAboveTerminalVelocity() {
        double vt = PERSON.terminalVelocity();
        double[] below = simulate(PERSON, Aerodynamics.Integrator.LIVING, new double[]{0, vt - 5, 0}, 400);
        double[] above = simulate(PERSON, Aerodynamics.Integrator.LIVING, new double[]{0, vt + 5, 0}, 400);
        assertTrue(below[1] < 0, "updraft below terminal velocity cannot lift: " + below[1]);
        assertTrue(above[1] > 0, "updraft above terminal velocity lifts: " + above[1]);
        assertEquals(5.0, above[1], 1.0, "rises at (updraft − terminal velocity)");
    }

    @Test
    void lightObjectsFollowTheWindHeavyObjectsLag() {
        Aerodynamics.Body leaf = new Aerodynamics.Body(0.3, 0.06, 0.05, 1.0);
        double[] wind = {50, 0, 0};
        double[] leafV = simulate(leaf, Aerodynamics.Integrator.ITEM, wind, 10);
        double[] cowV = simulate(COW, Aerodynamics.Integrator.LIVING, wind, 10);
        // Quadratic drag: v_rel(t) = v0 / (1 + s k v0 t) -> ~41.7 m/s after 0.5 s.
        assertEquals(41.7, leafV[0], 1.5, "light debris quickly approaches wind speed");
        assertTrue(simulate(leaf, Aerodynamics.Integrator.ITEM, wind, 60)[0] > 47);
        assertTrue(cowV[0] < 25, "a cow accelerates slowly: " + cowV[0]);
    }

    @Test
    void implicitDragNeverOvershootsTheWind() {
        Aerodynamics.Body feather = new Aerodynamics.Body(0.005, 0.05, 0.05, 1.2);
        double[] v = {0, 0, 0};
        double[] w = {4.0, 0, 0};
        double[] d = new double[3];
        Aerodynamics.step(feather, Aerodynamics.Integrator.NONE_DRAG, v, w, false, 1.0, d);
        assertTrue(d[0] > 3.9 && d[0] <= 4.0, "delta " + d[0]);
    }

    @Test
    void groundedBodiesAreOnlyPushedByRealDrag() {
        double[] v = {0, 0, 0};
        double[] w = {1.0, 0, 0}; // 20 m/s
        double[] d = new double[3];
        Aerodynamics.step(PERSON, Aerodynamics.Integrator.LIVING, v, w, false, 1.0, d);
        // a = s k q² ≈ 3.26 * 0.0066 * 1 = 0.021 b/t per tick
        assertEquals(Aerodynamics.Integrator.LIVING.gravityScale() * PERSON.kHorizontal(), d[0], 0.002);
    }
}
