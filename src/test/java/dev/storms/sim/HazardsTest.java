package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Meteors, landslides, avalanches and sinkholes. */
class HazardsTest {
    @Test
    void biggerMeteorsMakeBiggerCratersLouderBangsAndStrongerQuakes() {
        double lastR = 0.0;
        double lastM = 0.0;
        double lastSound = 0.0;
        for (double d : new double[]{0.5, 1.0, 3.0, 6.0, 10.0, 16.0}) {
            Meteor m = new Meteor(1, 7L, d, 0, 64, 0, 0.3, Math.toRadians(35));
            assertTrue(m.craterRadius() > lastR);
            assertTrue(m.magnitude() >= lastM);
            assertTrue(m.soundRange() > lastSound);
            lastR = m.craterRadius();
            lastM = m.magnitude();
            lastSound = m.soundRange();
        }
        Meteor small = new Meteor(1, 7L, 1.0, 0, 64, 0, 0.3, 0.6);
        Meteor huge = new Meteor(1, 7L, 16.0, 0, 64, 0, 0.3, 0.6);
        assertEquals(3.0, small.magnitude(), 1e-9);
        assertTrue(huge.magnitude() > 6.5, "the biggest should split the ground: " + huge.magnitude());
        assertTrue(huge.craterRadius() > 50.0 && huge.craterRadius() < 70.0, "crater " + huge.craterRadius());
        assertEquals(0, small.fragments());
        assertTrue(huge.fragments() >= 4);
    }

    @Test
    void aMeteorComesInOnItsTrackAndStrikesOnTime() {
        Meteor m = new Meteor(1, 3L, 4.0, 100, 70, -50, 1.0, Math.toRadians(30));
        double[] start = m.position(0);
        double[] end = m.position(Meteor.FALL_TICKS);
        assertEquals(100, end[0], 1e-9);
        assertEquals(70, end[1], 1e-9);
        assertEquals(-50, end[2], 1e-9);
        assertTrue(start[1] > 500, "it starts high in the sky: " + start[1]);
        double d = Math.sqrt(Math.pow(start[0] - end[0], 2) + Math.pow(start[1] - end[1], 2) + Math.pow(start[2] - end[2], 2));
        assertEquals(Meteor.SPEED * Meteor.FALL_TICKS, d, 1e-6);
        assertFalse(m.impacted());
        m.age = Meteor.FALL_TICKS;
        assertTrue(m.impacted());
    }

    @Test
    void aCraterIsABowlWithARaisedRim() {
        Meteor m = new Meteor(1, 5L, 6.0, 0, 64, 0, 0, 0.5);
        assertEquals(-m.craterDepth(), m.profile(0.0, 0.0), 1e-9);
        double rim = Double.NEGATIVE_INFINITY;
        for (double r = 0.0; r < m.craterRadius() * 2.0; r += 0.5) {
            rim = Math.max(rim, m.profile(r, 1.0));
        }
        assertTrue(rim > 1.0, "rim " + rim);
        assertEquals(0.0, m.profile(m.craterRadius() * 2.0, 0.0), 1e-9);
    }

    /** A slope falling a block for every block east, from x = 0 to 60, then flat ground. */
    private static Slide.Terrain hill(double steepness) {
        return new Slide.Terrain() {
            @Override
            public double height(int x, int z) {
                return 100.0 - steepness * Math.max(0, Math.min(60, x));
            }

            @Override
            public boolean water(int x, int z) {
                return false;
            }
        };
    }

    @Test
    void anAvalancheRunsFurtherThanALandslide() {
        Slide snow = new Slide(1, 9L, Slide.Kind.AVALANCHE, 14.0);
        snow.trace(2.5, 0.5, hill(1.0));
        Slide rock = new Slide(2, 9L, Slide.Kind.LANDSLIDE, 10.0);
        rock.trace(2.5, 0.5, hill(1.0));
        double snowEnd = snow.xs[snow.count - 1];
        double rockEnd = rock.xs[rock.count - 1];
        assertTrue(snowEnd > 60.0 && rockEnd > 60.0, "both run off the slope: " + snowEnd + ", " + rockEnd);
        assertTrue(snowEnd > rockEnd + 10.0, "avalanche ran to " + snowEnd + ", landslide to " + rockEnd);
        float fastest = 0;
        for (int i = 0; i < snow.count; i++) {
            fastest = Math.max(fastest, snow.speeds[i]);
        }
        assertTrue(fastest > 1.5, "an avalanche on a 45° slope races: " + fastest + " blocks a tick");
        assertTrue(snow.eroding(5), "it tears snow away up on the slope");
        assertFalse(snow.eroding(snow.count - 3), "and lays it down at the bottom");
    }

    @Test
    void aSlideFrontMovesAndStops() {
        Slide s = new Slide(1, 9L, Slide.Kind.LANDSLIDE, 10.0);
        s.trace(2.5, 0.5, hill(1.0));
        for (int t = 0; t < 2000 && !s.done(); t++) {
            s.step(1);
        }
        assertFalse(s.moving());
        assertTrue(s.done());
    }

    @Test
    void aSinkholeWarnsThenCollapsesAndWidens() {
        Sinkhole h = new Sinkhole(1, 11L, 0, 0, 64, 10.0);
        assertEquals(Sinkhole.Phase.CRACKING, h.phase());
        assertEquals(0.0, h.edge(0.0), 1e-9);
        h.age = Sinkhole.CRACK_TICKS / 2;
        assertTrue(h.crackReach() > 3.0);
        h.age = Sinkhole.CRACK_TICKS + Sinkhole.COLLAPSE_TICKS;
        double collapsed = h.edge(0.5);
        assertTrue(collapsed > 5.0, "collapsed to " + collapsed);
        h.age += Sinkhole.CRUMBLE_TICKS;
        assertTrue(h.edge(0.5) > collapsed, "its edges crumble away");
        assertTrue(h.depthAt(0.0, 0.0) > 15.0, "deep: " + h.depthAt(0.0, 0.0));
        assertEquals(0.0, h.depthAt(h.radius * 2.0, 0.0), 1e-9);
        h.age += Sinkhole.SETTLE_TICKS + 1;
        assertTrue(h.done());
    }
}
