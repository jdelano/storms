package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import java.util.function.IntBinaryOperator;
import org.junit.jupiter.api.Test;

class WildfireTest {
    private static final Wildfire.Listener QUIET = (cx, cz, cell) -> {
    };

    /** Grassland, with fuel 0 wherever {@code bare} answers non-zero, and rain where {@code wet} does. */
    private static Wildfire.Land land(IntBinaryOperator bare, IntBinaryOperator wet) {
        return new Wildfire.Land() {
            @Override
            public boolean sample(int cx, int cz, float[] out) {
                out[0] = bare.applyAsInt(cx, cz) != 0 ? 0.0F : 0.7F;
                out[1] = 0.1F;
                out[2] = 64;
                return true;
            }

            @Override
            public boolean raining(int cx, int cz) {
                return wet.applyAsInt(cx, cz) != 0;
            }
        };
    }

    private static void run(Wildfire f, Wildfire.Land land, double windX, int ticks, long seed) {
        Random r = new Random(seed);
        for (int t = 0; t < ticks; t += 10) {
            f.step(10, windX, 0.0, 1.0, r, land, QUIET);
        }
    }

    @Test
    void spreadsFarFasterDownwind() {
        for (long seed = 1; seed <= 3; seed++) {
            Wildfire f = new Wildfire(1, seed, 0, 0);
            Wildfire.Land land = land((x, z) -> 0, (x, z) -> 0);
            assertTrue(f.ignite(0, 0, land, new Random(seed), QUIET));
            run(f, land, 10.0, 1200, seed);
            int east = 0;
            int west = 0;
            for (long k : f.cells().keySet()) {
                if (f.cells().get(k).state == Wildfire.State.BARE) {
                    continue;
                }
                east = Math.max(east, Wildfire.keyX(k));
                west = Math.max(west, -Wildfire.keyX(k));
            }
            assertTrue(east >= 8, "the fire ran " + east + " cells downwind in a minute");
            assertTrue(east > 2 * Math.max(1, west), "downwind " + east + " cells, upwind " + west);
        }
    }

    @Test
    void stopsAtAFirebreakInALightWind() {
        Wildfire f = new Wildfire(1, 7, 0, 0);
        // A river three cells wide, five cells east of where it starts.
        Wildfire.Land land = land((x, z) -> x >= 5 && x <= 7 ? 1 : 0, (x, z) -> 0);
        f.ignite(0, 0, land, new Random(7), QUIET);
        run(f, land, 4.0, 6000, 7);
        for (long k : f.cells().keySet()) {
            Wildfire.Cell c = f.cells().get(k);
            if (c.state != Wildfire.State.BARE) {
                assertTrue(Wildfire.keyX(k) < 5, "fire crossed the river at " + Wildfire.keyX(k));
            }
        }
    }

    @Test
    void burnsItselfOut() {
        Wildfire f = new Wildfire(1, 3, 0, 0);
        // An island of grass 24 cells across.
        Wildfire.Land land = land((x, z) -> Math.abs(x) > 12 || Math.abs(z) > 12 ? 1 : 0, (x, z) -> 0);
        f.ignite(0, 0, land, new Random(3), QUIET);
        run(f, land, 5.0, 40000, 3);
        assertTrue(f.done(), "still burning: " + f.burning().size());
        assertTrue(f.burnedCount() > 100, "burned " + f.burnedCount() + " cells");
    }

    @Test
    void rainDousesItAndItSmokes() {
        Wildfire f = new Wildfire(1, 5, 0, 0);
        Wildfire.Land dry = land((x, z) -> 0, (x, z) -> 0);
        f.ignite(0, 0, dry, new Random(5), QUIET);
        run(f, dry, 8.0, 600, 5);
        int alight = f.burning().size();
        assertTrue(alight > 3, "burning " + alight);
        Wildfire.Land wet = land((x, z) -> 0, (x, z) -> 1);
        int[] doused = {0};
        f.step(10, 8.0, 0.0, 1.0, new Random(5), wet, new Wildfire.Listener() {
            @Override
            public void caught(int cx, int cz, Wildfire.Cell cell) {
            }

            @Override
            public void doused(int cx, int cz, Wildfire.Cell cell) {
                doused[0]++;
            }
        });
        assertEquals(0, f.burning().size());
        assertEquals(alight, doused[0]);
        assertFalse(f.done(), "the doused fire should still be smoking");
        for (long k : f.smoking()) {
            assertTrue(f.cells().get(k).smoking() > 0.2F);
        }
        run(f, wet, 8.0, Wildfire.SMOKE_TICKS + 20, 5);
        assertTrue(f.done());
    }

    @Test
    void nothingToBurnNoFire() {
        Wildfire f = new Wildfire(1, 1, 0, 0);
        assertFalse(f.ignite(0, 0, land((x, z) -> 1, (x, z) -> 0), new Random(1), QUIET));
        assertTrue(f.done());
    }
}
