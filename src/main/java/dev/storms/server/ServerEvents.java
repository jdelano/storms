package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.command.StormsCommand;
import dev.storms.registry.ModDamageTypes;
import dev.storms.sim.StormState;
import dev.storms.sim.WindField;
import java.util.Collection;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.block.CreateFluidSourceEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Game-bus event handlers for the server side of the simulation. */
public final class ServerEvents {
    /** Velocity each wind-driven mob had going into its tick, to detect slamming into walls. */
    private static final Map<Entity, Vec3> PRE_TICK_VELOCITY = new WeakHashMap<>();
    private static final double[] WIND = new double[3];
    private static final WindField FIELD = new WindField();

    private ServerEvents() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(ServerEvents::onLevelTick);
        bus.addListener(ServerEvents::onServerTick);
        bus.addListener(ServerEvents::onLogout);
        bus.addListener(ServerEvents::onEntityTickPre);
        bus.addListener(ServerEvents::onEntityTickPost);
        bus.addListener(ServerEvents::onLogin);
        bus.addListener(ServerEvents::onChangeDimension);
        bus.addListener(ServerEvents::onRespawn);
        bus.addListener(ServerEvents::onLevelUnload);
        bus.addListener(ServerEvents::onRegisterCommands);
        bus.addListener(ServerEvents::onChunkLoad);
        bus.addListener(ServerEvents::onCreateFluidSource);
    }

    private static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && StormManager.supportsStorms(level)) {
            StormManager.get(level).tick();
            QuakeManager.get(level).tick();
            FloodManager.get(level).tick();
            FireManager.get(level).tick();
            VolcanoManager.get(level).tick();
            HazardManager.get(level).tick();
        }
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 == 0) {
            TornadoAlerts.update(event.getServer());
        }
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            TornadoAlerts.forget(p);
        }
    }

    /** A chunk loading where an earthquake split the ground has the chasm cut into it. */
    private static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && StormManager.supportsStorms(level)) {
            QuakeManager.get(level).onChunkLoad(event.getChunk());
        }
    }

    /**
     * Flood water never makes new water sources: otherwise the water it spills over its edges
     * would turn into lakes that stay behind after it drains.
     */
    private static void onCreateFluidSource(CreateFluidSourceEvent event) {
        if (event.canConvert() && FloodManager.isFloodWater(event.getLevel(), event.getPos())) {
            event.setCanConvert(false);
        }
    }

    private static Collection<StormState> stormsFor(Entity entity) {
        if (!(entity.level() instanceof ServerLevel level) || !StormManager.supportsStorms(level)) {
            return java.util.List.of();
        }
        return StormManager.get(level).storms();
    }

    private static void onEntityTickPre(EntityTickEvent.Pre event) {
        Entity entity = event.getEntity();
        if (entity.level().isClientSide()) {
            return;
        }
        Collection<StormState> storms = stormsFor(entity);
        if (storms.isEmpty()) {
            return;
        }
        if (entity instanceof ServerPlayer player) {
            tickPlayer(player, storms);
            return;
        }
        EntityWindPhysics.Applied applied = EntityWindPhysics.apply(entity, storms, entity.level().getGameTime());
        if (applied != null && applied.influence() > 0.2 && entity instanceof LivingEntity && StormsConfig.SERVER.impactDamage.get()) {
            PRE_TICK_VELOCITY.put(entity, applied.velocity());
        }
    }

    private static void onEntityTickPost(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (entity.level().isClientSide()) {
            return;
        }
        Vec3 pre = PRE_TICK_VELOCITY.remove(entity);
        if (pre == null || !entity.horizontalCollision || !(entity instanceof LivingEntity living)) {
            return;
        }
        // Speed lost to the collision (beyond ordinary air drag), in m/s.
        double lost = (pre.horizontalDistance() * 0.91 - entity.getDeltaMovement().horizontalDistance()) * 20.0;
        if (lost > 12.0 && entity.level() instanceof ServerLevel level) {
            living.hurtServer(level, level.damageSources().source(ModDamageTypes.TORNADO), (float) ((lost - 12.0) * 0.5));
        }
    }

    /**
     * Players move on their own client, which applies the wind (see the client package). The
     * server keeps the anti-flying check from kicking players who are being carried by the wind,
     * and keeps fall damage consistent with the impact speed.
     */
    private static void tickPlayer(ServerPlayer player, Collection<StormState> storms) {
        if (!EntityWindPhysics.canBeAffected(player)) {
            return;
        }
        FIELD.sample(storms, player.getX(), player.getY() + 0.9, player.getZ(), WIND);
        double speed = Math.sqrt(WIND[0] * WIND[0] + WIND[1] * WIND[1] + WIND[2] * WIND[2]);
        if (speed < EntityWindPhysics.FULL_WIND || SkyExposure.of(player) < 0.3) {
            return;
        }
        player.connection.resetFlyingTicks();
        Vec3 moved = player.getKnownMovement();
        if (moved.y > 0) {
            player.resetFallDistance();
        } else {
            player.fallDistance = Math.min(player.fallDistance,
                dev.storms.physics.Aerodynamics.equivalentFallDistance(-moved.y, 0.08) + 1.0);
        }
    }

    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && p.level() instanceof ServerLevel level && StormManager.supportsStorms(level)) {
            StormManager.get(level).syncTo(p);
            QuakeManager.get(level).syncTo(p);
            FireManager.get(level).syncTo(p);
            VolcanoManager.get(level).syncTo(p);
            HazardManager.get(level).syncTo(p);
        }
    }

    private static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && p.level() instanceof ServerLevel level) {
            if (StormManager.supportsStorms(level)) {
                StormManager.get(level).syncTo(p);
                QuakeManager.get(level).syncTo(p);
                FireManager.get(level).syncTo(p);
                VolcanoManager.get(level).syncTo(p);
                HazardManager.get(level).syncTo(p);
            HazardManager.get(level).syncTo(p);
            VolcanoManager.get(level).syncTo(p);
            HazardManager.get(level).syncTo(p);
            } else {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, new dev.storms.network.FireSyncPayload(java.util.List.of()));
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, dev.storms.network.VolcanoSyncPayload.empty());
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, dev.storms.network.HazardSyncPayload.empty());
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, new dev.storms.network.StormSyncPayload(java.util.List.of()));
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,
                    new dev.storms.network.QuakeSyncPayload(java.util.List.of(), java.util.List.of()));
            }
        }
    }

    private static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && p.level() instanceof ServerLevel level && StormManager.supportsStorms(level)) {
            StormManager.get(level).syncTo(p);
            QuakeManager.get(level).syncTo(p);
            FireManager.get(level).syncTo(p);
            VolcanoManager.get(level).syncTo(p);
            HazardManager.get(level).syncTo(p);
        }
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            StormManager.forget(level);
            QuakeManager.forget(level);
            FloodManager.forget(level);
            FireManager.forget(level);
            VolcanoManager.forget(level);
            HazardManager.forget(level);
        }
    }

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        StormsCommand.register(event.getDispatcher());
    }
}
