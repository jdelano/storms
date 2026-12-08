package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class BlizzardTest {
    private static StormState matureBlizzard(StormLifecycle.Environment env) {
        StormState s = StormLifecycle.createBlizzard(1, 9, 0, 0, Math.PI / 8.0, env);
        s.phase = StormPhase.MATURE;
        s.phaseDuration = 1_000_000;
        s.intensity = 0.9;
        return s;
    }

    @Test
    void blizzardIsALowWideSnowstorm() {
        StormLifecycle.Environment env = StormLifecycleTest.flat(3);
        StormState s = StormLifecycle.createBlizzard(1, 9, 100, -50, 0.0, env);
        assertTrue(s.isBlizzard());
        assertTrue(s.radius >= 300, "wide: " + s.radius);
        double above = s.cloudBaseY - 64;
        assertTrue(above >= 25 && above <= 41, "low deck, " + above + " blocks up");
        assertEquals(StormPhase.DEVELOPING, s.phase);
    }

    @Test
    void snowFallsWidelyWithNoHail() {
        StormState s = matureBlizzard(StormLifecycleTest.flat(5));
        assertTrue(s.rainAt(s.x, s.z) > 0.5, "heavy snow at the centre: " + s.rainAt(s.x, s.z));
        int snowy = 0;
        int samples = 0;
        double[] p = new double[2];
        for (double f = -0.6; f <= 0.6; f += 0.1) {
            for (double l = -0.5; l <= 0.5; l += 0.1) {
                s.stormPoint(f * s.radius, l * s.radius, p);
                samples++;
                if (s.rainAt(p[0], p[1]) > 0.3) {
                    snowy++;
                }
                assertEquals(0.0, s.hailAt(p[0], p[1]));
            }
        }
        assertTrue(snowy > samples * 0.6, "snow covers most of the storm: " + snowy + "/" + samples);
        assertEquals(0.0, s.rainAt(s.x + 3 * s.radius, s.z));
    }

    @Test
    void windBlowsHardNearTheGround() {
        StormState s = matureBlizzard(StormLifecycleTest.flat(6));
        double[] wind = new double[3];
        s.stormWind(s.x, 66, s.z, wind);
        double speed = Math.hypot(wind[0], wind[2]);
        assertTrue(speed > 8 && speed < 25, "blizzard wind " + speed + " m/s");
        s.stormWind(s.x + 4 * s.radius, 66, s.z, wind);
        assertEquals(0.0, Math.hypot(wind[0], wind[2]), 1e-9, "calm far away");
    }

    @Test
    void neverSpawnsATornado() {
        StormLifecycle.Environment env = StormLifecycleTest.flat(7);
        StormState s = matureBlizzard(env);
        int[] ids = {10};
        for (int i = 0; i < 20 * 60 * 30; i++) {
            StormLifecycle.tick(s, env, () -> ids[0]++, e -> { });
            assertNull(s.tornado);
        }
    }

    @Test
    void driftsVaryButStayWithinASnowBlock() {
        int min = 8;
        int max = 0;
        for (int x = 0; x < 400; x += 7) {
            for (int z = 0; z < 400; z += 5) {
                int d = StormState.snowDriftLayers(42, x, z, 3, 1.0);
                assertTrue(d >= 1 && d <= 8, "depth " + d);
                min = Math.min(min, d);
                max = Math.max(max, d);
            }
        }
        assertTrue(max > min, "drifts are uneven: " + min + ".." + max);
        assertTrue(max <= 5, "about the configured depth: " + max);
        // Light snow at the storm's edge leaves only a dusting.
        assertEquals(1, StormState.snowDriftLayers(42, 10, 10, 3, 0.1));
        assertTrue(StormState.snowDriftLayers(42, 10, 10, 8, 1.0) <= 8);
    }

    @Test
    void radarSeesSnowAsAWeakerEcho() {
        StormState s = matureBlizzard(StormLifecycleTest.flat(8));
        Radar radar = new Radar();
        List<StormState> storms = List.of(s);
        double peak = Double.NEGATIVE_INFINITY;
        double[] p = new double[2];
        for (double f = -0.5; f <= 0.5; f += 0.05) {
            for (double l = -0.4; l <= 0.4; l += 0.05) {
                s.stormPoint(f * s.radius, l * s.radius, p);
                double dbz = radar.reflectivity(storms, p[0], p[1], 0, 0, 0);
                if (dbz >= Radar.MIN_DBZ) {
                    assertEquals(1.0, radar.snowShare(), 1e-9);
                }
                peak = Math.max(peak, dbz);
            }
        }
        assertTrue(peak >= 25 && peak < 42, "heaviest snow " + peak + " dBZ");
        assertTrue(Radar.snowColor(peak) != 0);
        assertTrue(Radar.snowColor(peak) != Radar.reflectivityColor(peak));
    }
}
