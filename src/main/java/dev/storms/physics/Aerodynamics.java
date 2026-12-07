package dev.storms.physics;

/**
 * Aerodynamic forcing of bodies by the wind, designed to cooperate with Minecraft's own
 * per-tick movement integration.
 *
 * <h2>Model</h2>
 * Quadratic drag relative to the moving air: {@code a = (ρ Cd A / 2m) |w − v| (w − v)}.
 * A body is described by its ballistic parameter {@code k = ρ Cd A / 2m} (1/m), separately for
 * horizontal flow (frontal area) and vertical flow (plan area, averaged for a tumbling body).
 * Its terminal velocity in still air is {@code sqrt(g / k)}.
 *
 * <h2>Minecraft scaling</h2>
 * Minecraft gravity is much stronger than Earth's: 0.08 blocks/tick² ≈ 32 m/s² for mobs. If real
 * drag were used unchanged, nothing short of a 150 m/s wind could lift a person. Every
 * acceleration in Minecraft is effectively sped up by {@code s = g_mc / g}, so the drag force is
 * multiplied by the same factor. The ratio of drag to weight then matches the real world, and a
 * body lifts off exactly when the updraft exceeds its real terminal velocity.
 *
 * <h2>Cooperating with vanilla drag</h2>
 * Vanilla multiplies an airborne entity's velocity by a fixed factor every tick (0.91
 * horizontally for mobs, 0.98 for items), which is a crude drag toward still air. Inside the
 * storm's wind field, an airborne body is pre-compensated for that factor (and for gravity's
 * place in vanilla's order of operations). Its motion is then governed purely by real
 * aerodynamic drag plus gravity, and its terminal velocity relative to the air equals the
 * real-world value.
 *
 * The implicit (unconditionally stable) update {@code Δv = rel · c / (1 + c)} with
 * {@code c = s k |rel|} never overshoots the wind speed, even for very light objects.
 */
public final class Aerodynamics {
    /** Seconds per game tick. */
    public static final double TICK = 0.05;
    /** Converts m/s to blocks/tick. */
    public static final double MS_TO_BT = TICK;
    /** Converts blocks/tick to m/s. */
    public static final double BT_TO_MS = 1.0 / TICK;
    /** Hard speed cap for wind-driven bodies, blocks/tick (= 100 m/s). */
    public static final double MAX_SPEED_BT = 5.0;

    private Aerodynamics() {
    }

    /**
     * Aerodynamic description of a body.
     *
     * @param mass        kg
     * @param frontalArea m², facing horizontal wind
     * @param planArea    m², facing vertical wind (averaged over tumbling)
     * @param dragCoeff   dimensionless drag coefficient (≈1.0–1.2 for bluff bodies)
     */
    public record Body(double mass, double frontalArea, double planArea, double dragCoeff) {
        public double kHorizontal() {
            return Vortex.AIR_DENSITY * dragCoeff * frontalArea / (2.0 * mass);
        }

        public double kVertical() {
            return Vortex.AIR_DENSITY * dragCoeff * planArea / (2.0 * mass);
        }

        /** Real-world terminal fall speed in still air, m/s. */
        public double terminalVelocity() {
            return Math.sqrt(Vortex.G / kVertical());
        }

        /** Wind speed (m/s) at which surface friction μ is overcome and the body starts sliding. */
        public double slideThreshold(double friction) {
            return Math.sqrt(friction * Vortex.G / kHorizontal());
        }

        public Body scaledArea(double factor) {
            return new Body(mass, frontalArea * factor, planArea * factor, dragCoeff);
        }
    }

    /** How the host game integrates the body after our forcing is applied. */
    public record Integrator(double gravity, double horizontalRetention, double verticalRetention) {
        /** Mobs and players in air: gravity 0.08, drag 0.91 / 0.98. */
        public static final Integrator LIVING = new Integrator(0.08, 0.91, 0.98);
        /** Items, falling blocks, TNT: gravity 0.04, drag 0.98. */
        public static final Integrator ITEM = new Integrator(0.04, 0.98, 0.98);
        /** Bodies whose motion is fully under our control (no vanilla drag). */
        public static final Integrator NONE_DRAG = new Integrator(0.05, 1.0, 1.0);

        /** Ratio of game gravity to Earth gravity, used to scale aerodynamic forces. */
        public double gravityScale() {
            return Noise.clamp(gravity * BT_TO_MS * BT_TO_MS / Vortex.G, 1.0, 5.0);
        }
    }

    /**
     * Velocity change (blocks/tick) to add to a body for one tick.
     *
     * @param body       aerodynamic properties
     * @param integrator how the game will integrate gravity/drag afterwards
     * @param vel        current velocity, blocks/tick {x,y,z}
     * @param wind       local wind, blocks/tick {x,y,z}
     * @param airborne   whether the body is off the ground (vanilla drag-frame shift applies)
     * @param influence  0..1 blend factor (fades the effect in at the edge of the wind field)
     * @param out        receives the velocity change {x,y,z}
     */
    public static void step(Body body, Integrator integrator, double[] vel, double[] wind, boolean airborne,
                            double influence, double[] out) {
        double s = integrator.gravityScale();
        double rx = wind[0] - vel[0];
        double ry = wind[1] - vel[1];
        double rz = wind[2] - vel[2];
        double q = Math.sqrt(rx * rx + ry * ry + rz * rz);

        double ch = s * body.kHorizontal() * q;
        double cv = s * body.kVertical() * q;
        double fh = ch / (1.0 + ch);
        double fv = cv / (1.0 + cv);
        double dx = rx * fh;
        double dy = ry * fv;
        double dz = rz * fh;

        if (airborne) {
            // Vanilla will compute v' = (v1 - g) * f. Pre-divide so that v' = v1 - g exactly.
            double h = integrator.horizontalRetention();
            double v = integrator.verticalRetention();
            if (h < 1.0) {
                dx += (vel[0] + dx) * (1.0 - h) / h;
                dz += (vel[2] + dz) * (1.0 - h) / h;
            }
            if (v < 1.0) {
                dy += (vel[1] + dy - integrator.gravity()) * (1.0 - v) / v;
            }
        }
        out[0] = dx * influence;
        out[1] = dy * influence;
        out[2] = dz * influence;
    }

    /** Clamps a velocity vector (blocks/tick) to {@link #MAX_SPEED_BT} in place. */
    public static void clampSpeed(double[] v) {
        double sq = v[0] * v[0] + v[1] * v[1] + v[2] * v[2];
        if (sq > MAX_SPEED_BT * MAX_SPEED_BT) {
            double f = MAX_SPEED_BT / Math.sqrt(sq);
            v[0] *= f;
            v[1] *= f;
            v[2] *= f;
        }
    }

    /**
     * Fall distance (blocks) equivalent to a descent speed under game gravity, so that fall damage
     * reflects the actual impact speed rather than the height an object was dragged down from.
     */
    public static double equivalentFallDistance(double descentSpeedBt, double gravityBt) {
        if (descentSpeedBt <= 0) {
            return 0.0;
        }
        return descentSpeedBt * descentSpeedBt / (2.0 * gravityBt);
    }
}
