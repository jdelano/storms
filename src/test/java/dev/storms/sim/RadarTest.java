package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.storms.physics.EnhancedFujita;
import java.util.List;
import org.junit.jupiter.api.Test;

class RadarTest {
    /** A mature supercell at the origin heading east, optionally with an EF4 tornado at its peak. */
    private static StormState supercell(boolean tornado) {
        StormLifecycle.Environment env = StormLifecycleTest.flat(11);
        StormState s = StormLifecycle.createStorm(1, 5, 0, 0, 0.0, env);
        s.phase = StormPhase.MATURE;
        s.phaseDuration = 1_000_000;
        s.intensity = 0.9;
        s.radius = 220;
        s.precipitation = 1.0;
        if (tornado) {
            TornadoState t = StormLifecycle.spawnTornado(s, 2, EnhancedFujita.EF4, env);
            t.x = s.x;
            t.z = s.z;
            t.stage = TornadoStage.MATURE;
            t.vMax = t.peakVMax;
            t.coreRadius = t.peakCoreRadius;
            t.syncVortex();
        }
        return s;
    }

    @Test
    void hailCoreIsTheStrongestEchoAndTheInflowNotchIsClear() {
        StormState s = supercell(false);
        List<StormState> storms = List.of(s);
        Radar radar = new Radar();
        double[] p = new double[2];
        s.stormPoint(48, 30, p);
        double hail = radar.reflectivity(storms, p[0], p[1], 0, 0, 0);
        s.stormPoint(95, 55, p);
        double rain = radar.reflectivity(storms, p[0], p[1], 0, 0, 0);
        s.stormPoint(35, -105, p);
        double notch = radar.reflectivity(storms, p[0], p[1], 0, 0, 0);
        assertTrue(hail >= 55, "hail core " + hail + " dBZ");
        assertTrue(rain >= 35, "forward-flank rain " + rain + " dBZ");
        assertTrue(notch < rain - 15, "inflow notch " + notch + " vs core " + rain);
        assertTrue(radar.reflectivity(storms, 3000, 3000, 0, 0, 0) < Radar.MIN_DBZ, "nothing far from any storm");
    }

    @Test
    void ordinaryRainShowsOnlyWhenItRains() {
        Radar radar = new Radar();
        int wet = 0;
        for (int i = 0; i < 100; i++) {
            double x = i * 97.0;
            double z = i * -61.0;
            assertTrue(radar.reflectivity(List.of(), x, z, 0, 0, 0) < Radar.MIN_DBZ);
            if (radar.reflectivity(List.of(), x, z, 1, 0, 0) >= Radar.MIN_DBZ) {
                wet++;
            }
        }
        assertTrue(wet > 40, "rain covers much of the map when it rains: " + wet + "%");
    }

    @Test
    void tornadoShowsAsAVelocityCoupletAndADebrisBall() {
        StormState s = supercell(true);
        TornadoState t = s.tornado;
        List<StormState> storms = List.of(s);
        Radar radar = new Radar();
        // The radar is due south; the tornado's sides, east and west of it, blow opposite ways.
        double rx = t.x;
        double rz = t.z + 400;
        double r = t.coreRadius;
        double east = radar.radialVelocity(storms, rx, rz, t.x + r, t.z);
        double west = radar.radialVelocity(storms, rx, rz, t.x - r, t.z);
        assertTrue(east * west < 0, "couplet: east " + east + ", west " + west);
        assertTrue(Math.abs(east - west) > 60, "strong shear across the tornado: " + Math.abs(east - west));
        // Counter-clockwise from above: the east side blows north, away from a radar to the south.
        assertTrue(east > 0, "east side recedes: " + east);
        assertTrue(radar.reflectivity(storms, t.x, t.z, 0, 0, 0) >= 60, "debris ball");
        assertSame(t, Radar.nearestTornado(storms, 100, 100));
        assertNull(Radar.nearestTornado(List.of(supercell(false)), 0, 0));
    }

    @Test
    void warningSignalRisesAsATornadoNears() {
        assertEquals(0, Radar.warningSignal(400, 320));
        assertEquals(1, Radar.warningSignal(319.9, 320));
        assertEquals(15, Radar.warningSignal(0, 320));
        int last = 0;
        for (double d = 320; d >= 0; d -= 10) {
            int signal = Radar.warningSignal(d, 320);
            assertTrue(signal >= last && signal >= 1 && signal <= 15);
            last = signal;
        }
    }

    @Test
    void closestApproachOfAPassingStorm() {
        StormState s = supercell(false);
        s.x = -1000;
        s.z = 300;
        s.vx = 10;
        s.vz = 0;
        double[] out = new double[2];
        Radar.closestApproach(s, 0, 0, out);
        assertEquals(100.0, out[0], 1e-9);
        assertEquals(300.0, out[1], 1e-9);
        s.vx = -10;
        Radar.closestApproach(s, 0, 0, out);
        assertEquals(0.0, out[0], 1e-9, "already moving away");
    }

    @Test
    void colourScalesStartAtTheirThresholds() {
        assertEquals(0, Radar.reflectivityColor(Radar.MIN_DBZ - 0.1));
        assertTrue(Radar.reflectivityColor(Radar.MIN_DBZ) != 0);
        assertEquals(Radar.reflectivityColor(80), Radar.reflectivityColor(Radar.reflectivityStep(Radar.reflectivitySteps() - 1)));
        assertTrue(Radar.velocityColor(-30) != Radar.velocityColor(30));
        assertEquals(Radar.velocityColor(-1), Radar.velocityColor(-2));
    }
}
