package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.entity.DebrisBlockEntity;
import dev.storms.physics.Aerodynamics;
import dev.storms.physics.Noise;
import dev.storms.registry.ModTags;
import dev.storms.weather.ChunkWeather;
import dev.storms.sim.StormState;
import dev.storms.sim.WindField;
import java.util.Collection;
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
 * and sucked out through any gap.
 */
public final class EntityWindPhysics {
    /** Below this wind speed (m/s) nothing is applied. */
    public static final double MIN_WIND = 6.0;
    public static final double FULL_WIND = 16.0;
    /** How far upwind a wall still shelters, in blocks. */
    private static final int SHELTER_REACH = 3;

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private static final class Scratch {
        final WindField field = new WindField();
        final double[] wind = new double[3];
        final double[] vel = new double[3];
        final double[] delta = new double[3];
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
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

    public static boolean canBeAffected(Entity e) {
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
            if (!StormsConfig.SERVER.affectPlayers.get() || player.getAbilities().flying || player.isFallFlying()) {
                return false;
            }
            if (player.getAbilities().instabuild && !StormsConfig.SERVER.affectCreativePlayers.get()) {
                return false;
            }
        } else if (!StormsConfig.SERVER.affectEntities.get()) {
            return false;
        }
        return true;
    }

    /**
     * Samples the wind at the entity and accelerates it.
     *
     * @return the influence applied (0 = none)
     */
    public static Applied apply(Entity e, Collection<StormState> storms, long gameTime) {
        if (storms.isEmpty() || !canBeAffected(e) || ChunkWeather.isShielded(e.level(), e.blockPosition())) {
            return null;
        }
        Aerodynamics.Integrator integrator = integratorFor(e);
        if (integrator == null) {
            return null;
        }
        Scratch s = SCRATCH.get();
        double cy = e.getY() + e.getBbHeight() * 0.5;
        s.field.sample(storms, e.getX(), cy, e.getZ(), s.wind);
        double speed = Math.sqrt(s.wind[0] * s.wind[0] + s.wind[1] * s.wind[1] + s.wind[2] * s.wind[2]);
        if (speed < MIN_WIND) {
            return null;
        }
        WindField.addTurbulence(e.getUUID().getLeastSignificantBits(), gameTime / 20.0, 0.24, s.wind);
        shelter(e, s.wind, s.pos);
        speed = Math.sqrt(s.wind[0] * s.wind[0] + s.wind[1] * s.wind[1] + s.wind[2] * s.wind[2]);
        if (speed < MIN_WIND) {
            return null;
        }
        double influence = Noise.smoothstep(MIN_WIND, FULL_WIND, speed);

        Vec3 v = e.getDeltaMovement();
        s.vel[0] = v.x;
        s.vel[1] = v.y;
        s.vel[2] = v.z;
        double[] w = s.wind;
        w[0] *= Aerodynamics.MS_TO_BT;
        w[1] *= Aerodynamics.MS_TO_BT;
        w[2] *= Aerodynamics.MS_TO_BT;
        if (e.isNoGravity()) {
            integrator = new Aerodynamics.Integrator(0.0, integrator.horizontalRetention(), integrator.verticalRetention());
        }
        Aerodynamics.step(BodyProperties.of(e), integrator, s.vel, w, !e.onGround(), influence, s.delta);
        s.vel[0] += s.delta[0];
        s.vel[1] += s.delta[1];
        s.vel[2] += s.delta[2];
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
