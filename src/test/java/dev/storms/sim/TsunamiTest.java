package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class TsunamiTest {
    @Test
    void biggerQuakesSendBiggerWaves() {
        assertEquals(0.0, Tsunami.heightFor(6.0));
        assertEquals(2.0, Tsunami.heightFor(7.0), 1e-9);
        assertEquals(20.0, Tsunami.heightFor(9.0), 1e-9);
        assertEquals(Tsunami.MAX_HEIGHT, Tsunami.heightFor(10.0), 1e-9);
        Tsunami t = new Tsunami(1, 1, 0, 0, 10.0);
        assertEquals(10.0, t.heightAt(100.0), 1e-9);
        assertEquals(10.0, t.heightAt(Tsunami.REFERENCE_DISTANCE), 1e-9);
        assertEquals(5.0, t.heightAt(4.0 * Tsunami.REFERENCE_DISTANCE), 1e-9);
        assertEquals(4.5, t.heightAt(100_000.0), 1e-9);
    }

    @Test
    void theSeaRisesWhenTheWaveArrivesHoldsAndDrainsAwayThenComesASecondWave() {
        Tsunami t = new Tsunami(1, 1, 0, 0, 8.0);
        double d = 300.0;
        int arrival = (int) Math.ceil(d / Tsunami.SPEED);
        t.age = arrival - 5;
        assertEquals(0.0, t.riseAt(d, 0), 1e-9, "not yet");
        t.age = arrival + (int) (20 * (t.riseSeconds() + 1.0));
        assertEquals(8.0, t.riseAt(d, 0), 1e-9, "full height");
        assertTrue(t.flowAt(d, 0) == 0.0, "slack at the top");
        t.age = arrival + 20;
        assertTrue(t.flowAt(d, 0) > 0.3, "rushing in: " + t.flowAt(d, 0));
        t.age = arrival + (int) (20 * (t.riseSeconds() + t.holdSeconds() + 0.5 * t.recedeSeconds()));
        assertTrue(t.riseAt(d, 0) > 0.5 && t.riseAt(d, 0) < 7.5);
        assertTrue(t.flowAt(d, 0) < -0.3, "pouring back out: " + t.flowAt(d, 0));
        t.age = arrival + (int) (20 * (t.secondWaveSeconds() - 2.0));
        assertEquals(0.0, t.riseAt(d, 0), 1e-9, "a lull before the second wave");
        t.age = arrival + (int) (20 * (t.secondWaveSeconds() + t.riseSeconds() + 1.0));
        assertEquals(8.0 * Tsunami.SECOND_WAVE, t.riseAt(d, 0), 1e-9, "a smaller second wave");
        assertTrue(!t.passed(d));
        t.age = arrival + t.passTicks() + 1;
        assertEquals(0.0, t.riseAt(d, 0), 1e-9);
        assertTrue(t.passed(d));
        // The front is where the wave has got to.
        assertEquals(t.age * Tsunami.SPEED, t.frontDistance(), 1e-9);
    }

    @Test
    void stormSurgeIsHighestWhereTheWindBlowsOnshore() {
        RandomGenerator random = new Random(3);
        StormLifecycle.Environment env = new StormLifecycle.Environment() {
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
                return StormLifecycle.Settings.defaults();
            }

            @Override
            public boolean overWater(double x, double z) {
                return true;
            }
        };
        // Heading north (−z) onto a coast with the sea to the south (+z).
        StormState s = StormLifecycle.createHurricane(1, 9, 0, 0, -Math.PI / 2.0, 72.0, env);
        s.phase = StormPhase.MATURE;
        s.intensity = 1.0;
        double wall = s.eyewallRadius();
        // East of the eye (its right-hand side) the wind blows north, onshore.
        double right = StormSurge.at(s, wall, 0, 0, 1);
        double left = StormSurge.at(s, -wall, 0, 0, 1);
        assertTrue(right > 5.0 && right < 9.0, "category 5 surge on the right: " + right);
        assertTrue(left < 0.5 * right, "offshore wind on the left: " + left);
        // The dome stays up across the eye.
        assertTrue(StormSurge.at(s, 0.3 * wall, 0, 0, 1) > 1.5);
        // Unknown coast: half way between.
        double unknown = StormSurge.at(s, wall, 0, 0, 0);
        assertTrue(unknown < right && unknown > left);
        assertEquals(0.0, StormSurge.at(s, 1.2 * s.radius, 0, 0, 1), 1e-9);

        StormState weak = StormLifecycle.createHurricane(2, 9, 0, 0, -Math.PI / 2.0, 36.0, env);
        weak.intensity = 1.0;
        double cat1 = StormSurge.at(weak, weak.eyewallRadius(), 0, 0, 1);
        assertTrue(cat1 > 1.0 && cat1 < 2.5, "category 1: " + cat1);

        StormState supercell = StormLifecycle.createStorm(3, 9, 0, 0, 0.0, env);
        assertEquals(0.0, StormSurge.at(supercell, 10, 0, 0, 1));
    }

    @Test
    void waterRunsInThenOutAndFasterWhenDeeper() {
        Tsunami t = new Tsunami(1, 7, 0, 0, 10.0);
        assertEquals(0.0, t.current(-1.0));
        assertEquals(-1, t.waveAt(-1.0));
        // Rushing in as it comes ashore, still running in while the sea holds high.
        assertEquals(1.0, t.current(1.0), 1e-9);
        double holding = t.current(t.riseSeconds() + 0.5 * t.holdSeconds());
        assertTrue(holding > 0.5 && holding < 1.0, "holding: " + holding);
        // Pouring back out as it drains.
        double draining = t.current(t.riseSeconds() + t.holdSeconds() + 0.5 * t.recedeSeconds());
        assertTrue(draining < -0.7, "draining: " + draining);
        // Then the second, smaller wave.
        assertEquals(0, t.waveAt(t.secondWaveSeconds() - 1.0));
        assertEquals(1, t.waveAt(t.secondWaveSeconds() + 1.0));
        double second = t.current(t.secondWaveSeconds() + 1.0);
        assertTrue(second > 0.5 && second < 1.0, "second wave: " + second);

        assertEquals(0.16, Tsunami.currentSpeed(1.0), 1e-9);
        assertTrue(Tsunami.currentSpeed(9.0) > 2.5 * Tsunami.currentSpeed(1.0));
        assertTrue(Tsunami.currentSpeed(100.0) <= 0.55);
    }

    @Test
    void deeperWaterBreaksStrongerBlocks() {
        // Failure wind speeds as the tornado damage gives them.
        double leaves = 30;
        double planks = 46;
        double logs = 54;
        double stoneBricks = 63 * Tsunami.MASONRY;
        assertEquals(0.0, Tsunami.failureChance(0.0, leaves, false));
        assertTrue(Tsunami.failureChance(1.0, leaves, false) >= 0.99);
        // A wooden wall stands in a block of water, gives way in three.
        assertEquals(0.0, Tsunami.failureChance(1.0, planks, false));
        assertTrue(Tsunami.failureChance(3.0, planks, false) > 0.8);
        // A tree trunk in about four.
        assertTrue(Tsunami.failureChance(3.0, logs, false) < 0.1);
        assertTrue(Tsunami.failureChance(4.5, logs, false) >= 0.99);
        // A lone stone wall in seven or eight; with something solid behind it, it holds in twelve.
        assertEquals(0.0, Tsunami.failureChance(5.0, stoneBricks, false));
        assertTrue(Tsunami.failureChance(8.5, stoneBricks, false) >= 0.99);
        assertEquals(0.0, Tsunami.failureChance(12.0, stoneBricks, true));
        // Always more likely the deeper it is.
        for (double d = 0.5; d < 12; d += 0.5) {
            assertTrue(Tsunami.failureChance(d + 0.5, planks, false) >= Tsunami.failureChance(d, planks, false));
        }
    }

    /** Near the coast it comes in as a straight wall: the same all along a line square across its way. */
    @Test
    void itComesInAsAStraightFront() {
        Tsunami t = new Tsunami(1, 7L, 0.0, 0.0, 20.0);
        double cx = 400.0;
        double cz = 0.0;
        for (int age = 0; age < 2400; age += 20) {
            t.age = age;
            double mid = t.farFieldFlat(cx, cz, cx, cz);
            for (double across = -140.0; across <= 140.0; across += 35.0) {
                org.junit.jupiter.api.Assertions.assertEquals(mid, t.farFieldFlat(cx, cz + across, cx, cz), 1e-9,
                    "at age " + age + ", " + across + " across");
            }
        }
        // And it reaches the far side of the stretch later, the way it travels.
        t.age = 0;
        int nearFirst = -1;
        int farFirst = -1;
        for (int age = 0; age < 2400 && (nearFirst < 0 || farFirst < 0); age++) {
            t.age = age;
            if (nearFirst < 0 && Math.abs(t.farFieldFlat(cx - 100.0, cz, cx, cz)) > 0.01) {
                nearFirst = age;
            }
            if (farFirst < 0 && Math.abs(t.farFieldFlat(cx + 100.0, cz, cx, cz)) > 0.01) {
                farFirst = age;
            }
        }
        org.junit.jupiter.api.Assertions.assertTrue(nearFirst >= 0 && farFirst > nearFirst, nearFirst + " then " + farFirst);
    }
}
