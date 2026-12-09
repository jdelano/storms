package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoOutlook;
import dev.storms.sim.TornadoOutlook.Alert;
import dev.storms.sim.TornadoOutlook.Outlook;
import dev.storms.sim.TornadoState;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Tells players in chat when a tornado watch or warning starts and ends where they are (see
 * {@link TornadoOutlook}). The alerts also decide whether a player can sleep through a storm.
 */
public final class TornadoAlerts {
    /** The alert each online player was last told of. Server thread only. */
    private static final Map<UUID, Alert> ISSUED = new HashMap<>();

    private TornadoAlerts() {
    }

    /** The watch or warning in effect where the player is. */
    public static Outlook outlook(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level) || !StormManager.supportsStorms(level)) {
            return Outlook.NONE;
        }
        StormManager manager = StormManager.existing(level);
        return manager == null ? Outlook.NONE : TornadoOutlook.at(manager.storms(), player.getX(), player.getZ());
    }

    /** Brings every player's alerts up to date. Called once a second. */
    public static void update(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            update(p);
        }
    }

    /** Brings the alerts of the players in one level up to date, such as when a tornado touches down. */
    public static void update(ServerLevel level) {
        for (ServerPlayer p : level.players()) {
            update(p);
        }
    }

    public static void forget(ServerPlayer player) {
        ISSUED.remove(player.getUUID());
    }

    /** Brings one player's alerts up to date: a watch or warning that has just gone out is announced at once. */
    public static void update(ServerPlayer player) {
        Outlook now = outlook(player);
        Alert before = ISSUED.getOrDefault(player.getUUID(), Alert.NONE);
        if (now.alert() == before) {
            return;
        }
        if (now.alert() == Alert.NONE) {
            ISSUED.remove(player.getUUID());
        } else {
            ISSUED.put(player.getUUID(), now.alert());
        }
        if (StormsConfig.SERVER.tornadoWarnings.get()) {
            player.sendSystemMessage(message(player, before, now));
        }
    }

    private static Component message(ServerPlayer player, Alert before, Outlook now) {
        StormState s = now.storm();
        if (now.alert() == Alert.WARNING && s != null && s.tornado != null) {
            TornadoState t = s.tornado;
            return Component.translatable("storms.warning.tornado",
                    Component.translatable("storms.warning.title").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                    (int) now.distance(), direction(t.x - player.getX(), t.z - player.getZ()), direction(s.vx, s.vz),
                    (int) Math.round(s.speed() * 3.6))
                .withStyle(ChatFormatting.GOLD);
        }
        if (now.alert() == Alert.WATCH && s != null) {
            if (before == Alert.WARNING) {
                return Component.translatable("storms.warning.ended_watch").withStyle(ChatFormatting.YELLOW);
            }
            return Component.translatable("storms.watch.issued",
                    Component.translatable("storms.watch.title").withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD),
                    (int) now.distance(), direction(s.x - player.getX(), s.z - player.getZ()), direction(s.vx, s.vz),
                    (int) Math.round(s.speed() * 3.6))
                .withStyle(ChatFormatting.GOLD);
        }
        return Component.translatable(before == Alert.WARNING ? "storms.warning.ended" : "storms.watch.ended")
            .withStyle(ChatFormatting.GREEN);
    }

    private static Component direction(double dx, double dz) {
        return Component.translatable("storms.compass." + StormManager.compass(dx, dz));
    }
}
