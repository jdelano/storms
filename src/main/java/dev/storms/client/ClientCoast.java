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
    /** The next row of the grid whose ground is looked at again (walls knocked down let water through). */
    private static int refreshRow;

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
        List<dev.storms.sim.StormState> hurricanes = new java.util.ArrayList<>();
        for (dev.storms.sim.StormState s : ClientStormManager.storms()) {
            if (s.isHurricane()) {
                hurricanes.add(s);
            }
        }
        if (level == null || mc.player == null || tsunamis.isEmpty() && hurricanes.isEmpty() || mc.isPaused()) {
            if (level == null || tsunamis.isEmpty() && hurricanes.isEmpty()) {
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
            for (dev.storms.sim.StormState s : hurricanes) {
                coming |= CoastWater.surgeNear(s, px, pz);
            }
            coast = coming ? CoastWater.around(px, pz, level.getSeaLevel(), (x, z) -> Seabed.floor(level, x, z)) : null;
        }
        if (coast != null) {
            // Look over the ground again, a couple of rows a tick: what the water knocks down on
            // the server no longer holds it back here either.
            for (int r = 0; r < 2; r++) {
                int j = refreshRow++ % CoastWater.SIZE;
                for (int i = 0; i < CoastWater.SIZE; i++) {
                    int x = (int) Math.floor(coast.water.originX + (i + 0.5) * dev.storms.sim.ShallowWater.CELL);
                    int z = (int) Math.floor(coast.water.originZ + (j + 0.5) * dev.storms.sim.ShallowWater.CELL);
                    if (level.hasChunk(x >> 4, z >> 4)) {
                        // Only ever lower: a wall knocked down, a tree gone. A higher reading is
                        // debris or a misread, not ground the water should stand on.
                        float now = (float) Seabed.floor(level, x, z);
                        float was = coast.water.bed(i, j);
                        if (now < was - 0.5F && was - now < 16.0F) {
                            coast.water.setBed(i, j, now);
                        }
                    }
                }
            }
            coast.tick(tsunamis, hurricanes);
            if (coast.done()) {
                coast = null;
            }
        }
    }

    /** How far under the drawn water of a tsunami a point is, blocks, or 0 if it's not. */
    public static double underWater(double x, double y, double z) {
        CoastWater c = coast;
        if (c == null || !c.water.contains(x, z)) {
            return 0.0;
        }
        double s = c.water.surfaceAt(x, z);
        return Double.isNaN(s) || s <= y ? 0.0 : s - y;
    }

    public static void clear() {
        coast = null;
    }
}
