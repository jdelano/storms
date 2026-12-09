package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.storms.physics.EnhancedFujita;
import java.util.EnumSet;
import java.util.Random;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class PinnedStormTest {
    /** Flat land at y 64, with the sea everywhere or nowhere. */
    private static StormLifecycle.Environment world(long seed, StormLifecycle.Settings settings, boolean sea) {
        Random random = new Random(seed);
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

    private static StormLifecycle.Settings settings(double speed, double tornadoChance, int maxEF) {
        StormLifecycle.Settings d = StormLifecycle.Settings.defaults();
        return new StormLifecycle.Settings(speed, d.lifetimeMultiplier(), d.sizeMultiplier(), tornadoChance, d.efWeights(), maxEF);
    }

    private static final int[] IDS = {1000};

    private static boolean tick(StormState s, StormLifecycle.Environment env) {
        return StormLifecycle.tick(s, env, () -> IDS[0]++, e -> { });
    }

    @Test
    void aPinnedSupercellNeverEndsOrStraysFarFromItsAnchor() {
        for (double speed : new double[]{1.0, 4.0}) {
            for (long seed = 1; seed <= 3; seed++) {
                StormLifecycle.Environment env = world(seed, settings(speed, 0.75, 5), false);
                StormState s = StormLifecycle.createStorm(1, seed * 31, 500, -300, 0.7 * seed, env);
                StormLifecycle.pin(s, 500, -300, 150, null, env);
                double furthest = 0;
                int inside = 0;
                for (int i = 0; i < 100_000; i++) {
                    assertTrue(tick(s, env), "ended at tick " + i);
                    assertTrue(s.phase != StormPhase.DISSIPATING, "dissipating at tick " + i);
                    double d = Math.hypot(s.x - 500, s.z + 300);
                    furthest = Math.max(furthest, d);
                    if (d <= 150) {
                        inside++;
                    }
                }
                assertTrue(furthest <= 182, "strayed " + furthest + " blocks (speed " + speed + ", seed " + seed + ")");
                // It wanders across the whole circle, and comes back inside whenever it strays.
                assertTrue(furthest > 140, "kept to " + furthest + " blocks");
                assertTrue(inside > 80_000, "inside for only " + inside + " ticks");
                assertEquals(StormPhase.MATURE, s.phase);
            }
        }
    }

    @Test
    void aStormPinnedWithRadiusZeroStaysOnItsAnchor() {
        StormLifecycle.Environment env = world(5, StormLifecycle.Settings.defaults(), false);
        StormState s = StormLifecycle.createStorm(1, 9, 40, 70, 1.2, env);
        StormLifecycle.pin(s, 40, 70, 0, null, env);
        for (int i = 0; i < 30_000; i++) {
            assertTrue(tick(s, env));
            assertEquals(40.0, s.x);
            assertEquals(70.0, s.z);
            assertEquals(0.0, s.speed());
        }
    }

    @Test
    void everyKindOfStormLastsWhilePinned() {
        StormLifecycle.Environment env = world(6, StormLifecycle.Settings.defaults(), false);
        StormState[] storms = {
            StormLifecycle.createBlizzard(1, 1, 0, 0, 0.3, env),
            StormLifecycle.createRainstorm(2, 2, 0, 0, 0.3, env),
            StormLifecycle.createSandstorm(3, 3, 0, 0, 0.3, env),
            StormLifecycle.createHurricane(4, 4, 0, 0, 0.3, StormLifecycle.peakWindFor(3, 0.5), env),
        };
        for (StormState s : storms) {
            StormLifecycle.pin(s, 0, 0, 300, EnhancedFujita.EF4, env);
            assertNull(s.lowestRating, s.kind + " took a tornado rating");
            for (int i = 0; i < 60_000; i++) {
                assertTrue(tick(s, env), s.kind + " ended at tick " + i);
                assertTrue(Math.hypot(s.x, s.z) <= 332, s.kind + " strayed to " + Math.hypot(s.x, s.z));
            }
            assertEquals(StormPhase.MATURE, s.phase, s.kind.toString());
            assertTrue(s.intensity > 0.5, s.kind + " intensity " + s.intensity);
        }
    }

    @Test
    void aPinnedCategoryFiveHurricaneKeepsItsStrengthOverLand() {
        StormLifecycle.Environment env = world(7, StormLifecycle.Settings.defaults(), false);
        StormState pinned = hurricane(env);
        StormLifecycle.pin(pinned, 0, 0, 200, null, env);
        for (int i = 0; i < 100_000; i++) {
            assertTrue(tick(pinned, env), "ended at tick " + i);
            assertEquals(5, pinned.category(), "category at tick " + i);
        }

        // Unpinned, it weakens over land as before, and breaks up.
        StormLifecycle.Environment env2 = world(7, StormLifecycle.Settings.defaults(), false);
        StormState free = hurricane(env2);
        boolean weakened = false;
        boolean ended = false;
        for (int i = 0; i < 100_000 && !ended; i++) {
            ended = !tick(free, env2);
            weakened |= free.category() < 5;
        }
        assertTrue(weakened);
        assertTrue(ended);
    }

    /** A category 5 hurricane at full strength, as /storms hurricane makes one. */
    private static StormState hurricane(StormLifecycle.Environment env) {
        StormState s = StormLifecycle.createHurricane(1, 11, 0, 0, 0.5, StormLifecycle.peakWindFor(5, 0.5), env);
        s.phaseTicks = s.phaseDuration;
        s.intensity = 1.0;
        return s;
    }

    @Test
    void aLowestRatingRaisesEveryRollButMaxEfStillCaps() {
        StormLifecycle.Environment env = world(8, StormLifecycle.Settings.defaults(), false);
        StormState s = StormLifecycle.createStorm(1, 1, 0, 0, 0, env);
        StormLifecycle.pin(s, 0, 0, 100, EnhancedFujita.EF4, env);
        EnumSet<EnhancedFujita> seen = EnumSet.noneOf(EnhancedFujita.class);
        for (int i = 0; i < 1000; i++) {
            seen.add(StormLifecycle.rollRating(s, env));
        }
        assertEquals(EnumSet.of(EnhancedFujita.EF4, EnhancedFujita.EF5), seen);

        StormLifecycle.Environment capped = world(8, settings(1.0, 0.75, 3), false);
        seen.clear();
        for (int i = 0; i < 1000; i++) {
            seen.add(StormLifecycle.rollRating(s, capped));
        }
        assertEquals(EnumSet.of(EnhancedFujita.EF3), seen);
    }

    @Test
    void aPinnedSupercellGivenALowestRatingMakesTornadoesOneAfterAnother() {
        StormLifecycle.Environment env = world(9, settings(1.0, 0.75, 5), false);
        StormState s = StormLifecycle.createStorm(1, 3, 0, 0, 0, env);
        StormLifecycle.pin(s, 0, 0, 150, EnhancedFujita.EF4, env);
        assertTrue(s.tornadic);
        assertTrue(s.tornadoCooldown >= 0 && s.tornadoCooldown <= 1200, "cooldown " + s.tornadoCooldown);
        assertFalse(TornadoOutlook.watched(s), "a pinned storm put out a watch");
        int tornadoes = 0;
        TornadoState last = null;
        for (int i = 0; i < 60_000; i++) {
            boolean waiting = s.phase == StormPhase.MATURE && s.tornado == null && s.tornadoCooldown <= 1;
            assertTrue(tick(s, env));
            if (waiting) {
                // It touches down the moment its cooldown runs out.
                assertNotNull(s.tornado, "no tornado at tick " + i);
            }
            if (s.tornado != null && s.tornado != last) {
                last = s.tornado;
                tornadoes++;
                assertTrue(last.peakRating().ordinal() >= EnhancedFujita.EF4.ordinal(), "rated " + last.peakRating());
            }
        }
        assertTrue(tornadoes >= 5, tornadoes + " tornadoes");

        // tornadoChance 0 still means no tornadoes at all.
        StormLifecycle.Environment none = world(9, settings(1.0, 0.0, 5), false);
        StormState calm = StormLifecycle.createStorm(2, 3, 0, 0, 0, none);
        StormLifecycle.pin(calm, 0, 0, 150, EnhancedFujita.EF4, none);
        for (int i = 0; i < 60_000; i++) {
            assertTrue(tick(calm, none));
            assertNull(calm.tornado);
        }
    }

    @Test
    void anUnpinnedStormCarriesOnAndDiesAway() {
        StormLifecycle.Environment env = world(10, StormLifecycle.Settings.defaults(), false);
        StormState s = StormLifecycle.createStorm(1, 4, 0, 0, 0, env);
        StormLifecycle.pin(s, 0, 0, 0, EnhancedFujita.EF4, env);
        for (int i = 0; i < 20_000; i++) {
            assertTrue(tick(s, env));
        }
        StormLifecycle.unpin(s);
        assertFalse(s.pinned);
        assertNull(s.lowestRating);
        assertEquals(StormPhase.MATURE, s.phase);
        boolean ended = false;
        for (int i = 0; i < 40_000 && !ended; i++) {
            ended = !tick(s, env);
        }
        assertTrue(ended, "it never died away");
    }

    @Test
    void anUnpinnedTornadicSupercellIsWatchedAgain() {
        StormLifecycle.Environment env = world(11, StormLifecycle.Settings.defaults(), false);
        StormState s = StormLifecycle.createStorm(1, 4, 0, 0, 0, env);
        s.tornadic = true;
        assertTrue(TornadoOutlook.watched(s));
        StormLifecycle.pin(s, 0, 0, 100, null, env);
        assertFalse(TornadoOutlook.watched(s));
        StormLifecycle.unpin(s);
        assertTrue(TornadoOutlook.watched(s));
    }
}
