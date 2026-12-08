package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SandstormTest {
    private static StormState matureSandstorm(long seed, StormLifecycle.Environment env) {
        StormState s = StormLifecycle.createSandstorm(1, seed, 0, 0, 0.0, env);
        s.phase = StormPhase.MATURE;
        s.phaseDuration = 1_000_000;
        s.intensity = 0.95;
        return s;
    }

    @Test
    void aSandStormIsATallWideWallThatDoesNotRotate() {
        StormLifecycle.Environment env = StormLifecycleTest.flat(3);
        StormState s = StormLifecycle.createSandstorm(1, 9, 100, -50, 0.0, env);
        assertTrue(s.isSandstorm());
        assertTrue(!s.kind.rotates());
        assertTrue(!s.thundery());
        assertTrue(s.radius >= 240 && s.radius <= 350, "radius " + s.radius);
        double top = s.cloudBaseY - 64;
        assertTrue(top >= 54 && top <= 81, "wall " + top + " blocks high");
        double speed = s.speed();
        assertTrue(speed >= 9 && speed <= 15, "speed " + speed);
    }

    @Test
    void dustIsThickestJustBehindTheWallAndNothingFalls() {
        StormState s = matureSandstorm(11, StormLifecycleTest.flat(5));
        double[] p = new double[2];
        double front = s.dustFront(0);
        s.stormPoint(front + 30, 0, p);
        assertEquals(0.0, s.dustAt(p[0], p[1]), "clear air ahead of the wall");
        s.stormPoint(front - 25, 0, p);
        double wall = s.dustAt(p[0], p[1]);
        assertTrue(wall > 0.75, "thick at the wall: " + wall);
        assertTrue(s.coverageAt(p[0], p[1]) > 0.8);
        s.stormPoint(front - 1.4 * s.radius, 0, p);
        double back = s.dustAt(p[0], p[1]);
        assertTrue(back < wall * 0.5, "thinner far behind: " + back);
        // The wall bows forward: its ends trail behind its middle.
        assertTrue(s.dustFront(0.6 * s.radius) < front - 20);
        for (double f = -1.2; f <= 1.0; f += 0.1) {
            for (double l = -1.0; l <= 1.0; l += 0.1) {
                s.stormPoint(f * s.radius, l * s.radius, p);
                assertEquals(0.0, s.rainAt(p[0], p[1]));
                assertEquals(0.0, s.hailAt(p[0], p[1]));
            }
        }
    }

    @Test
    void calmAheadThenAGaleWhenTheWallArrives() {
        StormState s = matureSandstorm(12, StormLifecycleTest.flat(6));
        double[] wind = new double[3];
        double[] p = new double[2];
        double front = s.dustFront(0);
        s.stormPoint(front + 40, 0, p);
        s.stormWind(p[0], 66, p[1], wind);
        assertEquals(0.0, Math.hypot(wind[0], wind[2]), 1e-9, "calm before the wall");
        double strongest = 0;
        for (double behind = 0; behind < 150; behind += 5) {
            s.stormPoint(front - behind, 0, p);
            s.stormWind(p[0], 66, p[1], wind);
            strongest = Math.max(strongest, Math.hypot(wind[0], wind[2]));
            // It blows the way the storm is going (east).
            assertTrue(wind[0] >= 0 && Math.abs(wind[2]) < 1e-6);
        }
        assertTrue(strongest > 18 && strongest < 26, "gust front " + strongest + " m/s");
    }

    @Test
    void neverMakesATornadoOrLightning() {
        StormLifecycle.Environment env = StormLifecycleTest.flat(7);
        StormState s = matureSandstorm(13, env);
        int[] ids = {10};
        for (int i = 0; i < 20 * 60 * 20; i++) {
            StormLifecycle.tick(s, env, () -> ids[0]++, e -> { });
            assertNull(s.tornado);
        }
        assertTrue(!s.thundery());
    }

    @Test
    void radarShowsAWeakBrownWall() {
        StormState s = matureSandstorm(14, StormLifecycleTest.flat(8));
        Radar radar = new Radar();
        List<StormState> storms = List.of(s);
        double peak = Double.NEGATIVE_INFINITY;
        double[] p = new double[2];
        for (double f = -1.0; f <= 0.8; f += 0.03) {
            for (double l = -0.8; l <= 0.8; l += 0.05) {
                s.stormPoint(f * s.radius, l * s.radius, p);
                double dbz = radar.reflectivity(storms, p[0], p[1], 0, 0, false, 0);
                if (dbz >= Radar.MIN_DBZ) {
                    assertEquals(1.0, radar.dustShare(), 1e-9);
                    assertEquals(0.0, radar.snowShare(), 1e-9);
                }
                peak = Math.max(peak, dbz);
            }
        }
        assertTrue(peak >= 18 && peak < 30, "thickest dust " + peak + " dBZ");
        assertTrue(Radar.dustColor(peak) != 0);
        assertEquals(0, Radar.dustColor(5));
    }
}
