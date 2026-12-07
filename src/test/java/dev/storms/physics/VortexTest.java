package dev.storms.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VortexTest {
    @Test
    void profilePeaksAtCoreRadius() {
        assertEquals(1.0, Vortex.profile(1.0), 1e-3);
        double best = 0;
        double bestX = 0;
        for (double x = 0.01; x < 5; x += 0.001) {
            double v = Vortex.profile(x);
            if (v > best) {
                best = v;
                bestX = x;
            }
        }
        assertEquals(1.0, bestX, 0.01, "Burgers–Rott maximum must sit at r = Rc");
        // Potential-vortex decay outside the core: v·r roughly constant at 2–3.5 Rc
        double c2 = Vortex.profile(2) * 2;
        double c35 = Vortex.profile(3.5) * 3.5;
        assertEquals(c2, c35, 0.08 * c2);
        // ...and tapered into the parent circulation far away
        assertTrue(Vortex.profile(10) * 10 < 0.5 * c2);
    }

    @Test
    void pressureDeficitIsCyclostrophic() {
        // Central deficit of a Burgers–Rott vortex ≈ 1.66 ρ vMax² (Rankine is exactly 1.0; the
        // Burgers–Rott outer flow carries more circulation for the same peak speed).
        double p0 = Vortex.normalizedPressureDeficit(0);
        assertEquals(1.66, p0, 0.03, "P(0) = " + p0);
        // Monotone decreasing
        double prev = p0;
        for (double x = 0.05; x < 20; x += 0.05) {
            double p = Vortex.normalizedPressureDeficit(x);
            assertTrue(p <= prev + 1e-12);
            prev = p;
        }
        // Far field: bounded above by the untapered potential vortex, P = C²/(2x²) with C = NORM;
        // the taper into the parent circulation removes some of the outer pressure drop.
        double untapered = Vortex.NORM * Vortex.NORM / (2 * 9.0);
        double p3 = Vortex.normalizedPressureDeficit(3.0);
        assertTrue(p3 < untapered && p3 > 0.5 * untapered, "P(3) = " + p3);
        // Violent tornadoes: central deficits of order 100–200 hPa (in-situ probes have measured
        // ~100 hPa near, but not at, the centre of EF4 tornadoes).
        Vortex v = new Vortex().set(20, 100);
        double hPa = v.pressureDeficit(0) / 100.0;
        assertTrue(hPa > 90 && hPa < 220, "deficit " + hPa + " hPa");
    }

    @Test
    void inversePressureLookupRoundTrips() {
        for (double x = 0.1; x < 10; x += 0.37) {
            double d = Vortex.normalizedPressureDeficit(x);
            assertEquals(x, Vortex.radiusForPressureDeficit(d), 0.005);
        }
        assertEquals(0.0, Vortex.radiusForPressureDeficit(10.0));
    }

    @Test
    void rotationIsCyclonic() {
        Vortex v = new Vortex().set(10, 50);
        double[] w = new double[3];
        // East of the axis (+x): cyclonic (counter-clockwise seen from above) flow points north (−z).
        v.wind(10, 0, 20, w);
        assertTrue(w[2] < -20, "expected northward flow east of the axis, got " + w[2]);
        assertTrue(Math.abs(w[0]) < Math.abs(w[2]));
        // North of the axis (−z): flow points west (−x).
        v.wind(0, -10, 20, w);
        assertTrue(w[0] < -20);
    }

    @Test
    void surfaceInflowAndCoreUpdraft() {
        Vortex v = new Vortex().set(12, 60);
        double[] w = new double[3];
        v.wind(30, 0, 1, w);
        assertTrue(w[0] < -5, "near-surface flow must converge toward the axis, got vr=" + w[0]);
        v.wind(30, 0, 60, w);
        assertTrue(Math.abs(w[0]) < 2, "inflow should be confined to the surface layer");
        v.wind(2, 0, 40, w);
        assertTrue(w[1] > 30, "strong updraft in the core, got " + w[1]);
        v.wind(2, 0, 0, w);
        assertEquals(0.0, w[1], 1e-9, "no vertical wind through the ground");
    }

    @Test
    void condensationFunnelNarrowsTowardGround() {
        Vortex v = new Vortex().set(15, 80);
        v.cloudBaseHeight = 80;
        v.lclDepth = 0.6 * 80 * 80 / Vortex.G; // D0 = 0.6 — reaches the ground
        double prev = Double.MAX_VALUE;
        for (double z = 79; z >= 0; z -= 4) {
            double r = v.condensationRadius(z, 1e9);
            assertTrue(r <= prev + 1e-9, "funnel must not widen downward");
            assertTrue(r > 0, "funnel reaches the ground at z=" + z);
            prev = r;
        }
        assertEquals(0.0, v.funnelBottom());

        // A weak vortex in a dry environment only produces a funnel aloft.
        Vortex weak = new Vortex().set(8, 32);
        weak.cloudBaseHeight = 80;
        weak.lclDepth = 2.3 * 32 * 32 / Vortex.G;
        assertEquals(0.0, weak.condensationRadius(0, 1e9));
        double bottom = weak.funnelBottom();
        assertTrue(bottom > 10 && bottom < 60, "partial funnel bottom " + bottom);
        assertTrue(weak.condensationRadius(bottom + 5, 1e9) > 0);
    }

    @Test
    void damageRadiusGrowsWithIntensity() {
        Vortex ef1 = new Vortex().set(8, 42);
        Vortex ef4 = new Vortex().set(18, 80);
        double r1 = ef1.radiusAboveThreshold(35, 8, 10);
        double r4 = ef4.radiusAboveThreshold(35, 8, 10);
        assertTrue(r1 > 8 && r4 > r1 * 2.5, r1 + " vs " + r4);
        assertEquals(0.0, ef1.radiusAboveThreshold(80, 8, 10));
    }

    @Test
    void enhancedFujitaCategories() {
        assertEquals(null, EnhancedFujita.fromWindSpeed(20));
        assertEquals(EnhancedFujita.EF0, EnhancedFujita.fromWindSpeed(30));
        assertEquals(EnhancedFujita.EF3, EnhancedFujita.fromWindSpeed(EnhancedFujita.mphToMs(150)));
        assertEquals(EnhancedFujita.EF5, EnhancedFujita.fromWindSpeed(EnhancedFujita.mphToMs(210)));
    }
}
