package dev.storms.sim;

/** Life cycle of a tornado. */
public enum TornadoStage {
    /** Vortex spinning up beneath the wall cloud; the condensation funnel lowers as pressure falls. */
    FORMING,
    /** Peak intensity; may become a multiple-vortex wedge if strong enough. */
    MATURE,
    /** Occlusion: the vortex weakens, narrows into a contorted rope and lifts. */
    ROPE_OUT;

    public static TornadoStage byId(int id) {
        TornadoStage[] v = values();
        return v[Math.max(0, Math.min(v.length - 1, id))];
    }
}
