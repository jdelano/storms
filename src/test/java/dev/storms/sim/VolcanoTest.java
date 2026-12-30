package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class VolcanoTest {
    private static Volcano volcano() {
        return new Volcano(1, 42L, 0.0, 0.0, 64, 124, 80.0, 20.0, true);
    }

    /** The land: flat ground at y 64 with the volcano's mountain on it, and the sea beyond 170 blocks east. */
    private static Volcano.Terrain terrain(Volcano v) {
        return new Volcano.Terrain() {
            @Override
            public double height(int x, int z) {
                double r = Math.hypot(x + 0.5 - v.x, z + 0.5 - v.z);
                return v.baseY + Math.floor(v.profile(r, Math.atan2(z + 0.5 - v.z, x + 0.5 - v.x)));
            }

            @Override
            public boolean water(int x, int z) {
                return x > 170;
            }
        };
    }

    @Test
    void aConeWithACalderaOnTop() {
        Volcano v = volcano();
        double rim = v.profile(v.calderaRadius + 3.0, 0.3);
        assertEquals(v.height(), rim, 3.0, "the rim stands at the summit");
        assertTrue(v.profile(0.0, 0.0) < rim - 12.0, "the caldera floor lies well below the rim");
        assertEquals(0.0, v.profile(v.baseRadius + 1.0, 1.0), 1e-9, "nothing beyond the base");
        double mid = v.profile(50.0, 2.0);
        assertTrue(mid > 2.0 && mid < v.height() * 0.5, "the flanks fall away: " + mid);
    }

    @Test
    void theMiddleRisesFirstAndTheSummitCavesInLast() {
        Volcano v = volcano();
        assertEquals(0.0, v.profileAt(10.0, 0.0, 0.0), 1e-9);
        assertTrue(v.profileAt(30.0, 0.0, 0.4) > v.profileAt(60.0, 0.0, 0.4) + 3.0);
        double prev = 0.0;
        for (double g = 0.0; g <= 1.0; g += 0.05) {
            double h = v.profileAt(45.0, 1.0, g);
            assertTrue(h >= prev - 1e-9, "the flank only rises");
            prev = h;
        }
        assertTrue(v.profileAt(0.0, 0.0, 0.8) > v.height() * 0.6, "a dome stands where the caldera will be");
        assertEquals(v.profile(0.0, 0.0), v.profileAt(0.0, 0.0, 1.0), 1e-9);
    }

    @Test
    void lavaRunsDownTheMountainAndOn() {
        Volcano v = volcano();
        Volcano.Terrain land = terrain(v);
        Random r = new Random(3);
        for (int i = 0; i < 5; i++) {
            Volcano.LavaFlow f = v.startFlow(r, land);
            assertTrue(f.count > 60, "flow " + i + " ran " + f.count + " blocks");
            double end = Math.hypot(f.xs[f.count - 1], f.zs[f.count - 1]);
            assertTrue(end > v.baseRadius * 0.8, "flow " + i + " ended " + end + " blocks out");
            assertTrue(f.ys[f.count - 1] < f.ys[0] - 30.0, "flow " + i + " ran downhill");
            for (int k = 1; k < f.count; k++) {
                assertTrue(f.ys[k] <= f.ys[k - 1] + 3.0, "flow " + i + " climbed at " + k);
            }
        }
    }

    /** The mountain's land with a ring wall {@code high} blocks tall around it at 45 to 47 blocks out. */
    private static Volcano.Terrain walled(Volcano v, double high) {
        Volcano.Terrain base = terrain(v);
        return new Volcano.Terrain() {
            @Override
            public double height(int x, int z) {
                double r = Math.hypot(x + 0.5 - v.x, z + 0.5 - v.z);
                return base.height(x, z) + (r >= 45.0 && r < 47.0 ? high : 0.0);
            }

            @Override
            public boolean water(int x, int z) {
                return base.water(x, z);
            }
        };
    }

    @Test
    void lavaPondsOverALowRiseButNotAHighWall() {
        Volcano v = volcano();
        Volcano.LavaFlow over = v.startFlow(new Random(4), walled(v, 2.5));
        double end = Math.hypot(over.xs[over.count - 1], over.zs[over.count - 1]);
        assertTrue(end > 60.0, "lava should spill over a low rise, ended " + end + " blocks out");
        Volcano w = volcano();
        Volcano.LavaFlow held = w.startFlow(new Random(4), walled(w, 12.0));
        double stop = Math.hypot(held.xs[held.count - 1], held.zs[held.count - 1]);
        assertTrue(stop < 48.0, "a high wall should hold lava back, but it got " + stop + " blocks out");
    }

    @Test
    void lavaBombsAreTheSameEverywhereAndLandAroundTheMountain() {
        Volcano v = volcano();
        v.phase = Volcano.Phase.ERUPTING;
        v.phaseTicks = 1200;
        Volcano.Terrain land = terrain(v);
        int bombs = 0;
        int outside = 0;
        for (long t = 1000; t < 1400; t++) {
            List<double[]> a = v.bombsAt(t);
            List<double[]> b = v.bombsAt(t);
            assertEquals(a.size(), b.size());
            for (int i = 0; i < a.size(); i++) {
                assertEquals(a.get(i)[0], b.get(i)[0], 0.0);
                double[] land0 = v.landing(a.get(i), land);
                double d = Math.hypot(land0[0], land0[2]);
                assertTrue(d < 220.0, "a bomb flew " + d + " blocks");
                if (d > v.calderaRadius + 3.0) {
                    outside++;
                }
                bombs++;
            }
        }
        assertTrue(bombs > 40, "bombs thrown in 20 seconds: " + bombs);
        assertTrue(outside > bombs / 2, outside + " of " + bombs + " cleared the rim");
    }

    @Test
    void itRisesWakesEruptsAndFallsQuiet() {
        Volcano v = volcano();
        Volcano.Terrain land = terrain(v);
        Random r = new Random(9);
        boolean erupted = false;
        int peakFlows = 0;
        int pyroclastic = 0;
        for (int t = 0; t < 20000 && !v.done(); t += 10) {
            v.step(10, r, land);
            if (v.phase == Volcano.Phase.ERUPTING) {
                erupted = true;
                assertTrue(v.columnHeight() > 100.0 || v.phaseTicks < 400);
                pyroclastic = Math.max(pyroclastic, v.pyroclastic.size());
            }
            peakFlows = Math.max(peakFlows, v.flows.size());
        }
        assertTrue(erupted);
        assertTrue(v.done(), "still " + v.phase);
        assertTrue(peakFlows >= 4, "lava flows: " + peakFlows);
        assertTrue(pyroclastic >= 1, "pyroclastic flows");
        for (Volcano.LavaFlow f : v.flows) {
            assertFalse(f.advancing());
            assertTrue(f.front > 20.0, "flow front got " + f.front);
        }
        assertEquals(0.0, v.eruption(), 1e-9);
    }
}
