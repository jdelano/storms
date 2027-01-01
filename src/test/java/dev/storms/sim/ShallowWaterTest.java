package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ShallowWaterTest {
    private static final double SEA = 63.0;

    /** A channel running from open sea 25 deep at low x up a beach onto land, the same across. */
    private static ShallowWater beach(int nx, int nz) {
        float[] ground = new float[nx * nz];
        for (int j = 0; j < nz; j++) {
            for (int i = 0; i < nx; i++) {
                double h;
                if (i < nx / 2) {
                    h = SEA - 25.0;
                } else {
                    // A shelf rising to the shore at three quarters of the way, then land rising on.
                    double f = (i - nx / 2.0) / (nx / 2.0);
                    h = SEA - 25.0 + f * 45.0;
                }
                ground[j * nx + i] = (float) h;
            }
        }
        return new ShallowWater(nx, nz, 0.0, 0.0, SEA, ground);
    }

    private static int shore(ShallowWater w) {
        for (int i = 0; i < w.nx; i++) {
            if (w.bed(i, 0) >= SEA) {
                return i;
            }
        }
        return w.nx;
    }

    @Test
    void stillSeaStaysStillAndTheLandStaysDry() {
        ShallowWater w = beach(120, 4);
        for (int t = 0; t < 600; t++) {
            w.tick(null);
        }
        int shore = shore(w);
        for (int i = 0; i < w.nx; i++) {
            if (i < shore) {
                assertEquals(SEA, w.surface(i, 1), 0.01, "sea at column " + i);
            } else {
                assertTrue(w.depth(i, 1) < ShallowWater.DRY, "land dry at column " + i);
            }
        }
    }

    @Test
    void waterIsNeitherMadeNorLost() {
        // A basin walled in on every side, with a mound of water dropped into it.
        int n = 40;
        float[] ground = new float[n * n];
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                boolean wall = i == 0 || j == 0 || i == n - 1 || j == n - 1;
                ground[j * n + i] = (float) (wall ? SEA + 20 : SEA - 10 + 0.1 * i);
            }
        }
        ShallowWater w = new ShallowWater(n, n, 0.0, 0.0, SEA, ground);
        double before = w.volume();
        for (int t = 0; t < 2000; t++) {
            w.tick(null);
        }
        assertEquals(before, w.volume(), before * 1e-3);
    }

    @Test
    void aWaveSlowsAndGrowsAsTheSeaShallowsRunsUpTheBeachAndDrainsAway() {
        // Wide enough that its middle is clear of the band along the edges held to the far-off sea.
        ShallowWater w = beach(240, 2 * ShallowWater.SPONGE + 32);
        int mid = w.nz / 2;
        int shore = shore(w);
        // A tsunami 6 high coming from far off to the low-x side.
        Tsunami tsunami = new Tsunami(1, 1, -Tsunami.REFERENCE_DISTANCE, 3.0, 6.0);
        tsunami.age = (int) (Tsunami.REFERENCE_DISTANCE / Tsunami.SPEED) - 20;
        ShallowWater.Forcing forcing = new ShallowWater.Forcing() {
            @Override
            public double elevation(double x, double z) {
                return tsunami.farField(x, z);
            }

            @Override
            public void direction(double x, double z, double[] out) {
                out[0] = 1.0;
                out[1] = 0.0;
            }
        };
        double[] highest = new double[w.nx];
        double[] lowest = new double[w.nx];
        java.util.Arrays.fill(highest, Double.NEGATIVE_INFINITY);
        java.util.Arrays.fill(lowest, Double.POSITIVE_INFINITY);
        int ticks = (int) (tsunami.trainSeconds() * 20) + 600;
        int deepArrives = -1;
        int shallowArrives = -1;
        int deep = 40;
        // Four blocks deep, and a block and a half deep near the water's edge.
        int shallow = shore - (int) Math.round(4.0 / (45.0 / (w.nx / 2.0)));
        int edge = shore - (int) Math.round(1.5 / (45.0 / (w.nx / 2.0)));
        boolean bared = false;
        for (int t = 0; t < ticks; t++) {
            tsunami.age++;
            w.tick(forcing);
            for (int i = 0; i < w.nx; i++) {
                if (w.depth(i, mid) > ShallowWater.DRY) {
                    highest[i] = Math.max(highest[i], w.surface(i, mid));
                    lowest[i] = Math.min(lowest[i], w.surface(i, mid));
                }
            }
            if (w.depth(edge, mid) < ShallowWater.DRY) {
                bared = true;
            }
            if (deepArrives < 0 && w.surface(deep, mid) < SEA - 0.3) {
                deepArrives = t;
            }
            if (shallowArrives < 0 && w.surface(shallow, mid) < SEA - 0.3) {
                shallowArrives = t;
            }
        }
        double deepCrest = highest[deep] - SEA;
        double shoreCrest = highest[shallow] - SEA;
        int furthest = shore;
        for (int i = shore; i < w.nx; i++) {
            if (highest[i] > Double.NEGATIVE_INFINITY) {
                furthest = i;
            }
        }
        double runUp = w.bed(furthest, mid) - SEA;
        System.out.printf("deep crest %.2f, near the shore %.2f, run-up %.2f blocks above the sea, %d columns inland;"
                + " the drawback reached deep water at tick %d, the shallows at %d; lowest near the shore %.2f%n",
            deepCrest, shoreCrest, runUp, furthest - shore, deepArrives, shallowArrives, lowest[shallow] - SEA);
        assertTrue(bared, "the sea draws back off the shore first, baring the sea bed");
        assertTrue(lowest[shallow] < SEA - 0.8, "the sea draws back off the shore first");
        assertTrue(shoreCrest > deepCrest * 1.05, "the wave grows as the sea shallows");
        assertTrue(shallowArrives > deepArrives, "it slows in shallow water");
        assertTrue(runUp > 4.0 && runUp < 12.0, "it runs up the land about as high as the tsunami: " + runUp);
        // Long after, the land has drained.
        for (int t = 0; t < 1500; t++) {
            w.tick(null);
        }
        for (int i = shore + 2; i < w.nx; i++) {
            assertTrue(w.depth(i, mid) < 0.2, "drained at column " + i + ": " + w.depth(i, mid));
        }
    }

    /**
     * Sea on the side the wave comes from, then a ridge of land higher than the wave, then a bay
     * running off the far edge of the grid: the wave must not come in from behind the ridge.
     */
    @Test
    void theWaveOnlyComesInFromTheOpenSeaItCrosses() {
        int nx = 120;
        int nz = 40;
        float[] ground = new float[nx * nz];
        for (int j = 0; j < nz; j++) {
            for (int i = 0; i < nx; i++) {
                double h = i < 50 ? SEA - 20.0 : i < 64 ? SEA + 20.0 : SEA - 15.0;
                ground[j * nx + i] = (float) h;
            }
        }
        ShallowWater w = new ShallowWater(nx, nz, 0.0, 0.0, SEA, ground);
        // A wave 6 high travelling +x, everywhere at once far out, as the forcing would have it.
        ShallowWater.Forcing f = new ShallowWater.Forcing() {
            @Override
            public double elevation(double x, double z) {
                return w.ticks() > 20 ? 6.0 : 0.0;
            }

            @Override
            public void direction(double x, double z, double[] out) {
                out[0] = 1.0;
                out[1] = 0.0;
            }
        };
        double nearHigh = 0.0;
        double farHigh = 0.0;
        for (int t = 0; t < 900; t++) {
            w.tick(f);
            nearHigh = Math.max(nearHigh, w.surface(40, nz / 2) - SEA);
            farHigh = Math.max(farHigh, w.surface(90, nz / 2) - SEA);
        }
        assertTrue(nearHigh > 4.0, "the wave came in over the open sea: " + nearHigh);
        assertTrue(farHigh < 0.5, "no wave from behind the ridge: " + farHigh);
    }

    /** Moving the grid on keeps the water where the old and new grids overlap. */
    @Test
    void aGridMovedOnCarriesOnTheWater() {
        int n = 40;
        float[] ground = new float[n * n];
        java.util.Arrays.fill(ground, (float) (SEA - 10.0));
        ShallowWater a = new ShallowWater(n, n, 0.0, 0.0, SEA, ground);
        ShallowWater b = new ShallowWater(n, n, 16.0 * ShallowWater.CELL, 0.0, SEA, ground);
        ShallowWater.Forcing f = new ShallowWater.Forcing() {
            @Override
            public double elevation(double x, double z) {
                return 3.0;
            }

            @Override
            public void direction(double x, double z, double[] out) {
                out[0] = 0.0;
                out[1] = 0.0;
            }
        };
        for (int t = 0; t < 400; t++) {
            a.tick(f);
        }
        b.continueFrom(a);
        assertEquals(a.surface(20, 20), b.surface(4, 20), 1e-4);
        assertEquals(a.surface(39, 5), b.surface(23, 5), 1e-4);
        assertEquals(SEA, b.surface(30, 20), 1e-4);
    }

    /** Sea water is clear as it comes in; it browns once it has run over the land, not before. */
    @Test
    void waterBrownsOnlyOnceItHasRunOverTheLand() {
        ShallowWater w = beach(240, 2 * ShallowWater.SPONGE + 32);
        int mid = w.nz / 2;
        int shore = shore(w);
        ShallowWater.Forcing f = new ShallowWater.Forcing() {
            @Override
            public double elevation(double x, double z) {
                return w.ticks() > 20 ? 6.0 : 0.0;
            }

            @Override
            public void direction(double x, double z, double[] out) {
                out[0] = 1.0;
                out[1] = 0.0;
            }
        };
        float landMud = 0.0F;
        float seaMud = 0.0F;
        for (int t = 0; t < 900; t++) {
            w.tick(f);
            for (int i = shore + 1; i < w.nx; i++) {
                if (w.depth(i, mid) > 0.3F) {
                    landMud = Math.max(landMud, w.silt(i, mid));
                }
            }
            seaMud = Math.max(seaMud, w.silt(ShallowWater.SPONGE + 4, mid));
            for (int i = 0; i < w.nx; i++) {
                assertTrue(w.silt(i, mid) >= 0.0F && w.silt(i, mid) <= 1.0F);
            }
        }
        assertTrue(landMud > 0.5F, "water that ran over the land browned: " + landMud);
        assertTrue(seaMud < 0.05F, "the sea far out stayed clear: " + seaMud);
    }
}
