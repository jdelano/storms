package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.entity.DebrisBlockEntity;
import dev.storms.physics.Aerodynamics;
import dev.storms.physics.FunnelRide;
import dev.storms.physics.Noise;
import dev.storms.registry.ModAttributes;
import dev.storms.registry.ModTags;
import dev.storms.weather.ChunkWeather;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoState;
import dev.storms.sim.WindField;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Applies storm winds to entities every tick, on whichever side simulates the entity's motion:
 * the server for mobs, items and falling blocks; each client for its own player; both sides for
 * items so that client-side prediction stays smooth.
 *
 * <p>Walls and roofs give shelter. A solid wall a few blocks upwind breaks the wind, and a roof
 * overhead keeps the updraft from lifting anyone into it, so a player sheltering indoors stays
 * put until the tornado tears the shelter away, instead of being dragged along against the walls
 * and sucked out through any gap. Away from the open sky the wind fades with the length of the
 * way in ({@link SkyExposure}), and underground, out of its reach, there is none.
 *
 * <p>In a tornado's core the updraft takes hold ({@link FunnelRide}): a body is carried up the
 * funnel, circling the axis, and thrown out sideways near the top, to sail clear before it falls.
 */
public final class EntityWindPhysics {
    /** Below this wind speed (m/s) nothing is applied. */
    public static final double MIN_WIND = 6.0;
    public static final double FULL_WIND = 16.0;
    /** How far upwind a wall still shelters, in blocks. */
    private static final int SHELTER_REACH = 3;
    /** How quickly a body in a tornado's core takes up the climb: fraction of the difference per tick. */
    private static final double RIDE_RESPONSE = 0.18;
    /** Ticks a body thrown out of the top of a funnel sails before the wind takes hold of it again. */
    private static final int SAIL_TICKS = 40;
    /** Air drag on a body sailing out of a funnel, per tick: far less than vanilla's on a mob. */
    private static final double SAIL_RETENTION = 0.985;

    /** Bodies thrown out of a funnel, and the game time until which they sail. Both sides use it. */
    private static final Map<Entity, Long> THROWN = Collections.synchronizedMap(new WeakHashMap<>());

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private static final class Scratch {
        final WindField field = new WindField();
        final double[] wind = new double[3];
        final double[] vel = new double[3];
        final double[] delta = new double[3];
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        final double[] axis = new double[2];
        final double[] ride = new double[3];
        /** Offset from the axis of the tornado whose core holds the entity, and how firmly. */
        double coreDx;
        double coreDz;
        double grip;
    }

    private EntityWindPhysics() {
    }

    /** Result of a wind application, for impact damage bookkeeping. */
    public record Applied(double influence, double windSpeed, Vec3 velocity) {
    }

    /** Integrator matching how the vanilla entity moves, or null if the wind should leave it alone. */
    public static Aerodynamics.Integrator integratorFor(Entity e) {
        if (e instanceof LivingEntity) {
            return Aerodynamics.Integrator.LIVING;
        }
        if (e instanceof ItemEntity || e instanceof FallingBlockEntity || e instanceof PrimedTnt) {
            return Aerodynamics.Integrator.ITEM;
        }
        if (e instanceof ExperienceOrb) {
            return new Aerodynamics.Integrator(0.03, 0.98, 0.98);
        }
        return null;
    }

    /**
     * Whether the wind can move this entity at all: not when it is out of the wind's reach by
     * its kind, the config or its game mode, nor when its wind resistance is 1.
     */
    public static boolean canBeAffected(Entity e) {
        return exposedToWind(e) && StormShelter.of(e, ModAttributes.WIND_RESISTANCE) < 1.0;
    }

    /** {@link #canBeAffected} without the wind resistance, so that {@link #apply} looks it up only once. */
    private static boolean exposedToWind(Entity e) {
        if (e.isRemoved() || e.isSpectator() || e.noPhysics || e.isPassenger() || e instanceof DebrisBlockEntity) {
            return false;
        }
        if (e.isInWater() || e.isInLava()) {
            return false;
        }
        if (e.getControllingPassenger() != null) {
            return false;
        }
        if (e.is(ModTags.WIND_IMMUNE)) {
            return false;
        }
        if (e instanceof Player player) {
            if (!StormsConfig.SERVER.affectPlayers.get() || player.isFallFlying() || !windCatches(player)) {
                return false;
            }
        } else if (!StormsConfig.SERVER.affectEntities.get()) {
            return false;
        }
        return true;
    }

    /**
     * Whether the wind (or a flood) can carry this player off, as far as their game mode and flying
     * go: a creative player only if the config says so, and never while flying; a player in
     * survival flying with a mod's creative-style flight only if the config says so.
     */
    public static boolean windCatches(Player player) {
        if (player.getAbilities().instabuild) {
            return StormsConfig.SERVER.affectCreativePlayers.get() && !player.getAbilities().flying;
        }
        return !player.getAbilities().flying || StormsConfig.SERVER.affectFlyingPlayers.get();
    }

    /**
     * Samples the wind at the entity and accelerates it.
     *
     * @return the influence applied (0 = none)
     */
    public static Applied apply(Entity e, Collection<StormState> storms, long gameTime) {
        if (storms.isEmpty() || !exposedToWind(e) || ChunkWeather.isShielded(e.level(), e.blockPosition())) {
            return null;
        }
        // How much of the wind's push gets through the entity's wind resistance.
        double hold = 1.0 - StormShelter.of(e, ModAttributes.WIND_RESISTANCE);
        if (hold <= 0.0) {
            return null;
        }
        Aerodynamics.Integrator integrator = integratorFor(e);
        if (integrator == null) {
            return null;
        }
        if (e.isNoGravity()) {
            integrator = new Aerodynamics.Integrator(0.0, integrator.horizontalRetention(), integrator.verticalRetention());
        }
        Long sailing = THROWN.get(e);
        if (sailing != null) {
            if (gameTime < sailing && !e.onGround()) {
                return sail(e, integrator);
            }
            THROWN.remove(e);
        }
        Scratch s = SCRATCH.get();
        double cy = e.getY() + e.getBbHeight() * 0.5;
        TornadoState core = coreHolding(e, storms, cy, s);
        double open = -1.0;
        if (core != null) {
            open = SkyExposure.of(e);
            s.grip *= open * hold;
            if (s.grip <= 0.0) {
                core = null;
            }
        }
        if (core != null && FunnelRide.atTop(cy - core.groundY, core.height()) && s.grip > 0.5) {
            return throwOut(e, core, integrator, gameTime, s);
        }
        s.field.sample(storms, e.getX(), cy, e.getZ(), s.wind);
        double speed = Math.sqrt(s.wind[0] * s.wind[0] + s.wind[1] * s.wind[1] + s.wind[2] * s.wind[2]);
        if (speed < MIN_WIND && core == null) {
            return null;
        }
        if (open < 0.0) {
            open = SkyExposure.of(e);
        }
        if (open <= 0.0) {
            // Underground or shut in: no path from the open sky lets the wind in.
            return null;
        }
        WindField.addTurbulence(e.getUUID().getLeastSignificantBits(), gameTime / 20.0, 0.24, s.wind);
        shelter(e, s.wind, s.pos);
        s.wind[0] *= open;
        s.wind[1] *= open;
        s.wind[2] *= open;
        speed = Math.sqrt(s.wind[0] * s.wind[0] + s.wind[1] * s.wind[1] + s.wind[2] * s.wind[2]);
        if (speed < MIN_WIND && core == null) {
            return null;
        }
        double influence = Noise.smoothstep(MIN_WIND, FULL_WIND, speed) * hold;

        Vec3 v = e.getDeltaMovement();
        s.vel[0] = v.x;
        s.vel[1] = v.y;
        s.vel[2] = v.z;
        double[] w = s.wind;
        w[0] *= Aerodynamics.MS_TO_BT;
        w[1] *= Aerodynamics.MS_TO_BT;
        w[2] *= Aerodynamics.MS_TO_BT;
        Aerodynamics.step(BodyProperties.of(e), integrator, s.vel, w, !e.onGround(), influence, s.delta);
        s.vel[0] += s.delta[0];
        s.vel[1] += s.delta[1];
        s.vel[2] += s.delta[2];
        if (core != null) {
            // In the core the climb up the funnel takes over from the plain drag of the wind.
            climb(e, core, integrator, v, s);
            influence = Math.max(influence, s.grip);
        }
        Aerodynamics.clampSpeed(s.vel);
        Vec3 nv = new Vec3(s.vel[0], s.vel[1], s.vel[2]);
        e.setDeltaMovement(nv);
        if (influence > 0.25 && !e.onGround()) {
            // Keep clients' copies of airborne mobs and items in step with the server.
            e.needsSync = true;
        }

        // Fall damage should reflect impact speed: a body lowered by an updraft lands gently, one
        // flung upward and released falls hard.
        if (influence > 0.3 && integrator.gravity() > 0) {
            if (nv.y > 0) {
                e.resetFallDistance();
            } else {
                e.fallDistance = Aerodynamics.equivalentFallDistance(-nv.y, integrator.gravity());
            }
        }
        return new Applied(influence, speed, nv);
    }

    /**
     * The tornado whose core holds the entity, or null. Sets {@code s.grip} and the entity's offset
     * from that tornado's axis. A roof overhead keeps the updraft from taking hold.
     */
    private static TornadoState coreHolding(Entity e, Collection<StormState> storms, double cy, Scratch s) {
        TornadoState best = null;
        s.grip = 0.0;
        for (StormState storm : storms) {
            TornadoState t = storm.tornado;
            if (t == null || cy < t.groundY - 2.0) {
                continue;
            }
            t.axisCenter(cy, s.axis);
            double dx = e.getX() - s.axis[0];
            double dz = e.getZ() - s.axis[1];
            double grip = FunnelRide.grip(t.vortex, Math.sqrt(dx * dx + dz * dz));
            if (grip > s.grip) {
                best = t;
                s.grip = grip;
                s.coreDx = dx;
                s.coreDz = dz;
            }
        }
        if (best != null && roofed(e.level(), e, e.getY() + Math.max(0.3, e.getBbHeight() - 0.2), s.pos)) {
            s.grip = 0.0;
            return null;
        }
        return best;
    }

    /**
     * Steers the velocity in {@code s.vel} (already pushed by the wind) toward the climb up the
     * funnel, as firmly as the core grips. {@code before} is the velocity before the wind.
     */
    private static void climb(Entity e, TornadoState t, Aerodynamics.Integrator integrator, Vec3 before, Scratch s) {
        FunnelRide.rideVelocity(t.vortex, s.coreDx, s.coreDz, s.ride);
        double tx = (s.ride[0] + t.vx) * Aerodynamics.MS_TO_BT;
        double ty = s.ride[1] * Aerodynamics.MS_TO_BT;
        double tz = (s.ride[2] + t.vz) * Aerodynamics.MS_TO_BT;
        double ux = before.x + (tx - before.x) * RIDE_RESPONSE;
        double uy = before.y + (ty - before.y) * RIDE_RESPONSE;
        double uz = before.z + (tz - before.z) * RIDE_RESPONSE;
        compensate(e, integrator, ux, uy, uz, s.ride);
        double g = s.grip;
        s.vel[0] += (s.ride[0] - s.vel[0]) * g;
        s.vel[1] += (s.ride[1] - s.vel[1]) * g;
        s.vel[2] += (s.ride[2] - s.vel[2]) * g;
    }

    /** Throws the entity out of the top of the funnel, to sail clear for a couple of seconds. */
    private static Applied throwOut(Entity e, TornadoState t, Aerodynamics.Integrator integrator, long gameTime, Scratch s) {
        FunnelRide.ejectVelocity(t.vortex, s.coreDx, s.coreDz, s.ride);
        double speed = Math.sqrt(s.ride[0] * s.ride[0] + s.ride[1] * s.ride[1] + s.ride[2] * s.ride[2]);
        compensate(e, integrator, (s.ride[0] + t.vx) * Aerodynamics.MS_TO_BT, s.ride[1] * Aerodynamics.MS_TO_BT,
            (s.ride[2] + t.vz) * Aerodynamics.MS_TO_BT, s.vel);
        Aerodynamics.clampSpeed(s.vel);
        Vec3 nv = new Vec3(s.vel[0], s.vel[1], s.vel[2]);
        e.setDeltaMovement(nv);
        e.needsSync = true;
        e.resetFallDistance();
        THROWN.put(e, gameTime + SAIL_TICKS);
        return new Applied(1.0, speed, nv);
    }

    /**
     * A body thrown out of a funnel sails on, slowed by the air far less than vanilla slows a
     * falling mob, so it lands well clear of the tornado.
     */
    private static Applied sail(Entity e, Aerodynamics.Integrator integrator) {
        Vec3 v = e.getDeltaMovement();
        double keep = SAIL_RETENTION / integrator.horizontalRetention();
        Vec3 nv = new Vec3(v.x * keep, v.y, v.z * keep);
        e.setDeltaMovement(nv);
        e.needsSync = true;
        return new Applied(1.0, nv.length() * Aerodynamics.BT_TO_MS, nv);
    }

    /**
     * The velocity (blocks/tick) to give an entity now so that, after vanilla applies gravity and
     * air drag this tick, it moves at {@code (ux, uy, uz)}: drag and gravity are paid in advance.
     */
    private static void compensate(Entity e, Aerodynamics.Integrator integrator, double ux, double uy, double uz, double[] out) {
        double h = e.onGround() ? 1.0 : integrator.horizontalRetention();
        out[0] = ux / h;
        out[1] = uy / integrator.verticalRetention() + integrator.gravity();
        out[2] = uz / h;
    }

    /**
     * Weakens the wind (m/s, in place) where walls and a roof shelter the entity. Looks upwind
     * from its feet and its head: a wall at both heights within {@link #SHELTER_REACH} blocks
     * breaks almost all of the wind, a low wall or a high one only part of it. Under a roof the
     * wind can't lift it, and indoors (a roof and a wall) hardly any wind gets in at all.
     */
    static void shelter(Entity e, double[] wind, BlockPos.MutableBlockPos pos) {
        Level level = e.level();
        double h = Math.hypot(wind[0], wind[2]);
        double feet = e.getY() + 0.3;
        double head = e.getY() + Math.max(0.3, e.getBbHeight() - 0.2);
        double lowWall = 0.0;
        double highWall = 0.0;
        if (h > 1e-6) {
            double ux = -wind[0] / h;
            double uz = -wind[2] / h;
            lowWall = wallUpwind(level, e.getX(), feet, e.getZ(), ux, uz, pos);
            highWall = wallUpwind(level, e.getX(), head, e.getZ(), ux, uz, pos);
        }
        boolean roof = roofed(level, e, head, pos);
        double horizontal = 1.0 - 0.85 * Math.min(lowWall, highWall) - 0.3 * Math.abs(lowWall - highWall);
        if (roof) {
            horizontal *= 1.0 - 0.6 * Math.max(lowWall, highWall);
            if (wind[1] > 0.0) {
                wind[1] = 0.0;
            }
        }
        wind[0] *= horizontal;
        wind[2] *= horizontal;
    }

    /** 0..1 how close the nearest solid block upwind is: 1 right beside, 0 beyond reach. */
    private static double wallUpwind(Level level, double x, double y, double z, double ux, double uz, BlockPos.MutableBlockPos pos) {
        for (int i = 1; i <= SHELTER_REACH; i++) {
            pos.set(x + ux * (i - 0.4), y, z + uz * (i - 0.4));
            if (solid(level, pos)) {
                return 1.0 - (i - 1.0) / SHELTER_REACH;
            }
        }
        return 0.0;
    }

    /** Whether something solid hangs over the entity within a few blocks of its head. */
    private static boolean roofed(Level level, Entity e, double head, BlockPos.MutableBlockPos pos) {
        int x = e.getBlockX();
        int z = e.getBlockZ();
        int from = (int) Math.floor(head) + 1;
        for (int y = from; y <= from + 4; y++) {
            pos.set(x, y, z);
            if (solid(level, pos)) {
                return true;
            }
        }
        return false;
    }

    private static boolean solid(Level level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        return !state.isAir() && !state.getCollisionShape(level, pos).isEmpty();
    }
}
