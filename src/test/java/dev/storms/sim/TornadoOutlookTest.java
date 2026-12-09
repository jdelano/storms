package dev.storms.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.storms.physics.EnhancedFujita;
import java.util.List;
import org.junit.jupiter.api.Test;

class TornadoOutlookTest {
    private static StormState supercell(int id, double x, double z, boolean tornadic) {
        StormState s = StormLifecycle.createStorm(id, id, x, z, 0.0, StormLifecycleTest.flat(id));
        s.tornadic = tornadic;
        return s;
    }

    @Test
    void tornadicSupercellPutsTheCountryAroundItUnderAWatch() {
        StormState s = supercell(1, 0, 0, true);
        assertEquals(TornadoOutlook.Alert.WATCH, TornadoOutlook.at(List.of(s), 1000, 0).alert());
        assertEquals(TornadoOutlook.Alert.NONE, TornadoOutlook.at(List.of(s), TornadoOutlook.WATCH_RADIUS + 50, 0).alert());
        s.phase = StormPhase.DISSIPATING;
        assertEquals(TornadoOutlook.Alert.NONE, TornadoOutlook.at(List.of(s), 100, 0).alert(), "a weakening storm makes no more tornadoes");
    }

    @Test
    void otherStormsBringNoWatch() {
        StormState s = supercell(2, 0, 0, false);
        assertEquals(TornadoOutlook.Alert.NONE, TornadoOutlook.at(List.of(s), 0, 0).alert());
        StormState rain = StormLifecycle.createRainstorm(3, 3, 0, 0, 0.0, StormLifecycleTest.flat(3));
        rain.tornadic = true;
        assertEquals(TornadoOutlook.Alert.NONE, TornadoOutlook.at(List.of(rain), 0, 0).alert());
    }

    @Test
    void aTornadoOnTheGroundBringsAWarningThatOutranksAWatch() {
        StormState watched = supercell(4, 0, 0, true);
        StormState other = supercell(5, 2000, 0, false);
        other.phase = StormPhase.MATURE;
        TornadoState t = StormLifecycle.spawnTornado(other, 9, EnhancedFujita.EF2, StormLifecycleTest.flat(5));
        t.x = 1500;
        t.z = 0;
        TornadoOutlook.Outlook o = TornadoOutlook.at(List.of(watched, other), 700, 0);
        assertEquals(TornadoOutlook.Alert.WARNING, o.alert());
        assertSame(other, o.storm());
        assertEquals(800.0, o.distance(), 1e-9);
        // Out of the warning's reach, the watch still holds.
        assertEquals(TornadoOutlook.Alert.WATCH, TornadoOutlook.at(List.of(watched, other), 500, 0).alert());
    }

    @Test
    void onlyTornadicSupercellsMakeTornadoesAndNearlyAllOfThemDo() {
        int tornadic = 0;
        int verified = 0;
        for (int seed = 0; seed < 200; seed++) {
            StormLifecycle.Environment env = StormLifecycleTest.flat(seed);
            StormState s = StormLifecycle.createStorm(1, seed, 0, 0, 0.0, env);
            int[] ids = {10};
            boolean[] formed = {false};
            int ticks = 0;
            while (ticks < 40_000 && StormLifecycle.tick(s, env, () -> ids[0]++,
                e -> formed[0] |= e.type() == StormLifecycle.EventType.TORNADO_FORMED)) {
                ticks++;
            }
            if (s.tornadic) {
                tornadic++;
                verified += formed[0] ? 1 : 0;
            } else {
                assertTrue(!formed[0], "a storm that isn't tornadic never makes a tornado");
            }
        }
        // The default chance is 0.75.
        assertTrue(tornadic > 120 && tornadic < 180, "tornadic storms: " + tornadic);
        assertTrue(verified >= tornadic * 0.9, verified + " of " + tornadic + " watches verified");
    }
}
