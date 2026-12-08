package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class HurricaneTest {
    /** Flat land at y 64, with the sea everywhere or nowhere. */
    private static StormLifecycle.Environment world(long seed, boolean sea) {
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

            @Override
            public boolean overWater(double x, double z) {
                return sea;
            }
        };
    }

    private static StormState mature(long seed, double peakWind, double heading, StormLifecycle.Environment env) {
        StormState s = StormLifecycle.createHurricane(1, seed, 0, 0, heading, peakWind, env);
        s.phase = StormPhase.MATURE;
        s.phaseDuration = 1_000_000;
        s.intensity = 1.0;
        return s;
    }

    @Test
    void aHurricaneIsHugeSlowAndDoesNotMakeTornadoes() {
        StormLifecycle.Environment env = world(1, true);
        StormState s = StormLifecycle.createHurricane(1, 3, 0, 0, 1.0, 55.0, env);
        assertTrue(s.isHurricane());
        assertTrue(!s.kind.rotates());
        assertTrue(s.thundery());
        assertTrue(s.radius >= 700 && s.radius <= 950, "radius " + s.radius);
        assertTrue(s.speed() >= 5 && s.speed() <= 9, "speed " + s.speed());
        assertTrue(s.cloudBaseY >= 104 && s.cloudBaseY <= 116, "cloud base " + s.cloudBaseY);
        assertEquals(StormPhase.DEVELOPING, s.phase);
        int[] ids = {10};
        for (int i = 0; i < 20 * 60 * 10; i++) {
            StormLifecycle.tick(s, env, () -> ids[0]++, e -> { });
            assertNull(s.tornado);
            assertEquals(0.0, s.hailAt(s.x + 100, s.z));
        }
        assertEquals(StormPhase.MATURE, s.phase);
        assertEquals(3, s.category());
    }

    @Test
    void theEyeIsCalmAndClearAndTheEyewallIsWhereTheWindAndRainAre() {
        StormState s = mature(4, 60.0, Math.PI / 2.0, world(2, true));
        double wall = s.eyewallRadius();
        double[] wind = new double[3];
        assertEquals(0.0, s.rainAt(s.x, s.z), 1e-9, "no rain in the eye");
        assertEquals(0.0, s.coverageAt(s.x, s.z), 1e-9, "clear sky in the eye");
        s.stormWind(s.x + 0.3 * wall, 70, s.z, wind);
        double eyeWind = Math.hypot(wind[0], wind[2]);
        assertTrue(eyeWind < 0.25 * 60.0, "light wind in the eye: " + eyeWind);

        double strongest = 0;
        double whereStrongest = 0;
        for (double r = 2; r < s.radius * 1.2; r += 2) {
            double sum = 0;
            for (int a = 0; a < 16; a++) {
                double ang = a * Math.PI / 8.0;
                s.stormWind(s.x + Math.cos(ang) * r, 70, s.z + Math.sin(ang) * r, wind);
                sum += Math.hypot(wind[0], wind[2]);
            }
            double mean = sum / 16.0;
            if (mean > strongest) {
                strongest = mean;
                whereStrongest = r;
            }
        }
        assertTrue(whereStrongest > 0.8 * wall && whereStrongest < 1.3 * wall,
            "strongest " + whereStrongest + " blocks out, eyewall at " + wall);
        assertTrue(strongest > 0.85 * 60.0 && strongest < 1.3 * 60.0, "eyewall wind " + strongest);
        double eyewallRain = 0;
        for (int a = 0; a < 16; a++) {
            double ang = a * Math.PI / 8.0;
            eyewallRain += s.rainAt(s.x + Math.cos(ang) * wall * 1.05, s.z + Math.sin(ang) * wall * 1.05) / 16.0;
        }
        assertTrue(eyewallRain > 0.8, "torrential rain in the eyewall: " + eyewallRain);
        // Far out the wind is down to a breeze, and past the edge there is none.
        s.stormWind(s.x + 0.95 * s.radius, 70, s.z, wind);
        assertTrue(Math.hypot(wind[0], wind[2]) < 0.3 * 60.0);
        s.stormWind(s.x + 1.2 * s.radius, 70, s.z, wind);
        assertEquals(0.0, Math.hypot(wind[0], wind[2]), 1e-9);
    }

    @Test
    void theWindCirclesCounterClockwiseAndSpiralsIn() {
        StormState s = mature(5, 50.0, Math.PI / 2.0, world(3, true));
        double[] wind = new double[3];
        // East of the eye, counter-clockwise seen from above means blowing north (−z)...
        s.stormWind(s.x + s.eyewallRadius(), 70, s.z, wind);
        assertTrue(wind[2] < -30.0, "northward " + wind[2]);
        // ...and turned in toward the eye (−x).
        assertTrue(wind[0] < -5.0, "inward " + wind[0]);
        // North of the eye it blows west.
        s.stormWind(s.x, 70, s.z - s.eyewallRadius(), wind);
        assertTrue(wind[0] < -30.0, "westward " + wind[0]);
    }

    @Test
    void rainComesInBandsWithGapsBetweenThem() {
        StormState s = mature(6, 45.0, 0.0, world(4, true));
        double r = 0.5 * s.radius;
        double most = 0;
        double least = 1;
        for (int a = 0; a < 360; a += 2) {
            double ang = Math.toRadians(a);
            double rain = s.rainAt(s.x + Math.cos(ang) * r, s.z + Math.sin(ang) * r);
            most = Math.max(most, rain);
            least = Math.min(least, rain);
        }
        assertTrue(most > 0.6, "heavy rain in a band: " + most);
        assertTrue(least < 0.2, "a gap between bands: " + least);
        // The overcast near the centre covers the sky, the edge is ragged, past it is clear.
        assertTrue(s.coverageAt(s.x + 0.25 * s.radius, s.z) > 0.9);
        assertEquals(0.0, s.rainAt(s.x + 1.1 * s.radius, s.z), 1e-9);
    }

    @Test
    void categoriesFollowSaffirSimpson() {
        assertEquals(0, StormState.category(32.9));
        assertEquals(1, StormState.category(33.0));
        assertEquals(1, StormState.category(42.9));
        assertEquals(2, StormState.category(43.0));
        assertEquals(2, StormState.category(49.9));
        assertEquals(3, StormState.category(50.0));
        assertEquals(3, StormState.category(57.9));
        assertEquals(4, StormState.category(58.0));
        assertEquals(4, StormState.category(69.9));
        assertEquals(5, StormState.category(70.0));
        for (int c = 1; c <= 5; c++) {
            double[] w = StormState.categoryWinds(c);
            assertEquals(c, StormState.category(w[0]));
            assertEquals(c, StormState.category(w[1]));
        }
        assertEquals(1, StormLifecycle.rollCategory(0.0));
        assertEquals(2, StormLifecycle.rollCategory(0.3));
        assertEquals(3, StormLifecycle.rollCategory(0.6));
        assertEquals(4, StormLifecycle.rollCategory(0.8));
        assertEquals(5, StormLifecycle.rollCategory(0.99));
        // A mature hurricane at sea stays in the category it was made for.
        for (int c = 1; c <= 5; c++) {
            for (double u = 0; u < 1.0; u += 0.1) {
                double peak = StormLifecycle.peakWindFor(c, u);
                assertEquals(c, StormState.category(peak));
                assertEquals(c, StormState.category(peak * StormLifecycle.MATURE_HURRICANE_LOW));
            }
        }
    }

    @Test
    void itKeepsItsStrengthAtSeaAndRunsDownAshore() {
        StormLifecycle.Environment sea = world(7, true);
        StormState atSea = mature(8, 62.0, 0.0, sea);
        int[] ids = {10};
        for (int i = 0; i < 20 * 60 * 4; i++) {
            StormLifecycle.tick(atSea, sea, () -> ids[0]++, e -> { });
        }
        assertEquals(62.0, atSea.maxWind, 1e-9);
        assertEquals(4, atSea.category());

        StormLifecycle.Environment land = world(9, false);
        StormState ashore = mature(10, 62.0, 0.0, land);
        for (int i = 0; i < 20 * 60 * 4; i++) {
            StormLifecycle.tick(ashore, land, () -> ids[0]++, e -> { });
        }
        // About half its strength after four minutes over land.
        assertTrue(ashore.maxWind > 0.4 * 62.0 && ashore.maxWind < 0.6 * 62.0, "after four minutes " + ashore.maxWind);
        assertEquals(StormPhase.MATURE, ashore.phase);
        boolean alive = true;
        for (int i = 0; i < 20 * 60 * 4 && alive; i++) {
            alive = StormLifecycle.tick(ashore, land, () -> ids[0]++, e -> { });
        }
        assertTrue(ashore.maxWind < StormLifecycle.REMNANT_WIND, "remnant " + ashore.maxWind);
        assertTrue(!alive || ashore.phase == StormPhase.DISSIPATING, "breaking up: " + ashore.phase);
    }

    @Test
    void radarShowsTheEyeRingedByTheEyewall() {
        StormState s = mature(11, 65.0, 0.0, world(12, true));
        Radar radar = new Radar();
        List<StormState> storms = List.of(s);
        double eye = radar.reflectivity(storms, s.x, s.z, 0, 0, false, 0);
        assertTrue(eye < Radar.MIN_DBZ, "the eye is empty: " + eye);
        double wall = s.eyewallRadius();
        double weakest = Double.MAX_VALUE;
        for (int a = 0; a < 360; a += 10) {
            double ang = Math.toRadians(a);
            double dbz = radar.reflectivity(storms, s.x + Math.cos(ang) * wall * 1.05, s.z + Math.sin(ang) * wall * 1.05, 0, 0, false, 0);
            weakest = Math.min(weakest, dbz);
        }
        assertTrue(weakest > 42.0, "a solid ring of heavy rain round the eye: " + weakest);
    }
}
