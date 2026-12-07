package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.storms.physics.EnhancedFujita;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class StormLifecycleTest {
    static StormLifecycle.Environment flat(long seed) {
        Random random = new Random(seed);
        StormLifecycle.Settings settings = StormLifecycle.Settings.defaults();
        return new StormLifecycle.Environment() {
            @Override
            public double groundHeight(double x, double z) {
                return 64;
            }

            @Override
            public RandomGenerator random() {
                return random;
            }

            @Override
            public StormLifecycle.Settings settings() {
                return settings;
            }
        };
    }

    @Test
    void tornadoRunsThroughItsWholeLifeCycle() {
        StormLifecycle.Environment env = flat(42);
        StormState storm = StormLifecycle.createStorm(1, 7, 0, 0, -Math.PI / 4, env);
        storm.phase = StormPhase.MATURE;
        storm.phaseDuration = 1_000_000;
        TornadoState t = StormLifecycle.spawnTornado(storm, 1, EnhancedFujita.EF4, env);
        EnumSet<TornadoStage> seen = EnumSet.noneOf(TornadoStage.class);
        List<StormLifecycle.EventType> events = new ArrayList<>();
        double peak = 0;
        int ticks = 0;
        int[] ids = {10};
        while (storm.tornado != null && ticks < 20 * 60 * 20) {
            seen.add(storm.tornado.stage);
            peak = Math.max(peak, storm.tornado.peakGroundWind());
            StormLifecycle.tick(storm, env, () -> ids[0]++, e -> events.add(e.type()));
            ticks++;
        }
        assertNull(storm.tornado, "tornado must eventually dissipate");
        assertEquals(EnumSet.allOf(TornadoStage.class), seen);
        assertTrue(events.contains(StormLifecycle.EventType.TORNADO_MATURE));
        assertTrue(events.contains(StormLifecycle.EventType.TORNADO_DISSIPATED));
        EnhancedFujita rating = EnhancedFujita.fromWindSpeed(peak);
        assertNotNull(rating);
        assertTrue(rating.ordinal() >= 3, "EF4 target should reach at least EF3, got " + rating);
        assertTrue(t.subVortices >= 0);
    }

    @Test
    void spawnedTornadoPeaksAtTheRatingAskedFor() {
        for (EnhancedFujita rating : EnhancedFujita.values()) {
            for (long seed = 0; seed < 50; seed++) {
                StormLifecycle.Environment env = flat(seed);
                StormState storm = StormLifecycle.createStorm(1, seed, 0, 0, 0.3 * seed, env);
                TornadoState t = StormLifecycle.spawnTornado(storm, 1, rating, env);
                assertEquals(rating, t.peakRating(), "seed " + seed + ", storm speed " + storm.speed());
            }
        }
    }

    @Test
    void groundReachGrowsWithRating() {
        double last = 0;
        for (EnhancedFujita rating : EnhancedFujita.values()) {
            double reach = StormLifecycle.maxGroundReach(rating, 1.0, 24.0);
            assertTrue(reach > last, rating + " reach " + reach + " should exceed " + last);
            last = reach;
        }
    }

    @Test
    void stormMovesAndEventuallyDies() {
        StormLifecycle.Environment env = flat(3);
        StormState storm = StormLifecycle.createStorm(1, 99, 0, 0, 0.0, env);
        boolean alive = true;
        int ticks = 0;
        int[] ids = {1};
        while (alive && ticks < 20 * 60 * 30) {
            alive = StormLifecycle.tick(storm, env, () -> ids[0]++, e -> { });
            ticks++;
        }
        assertTrue(!alive, "storm must dissipate");
        assertTrue(storm.x > 1000, "storm heading east should travel east, x=" + storm.x);
    }

    @Test
    void rightFlankWindsAreStrongerByTranslation() {
        StormLifecycle.Environment env = flat(5);
        StormState storm = StormLifecycle.createStorm(1, 1, 0, 0, 0.0, env); // moving +x (east)
        storm.intensity = 0.0; // isolate the tornado's contribution
        TornadoState t = StormLifecycle.spawnTornado(storm, 1, EnhancedFujita.EF2, env);
        t.vx = 15;
        t.vz = 0;
        t.topX = t.x;
        t.topZ = t.z;
        t.ropeFactor = 0;
        t.syncVortex();
        WindField field = new WindField();
        double[] w = new double[3];
        double r = t.coreRadius;
        // Moving east, the right flank is south (+z); there cyclonic flow also points east.
        field.sample(List.of(storm), t.x, t.groundY + 10, t.z + r, w);
        double rightX = w[0];
        double right = Math.hypot(w[0], w[2]);
        field.sample(List.of(storm), t.x, t.groundY + 10, t.z - r, w);
        double leftX = w[0];
        double left = Math.hypot(w[0], w[2]);
        assertTrue(right > left + 15, "right flank " + right + " vs left " + left);
        // Opposite flanks: tangential parts cancel, leaving the translation velocity.
        assertEquals(15.0, (rightX + leftX) / 2.0, 0.5);
    }

    @Test
    void rainCoreLiesAheadOfTheUpdraft() {
        StormLifecycle.Environment env = flat(9);
        StormState storm = StormLifecycle.createStorm(1, 1, 0, 0, 0.0, env);
        storm.intensity = 1.0;
        double[] p = new double[2];
        storm.stormPoint(100 * storm.radius / 220, 50 * storm.radius / 220, p);
        double core = storm.rainAt(p[0], p[1]);
        double underUpdraft = storm.rainAt(storm.x, storm.z);
        assertTrue(core > 0.5, "forward flank core rain " + core);
        assertTrue(underUpdraft < core * 0.5, "rain-free base under the updraft " + underUpdraft);
    }
}
