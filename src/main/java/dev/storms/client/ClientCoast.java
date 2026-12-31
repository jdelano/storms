package dev.storms.client;

import dev.storms.sim.CoastWater;
import dev.storms.sim.Tsunami;
import dev.storms.world.Seabed;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.jspecify.annotations.Nullable;

/**
 * The stretch of coast around the player where a coming tsunami is worked out as water really
 * moves, for drawing it: the same as the server works out (see {@link CoastWater}), set up at the
 * same place over the same ground and run on the same ticks.
 */
public final class ClientCoast {
    private static @Nullable CoastWater coast;

    private ClientCoast() {
    }

    /** The water being worked out round the player, if a tsunami is coming ashore near them. */
    public static @Nullable CoastWater coast() {
        return coast;
    }

    /** Once a tick, after the tsunamis have moved on. */
    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        List<Tsunami> tsunamis = ClientQuakes.tsunamis();
        if (level == null || mc.player == null || tsunamis.isEmpty() || mc.isPaused()) {
            if (level == null || tsunamis.isEmpty()) {
                coast = null;
            }
            return;
        }
        double px = mc.player.getX();
        double pz = mc.player.getZ();
        if (coast == null || !coast.covers(px, pz)) {
            boolean coming = false;
            for (Tsunami t : tsunamis) {
                coming |= CoastWater.coming(t, px, pz);
            }
            coast = coming ? CoastWater.around(px, pz, level.getSeaLevel(), (x, z) -> Seabed.floor(level, x, z)) : null;
        }
        if (coast != null) {
            coast.tick(tsunamis);
            if (coast.done()) {
                coast = null;
            }
        }
    }

    public static void clear() {
        coast = null;
    }
}
