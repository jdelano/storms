package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EarthquakeTest {
    @Test
    void biggerQuakesHaveLongerFaultsAndOnlyBigOnesSplitTheGround() {
        assertEquals(79.4, Earthquake.faultLength(7.0), 0.5);
        assertEquals(794.3, Earthquake.faultLength(9.0), 1.0);
        assertEquals(2511.9, Earthquake.faultLength(10.0), 1.0);
        assertEquals(0.0, Earthquake.chasmHalfWidth(6.4));
        assertEquals(0.0, Earthquake.chasmDepth(6.4));
        assertTrue(!new Earthquake(1, 1, 0, 0, 6.0, 0).ruptures());
        assertTrue(new Earthquake(1, 1, 0, 0, 6.5, 0).ruptures());
        // A crack at 7, a chasm at 8, a gorge at 9, an abyss at 10.
        assertEquals(1.0, Earthquake.chasmHalfWidth(7.0), 1e-9);
        assertEquals(6.0, Earthquake.chasmDepth(7.0), 1e-9);
        assertTrue(Earthquake.chasmDepth(9.0) > 50.0);
        assertTrue(Earthquake.chasmHalfWidth(10.0) > 6.0);
        // At 10 deeper than the whole world is tall: no bottom.
        assertTrue(Earthquake.chasmDepth(10.0) > 384.0);
        assertTrue(Earthquake.chasmDepth(9.5) > Earthquake.chasmDepth(9.0) * 2.0);
        // Shaking lasts seconds for a small one, a minute for a 10.
        assertEquals(4.0, Earthquake.durationSeconds(4.0), 1e-9);
        assertTrue(Earthquake.durationSeconds(10.0) > 60.0);
        assertEquals(2.0, Earthquake.durationSeconds(1.0), 1e-9);
    }

    @Test
    void shakingDiesAwayWithDistanceFromTheFault() {
        assertEquals(12.0, Earthquake.intensity(10.0, 0.0), 1e-9);
        assertEquals(9.5, Earthquake.intensity(7.0, 0.0), 1e-9);
        double last = Double.MAX_VALUE;
        for (double d = 0; d < 5000; d += 50) {
            double i = Earthquake.intensity(8.0, d);
            assertTrue(i <= last);
            last = i;
        }
        // A small quake is only felt close by; a great one far and wide.
        assertTrue(Earthquake.intensity(3.0, 100.0) < 2.5);
        assertTrue(Earthquake.intensity(9.0, 1000.0) > 7.0);
        assertEquals(0.0, Earthquake.reach(3.0, 4.0));
        for (double m = 4; m <= 10; m += 0.5) {
            double r = Earthquake.reach(m, 4.0);
            assertEquals(4.0, Earthquake.intensity(m, r), 1e-6, "magnitude " + m);
        }
        // Distance is to the fault, not the epicentre: along a long fault it shakes just as hard.
        Earthquake q = new Earthquake(1, 7, 0, 0, 9.0, 0.0);
        assertEquals(q.intensityAt(0, 50), q.intensityAt(300, 50), 1e-9);
        assertTrue(q.intensityAt(600, 50) < q.intensityAt(300, 50));
        assertEquals(12, Earthquake.roman(13.0));
        assertEquals(1, Earthquake.roman(0.2));
        assertEquals(8, Earthquake.roman(8.9));
    }

    @Test
    void theStrongShakingArrivesWithTheSWaveAndDiesDown() {
        Earthquake q = new Earthquake(1, 3, 0, 0, 7.0, 0.0);
        double d = 600.0;
        double tP = d / Earthquake.P_WAVE_SPEED * 20.0;
        double tS = d / Earthquake.S_WAVE_SPEED * 20.0;
        assertEquals(0.0, q.envelope(d, tP - 1), 1e-9);
        double pWave = q.envelope(d, (tP + tS) / 2.0);
        assertTrue(pWave > 0.1 && pWave <= 0.3, "a light jolt first: " + pWave);
        double strong = q.envelope(d, tS + 0.2 * q.durationTicks());
        assertEquals(1.0, strong, 1e-9);
        assertTrue(q.envelope(d, tS + 0.7 * q.durationTicks()) < 0.5);
        assertEquals(0.0, q.envelope(d, tS + q.durationTicks() + 1), 1e-9);
        assertTrue(q.shakingAt(0, 0, 0.2 * q.durationTicks()) > 0.5);
        assertEquals(0.0, Earthquake.amplitude(1.0), 1e-9);
        assertEquals(1.0, Earthquake.amplitude(12.0), 1e-9);
    }

    @Test
    void theChasmFollowsTheFaultAndPinchesOutAtItsEnds() {
        Earthquake q = new Earthquake(1, 42, 100, -40, 10.0, 0.3);
        double[] p = new double[2];
        q.tracePoint(0, 0, p);
        assertEquals(100.0, p[0], 1e-9);
        assertEquals(-40.0, p[1], 1e-9);
        assertTrue(q.chasmDepthAt(100.5, -40.5) > 100.0, "deep in the middle: " + q.chasmDepthAt(100.5, -40.5));

        double half = 0.5 * q.faultLength();
        double widest = 0;
        for (double along = -half + 1; along < half - 1; along += 37.0) {
            // Measure the width across the trace there.
            int open = 0;
            for (double across = -30; across <= 30; across += 0.25) {
                q.tracePoint(along, across, p);
                if (q.chasmDepthAt(p[0], p[1]) > 0) {
                    open++;
                }
            }
            double width = open * 0.25;
            widest = Math.max(widest, width);
            double u = along / half;
            double expect = 2.0 * Earthquake.chasmHalfWidth(10.0) * (0.35 + 0.65 * Math.sqrt(Math.sqrt(1 - u * u)));
            assertTrue(width > 0.5 * expect && width < 1.4 * expect, "width " + width + " at " + along + ", expected about " + expect);
        }
        assertTrue(widest > 12.0, "a dozen blocks across: " + widest);
        // Nothing beyond the ends, or off to the side.
        q.tracePoint(half + 2.0, 0, p);
        assertEquals(0.0, q.chasmDepthAt(p[0], p[1]));
        q.tracePoint(0, 25.0, p);
        assertEquals(0.0, q.chasmDepthAt(p[0], p[1]));
        // Shallower toward the ends.
        q.tracePoint(0.9 * half, 0, p);
        double nearEnd = q.chasmDepthAt(p[0], p[1]);
        assertTrue(nearEnd < 0.6 * q.chasmDepthAt(100.5, -40.5), "near the end " + nearEnd);
        // The walls slope in: shallower toward the lip.
        q.tracePoint(0, 0, p);
        double centre = q.chasmDepthAt(p[0], p[1]);
        q.tracePoint(0, 0.85 * Earthquake.chasmHalfWidth(10.0) * 0.82, p);
        assertTrue(q.chasmDepthAt(p[0], p[1]) < centre);
        // No chasm for a quake too small to break the surface.
        assertEquals(0.0, new Earthquake(1, 42, 0, 0, 6.0, 0).chasmDepthAt(0.5, 0.5));
    }

    @Test
    void magnitudesFollowGutenbergRichter() {
        assertEquals(3.0, Earthquake.rollMagnitude(0.0, 3.0, 7.0, 1.0), 1e-9);
        assertTrue(Earthquake.rollMagnitude(0.999999, 3.0, 7.0, 1.0) <= 7.0 + 1e-9);
        // Half of them are within log10(2) of the smallest.
        assertEquals(3.0 + Math.log10(2.0), Earthquake.rollMagnitude(0.5, 3.0, 20.0, 1.0), 1e-6);
        int big = 0;
        java.util.Random r = new java.util.Random(5);
        for (int i = 0; i < 100_000; i++) {
            if (Earthquake.rollMagnitude(r.nextDouble(), 3.0, 9.0, 1.0) >= 5.0) {
                big++;
            }
        }
        // About 1 in 100 reach two magnitudes higher.
        assertTrue(big > 800 && big < 1200, "magnitude 5+: " + big);
        assertEquals(6.8, Earthquake.largestAftershock(8.0), 1e-9);
        assertEquals(3.0, Earthquake.rollMagnitude(0.3, 3.0, 2.0, 1.0));
    }

    @Test
    void itIsOverOnceTheShakingHasPassedAndTheRuptureHasRunItsLength() {
        Earthquake q = new Earthquake(1, 1, 0, 0, 8.0, 0);
        assertTrue(!q.finished());
        q.age = 100_000;
        assertTrue(!q.finished(), "the rupture hasn't finished");
        q.ruptureFront = 0.5 * q.faultLength();
        assertTrue(q.finished());
        Earthquake small = new Earthquake(2, 1, 0, 0, 4.0, 0);
        small.age = 10;
        assertTrue(!small.finished());
        small.age = 1000;
        assertTrue(small.finished());
    }

    @Test
    void everyFeltQuakeSettlesSomeSandAndStrongerOnesMore() {
        assertEquals(0.0, Earthquake.settledSandShare(2.9), 1e-9);
        assertEquals(0.06, Earthquake.settledSandShare(Earthquake.FELT_INTENSITY), 1e-9);
        double last = 0.0;
        for (double i = 3.0; i <= 12.0; i += 0.25) {
            double share = Earthquake.settledSandShare(i);
            assertTrue(share >= last && share <= 1.0, "share " + share + " at " + i);
            last = share;
        }
        assertEquals(1.0, Earthquake.settledSandShare(7.5), 1e-9);
        // A natural magnitude 4 a few dozen blocks off, felt at about III to IV, settles some.
        assertTrue(Earthquake.settledSandShare(Earthquake.intensity(4.0, 40.0)) > 0.08);
        // The top block only in light shaking, deeper in strong.
        assertEquals(1, Earthquake.settledSandDepth(3.5));
        assertEquals(2, Earthquake.settledSandDepth(5.0));
        assertEquals(3, Earthquake.settledSandDepth(7.0));
        assertEquals(3, Earthquake.settledSandDepth(12.0));
    }
}
