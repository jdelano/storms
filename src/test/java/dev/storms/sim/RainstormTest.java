package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RainstormTest {
    private static StormState matureRainstorm(long seed, StormLifecycle.Environment env) {
        StormState s = StormLifecycle.createRainstorm(1, seed, 0, 0, -Math.PI / 6.0, env);
        s.phase = StormPhase.MATURE;
        s.phaseDuration = 1_000_000;
        s.intensity = 0.9;
        return s;
    }

    @Test
    void aRainStormIsAWideLowDeckThatDoesNotRotate() {
        StormLifecycle.Environment env = StormLifecycleTest.flat(3);
        StormState s = StormLifecycle.createRainstorm(1, 9, 100, -50, 0.0, env);
        assertTrue(s.isRainstorm());
        assertTrue(!s.kind.rotates());
        assertTrue(s.radius >= 160 && s.radius <= 280, "radius " + s.radius);
        double above = s.cloudBaseY - 64;
        assertTrue(above >= 47 && above <= 63, "deck " + above + " blocks up");
        assertTrue(s.mesoAngularVelocity() < 0.01);
    }

    @Test
    void rainFallsInHeavierCellsWithNoHail() {
        StormState s = matureRainstorm(11, StormLifecycleTest.flat(5));
        double heaviest = 0;
        double lightest = 1;
        int wet = 0;
        int samples = 0;
        double[] p = new double[2];
        for (double f = -0.5; f <= 0.5; f += 0.05) {
            for (double l = -0.4; l <= 0.4; l += 0.05) {
                s.stormPoint(f * s.radius, l * s.radius, p);
                double rain = s.rainAt(p[0], p[1]);
                samples++;
                if (rain > 0.1) {
                    wet++;
                }
                if (Math.abs(f) < 0.3 && Math.abs(l) < 0.25) {
                    heaviest = Math.max(heaviest, rain);
                    lightest = Math.min(lightest, rain);
                }
                assertEquals(0.0, s.hailAt(p[0], p[1]));
            }
        }
        assertTrue(wet > samples * 0.6, "rain over most of the storm: " + wet + "/" + samples);
        assertTrue(heaviest > 0.7, "heavy cells: " + heaviest);
        assertTrue(lightest < heaviest - 0.3, "lighter rain between them: " + lightest + " vs " + heaviest);
        assertEquals(0.0, s.rainAt(s.x + 3 * s.radius, s.z));
    }

    @Test
    void gustsUnderTheRainButCalmOutside() {
        StormState s = matureRainstorm(12, StormLifecycleTest.flat(6));
        double[] wind = new double[3];
        double strongest = 0;
        double[] p = new double[2];
        for (double f = -0.4; f <= 0.4; f += 0.05) {
            s.stormPoint(f * s.radius, 0, p);
            s.stormWind(p[0], 66, p[1], wind);
            strongest = Math.max(strongest, Math.hypot(wind[0], wind[2]));
        }
        assertTrue(strongest > 6 && strongest < 15, "gust front " + strongest + " m/s");
        s.stormWind(s.x + 2 * s.radius, 66, s.z, wind);
        assertEquals(0.0, Math.hypot(wind[0], wind[2]), 1e-9);
    }

    @Test
    void neverMakesATornado() {
        StormLifecycle.Environment env = StormLifecycleTest.flat(7);
        StormState s = matureRainstorm(13, env);
        int[] ids = {10};
        for (int i = 0; i < 20 * 60 * 30; i++) {
            StormLifecycle.tick(s, env, () -> ids[0]++, e -> { });
            assertNull(s.tornado);
        }
    }

    @Test
    void mostButNotAllThunder() {
        int thundery = 0;
        java.util.Random r = new java.util.Random(1);
        StormState s = new StormState();
        s.kind = StormKind.RAINSTORM;
        for (int i = 0; i < 2000; i++) {
            s.seed = r.nextLong();
            if (s.thundery()) {
                thundery++;
            }
        }
        assertTrue(thundery > 1150 && thundery < 1500, "thundery: " + thundery + "/2000");
        s.kind = StormKind.SUPERCELL;
        assertTrue(s.thundery());
        s.kind = StormKind.BLIZZARD;
        assertTrue(!s.thundery());
    }

    @Test
    void radarShowsRainButNoHailCore() {
        StormState s = matureRainstorm(14, StormLifecycleTest.flat(8));
        Radar radar = new Radar();
        List<StormState> storms = List.of(s);
        double peak = Double.NEGATIVE_INFINITY;
        double[] p = new double[2];
        for (double f = -0.5; f <= 0.5; f += 0.04) {
            for (double l = -0.4; l <= 0.4; l += 0.04) {
                s.stormPoint(f * s.radius, l * s.radius, p);
                peak = Math.max(peak, radar.reflectivity(storms, p[0], p[1], 0, 0, 0));
            }
        }
        assertTrue(peak >= 35 && peak < 55, "heaviest rain " + peak + " dBZ");
    }

    @Test
    void savedAndLoadedByName() {
        for (StormKind k : StormKind.values()) {
            assertEquals(k, StormKind.byName(k.id()));
        }
        assertEquals(StormKind.SUPERCELL, StormKind.byName("nonsense"));
    }
}
