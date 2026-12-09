package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.sim.TornadoOutlook.Alert;
import dev.storms.sim.TornadoOutlook.Outlook;
import dev.storms.weather.LocalPrecipitation;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.CanContinueSleepingEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.level.SleepFinishedTimeEvent;

/**
 * Sleeping through storms. A player can sleep while a storm thunders overhead, by day as well as
 * by night, as in a world-wide thunderstorm, unless a tornado watch or warning is in effect where
 * they are: then they can't sleep at all, and one that goes out wakes them. The storms have blown
 * over by the time the sleepers wake.
 */
public final class StormSleep {
    private StormSleep() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(StormSleep::onCanSleep);
        bus.addListener(StormSleep::onCanContinueSleeping);
        bus.addListener(EventPriority.LOWEST, StormSleep::onSleepFinished);
    }

    private static void onCanSleep(CanPlayerSleepEvent event) {
        ServerPlayer player = event.getEntity();
        if (!(player.level() instanceof ServerLevel level) || !StormManager.supportsStorms(level)) {
            return;
        }
        Player.BedSleepingProblem problem = event.getProblem();
        boolean tooEarly = problem != null && tooEarly(level, event.getPos(), problem);
        if (problem != null && !tooEarly) {
            return;
        }
        Player.BedSleepingProblem alert = alertProblem(player);
        if (alert != null) {
            event.setProblem(alert);
        } else if (tooEarly && LocalPrecipitation.isStormyAt(level, player.blockPosition())) {
            // A storm thunders overhead: as in a world-wide thunderstorm, they can sleep by day,
            // if no monster is about (vanilla skipped that check once it was too early to sleep).
            event.setProblem(monsterNearby(level, player, event.getPos()) ? Player.BedSleepingProblem.NOT_SAFE : null);
        }
    }

    private static void onCanContinueSleeping(CanContinueSleepingEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)
            || !StormManager.supportsStorms(level)) {
            return;
        }
        Player.BedSleepingProblem alert = alertProblem(player);
        if (alert != null) {
            // Announce the watch or warning that woke them before telling them they can't sleep.
            TornadoAlerts.update(player);
            event.setContinueSleeping(false);
            player.sendOverlayMessage(alert.message());
            return;
        }
        if (!event.mayContinueSleeping() && inBed(level, player) && sleepsWhenDark(level, player.position())
            && LocalPrecipitation.isStormyAt(level, player.blockPosition())) {
            event.setContinueSleeping(true);
        }
    }

    /**
     * The night (or the stormy day) was slept through: the storms of the evening are long gone,
     * except the pinned ones, which stay until released.
     */
    private static void onSleepFinished(SleepFinishedTimeEvent event) {
        if (event.getLevel() instanceof ServerLevel level && StormManager.supportsStorms(level)) {
            StormManager manager = StormManager.existing(level);
            if (manager != null && !manager.storms().isEmpty()) {
                manager.clearUnpinned();
            }
        }
    }

    /** Why the player can't sleep for a tornado watch or warning where they are, or null. */
    private static Player.BedSleepingProblem alertProblem(ServerPlayer player) {
        if (!StormsConfig.SERVER.alertsPreventSleep.get()) {
            return null;
        }
        Outlook outlook = TornadoAlerts.outlook(player);
        if (outlook.alert() == Alert.NONE) {
            return null;
        }
        return new Player.BedSleepingProblem(Component.translatable(
            outlook.alert() == Alert.WARNING ? "storms.sleep.warning" : "storms.sleep.watch"));
    }

    /** Whether the problem is only that it is too light to sleep in a bed that sleeps when dark. */
    private static boolean tooEarly(ServerLevel level, BlockPos bed, Player.BedSleepingProblem problem) {
        BedRule rule = level.environmentAttributes().getValue(EnvironmentAttributes.BED_RULE, bed);
        return rule.canSleep() == BedRule.Rule.WHEN_DARK && !rule.canSleep(level) && problem.equals(rule.asProblem());
    }

    private static boolean sleepsWhenDark(ServerLevel level, Vec3 pos) {
        return level.environmentAttributes().getValue(EnvironmentAttributes.BED_RULE, pos).canSleep() == BedRule.Rule.WHEN_DARK;
    }

    private static boolean inBed(ServerLevel level, ServerPlayer player) {
        return player.getSleepingPos().map(pos -> level.getBlockState(pos).isBed(level, pos, player)).orElse(false);
    }

    /** Vanilla's check for monsters that keep a player awake. */
    private static boolean monsterNearby(ServerLevel level, ServerPlayer player, BlockPos bed) {
        if (player.isCreative()) {
            return false;
        }
        Vec3 c = Vec3.atBottomCenterOf(bed);
        AABB box = new AABB(c.x - 8.0, c.y - 5.0, c.z - 8.0, c.x + 8.0, c.y + 5.0, c.z + 8.0);
        return !level.getEntitiesOfClass(Monster.class, box, m -> m.isPreventingPlayerRest(level, player)).isEmpty();
    }
}
