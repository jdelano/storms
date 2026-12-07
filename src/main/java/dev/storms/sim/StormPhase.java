package dev.storms.sim;

/** Life cycle of a supercell thunderstorm. */
public enum StormPhase {
    DEVELOPING,
    MATURE,
    DISSIPATING;

    public static StormPhase byId(int id) {
        StormPhase[] v = values();
        return v[Math.max(0, Math.min(v.length - 1, id))];
    }
}
