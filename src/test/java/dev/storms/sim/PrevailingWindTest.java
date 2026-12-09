package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PrevailingWindTest {
    private static double gap(double a, double b) {
        return Math.abs(Math.atan2(Math.sin(a - b), Math.cos(a - b)));
    }

    @Test
    void theWindHoldsThroughADayThenSwingsRoundSmoothly() {
        long seed = 1234L;
        for (long day = 0; day < 200; day++) {
            long start = day * PrevailingWind.PATTERN_TICKS;
            double morning = PrevailingWind.heading(seed, start);
            // Steady until the shift begins.
            assertEquals(morning, PrevailingWind.heading(seed, start + PrevailingWind.PATTERN_TICKS - PrevailingWind.SHIFT_TICKS), 1e-12);
            // Never a sudden jump, even across the change of pattern.
            double last = morning;
            for (long t = start; t <= start + PrevailingWind.PATTERN_TICKS; t += 20) {
                double now = PrevailingWind.heading(seed, t);
                assertTrue(gap(now, last) < 0.05, "jumped at tick " + t);
                last = now;
            }
            assertEquals(0.0, gap(PrevailingWind.heading(seed, start + PrevailingWind.PATTERN_TICKS),
                PrevailingWind.patternHeading(seed, day + 1)), 1e-9);
        }
    }

    @Test
    void mostDaysTheWindBlowsFromTheSouthWestOrWestAndRarelyFromTheEast() {
        int[] counts = new int[PrevailingWind.WEIGHTS.length];
        int days = 40_000;
        for (long day = 0; day < days; day++) {
            counts[PrevailingWind.patternDirection(99L, day)]++;
        }
        for (int i = 0; i < counts.length; i++) {
            assertEquals(PrevailingWind.WEIGHTS[i], counts[i] / (double) days, 0.01, "direction " + i);
        }
        // Storms from the south-west travel toward the north-east.
        double toNorthEast = -Math.PI / 4.0;
        int near = 0;
        for (long day = 0; day < days; day++) {
            if (gap(PrevailingWind.patternHeading(99L, day), toNorthEast) <= PrevailingWind.JITTER + 1e-9) {
                near++;
            }
        }
        assertEquals(0.32, near / (double) days, 0.01);
    }

    @Test
    void eachWorldHasItsOwnWeather() {
        int same = 0;
        for (long day = 0; day < 100; day++) {
            if (PrevailingWind.patternHeading(1L, day) == PrevailingWind.patternHeading(2L, day)) {
                same++;
            }
        }
        assertEquals(0, same);
        assertNotEquals(PrevailingWind.heading(1L, 0L), PrevailingWind.heading(2L, 0L));
        // And it's the same every time it's asked for.
        assertEquals(PrevailingWind.heading(7L, 123_456L), PrevailingWind.heading(7L, 123_456L));
    }

    @Test
    void negativeGameTimesDontBreakIt() {
        double h = PrevailingWind.heading(5L, -1L);
        assertTrue(Double.isFinite(h) && Math.abs(h) <= Math.PI);
    }
}
