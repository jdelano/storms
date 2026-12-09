package dev.storms.sim;

import org.jspecify.annotations.Nullable;

/**
 * Tornado watches and warnings, as a weather service issues them. A <b>watch</b> covers the
 * country around a supercell that will produce tornadoes, from the time it forms until it starts
 * to weaken; a <b>warning</b> covers the country near a tornado that is on the ground. A warning
 * takes precedence over a watch.
 */
public final class TornadoOutlook {
    /** How far from a tornadic supercell a watch reaches, in blocks. */
    public static final double WATCH_RADIUS = 1200.0;
    /** How far from a tornado on the ground a warning reaches, in blocks. */
    public static final double WARNING_RADIUS = 900.0;

    private TornadoOutlook() {
    }

    public enum Alert {
        NONE, WATCH, WARNING
    }

    /** The alert at a place and the storm it is for (null with no alert), and how far away its storm or tornado is. */
    public record Outlook(Alert alert, @Nullable StormState storm, double distance) {
        public static final Outlook NONE = new Outlook(Alert.NONE, null, 0.0);
    }

    /**
     * Whether the storm puts the country around it under a watch: a tornadic supercell that is not
     * yet weakening. A pinned storm never does; its tornadoes still raise warnings.
     */
    public static boolean watched(StormState s) {
        return s.kind.rotates() && s.tornadic && !s.pinned && s.phase != StormPhase.DISSIPATING;
    }

    /** The alert in effect at (x, z): the nearest tornado's warning, or else the nearest watched storm's watch. */
    public static Outlook at(Iterable<StormState> storms, double x, double z) {
        StormState warned = null;
        double warnDist = WARNING_RADIUS;
        StormState watched = null;
        double watchDist = WATCH_RADIUS;
        for (StormState s : storms) {
            TornadoState t = s.tornado;
            if (t != null) {
                double d = Math.hypot(t.x - x, t.z - z);
                if (d <= warnDist) {
                    warned = s;
                    warnDist = d;
                }
            }
            if (watched(s)) {
                double d = Math.hypot(s.x - x, s.z - z);
                if (d <= watchDist) {
                    watched = s;
                    watchDist = d;
                }
            }
        }
        if (warned != null) {
            return new Outlook(Alert.WARNING, warned, warnDist);
        }
        if (watched != null) {
            return new Outlook(Alert.WATCH, watched, watchDist);
        }
        return Outlook.NONE;
    }
}
