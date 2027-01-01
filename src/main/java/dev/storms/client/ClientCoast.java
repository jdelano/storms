package dev.storms.client;

import dev.storms.sim.CoastWater;
import dev.storms.sim.Tsunami;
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

    /** The game time the water started being worked out at: it runs one tick for each tick of the clock since. */
    private static long startTime;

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
        if (coast != null) {
            // Worked out a step for each tick of the game's clock, which the server keeps in step:
            // the same water as the server's, not running ahead of it when the server lags.
            coast.follow(tsunamis, hurricanes);
            int due = (int) Math.min(3L, level.getGameTime() - startTime - coast.water.ticks());
            for (int k = 0; k < due; k++) {
                coast.tick(tsunamis, hurricanes);
            }
            if (coast.done()) {
                coast = null;
            }
        }
    }

    /**
     * The ground under the player's coast water, from the server: all of it when the server sets
     * the water up round the player (or moves it on), the columns that changed since otherwise.
     */
    public static void onBed(dev.storms.network.CoastBedPayload p) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }
        if (p.full()) {
            int n = CoastWater.SIZE * CoastWater.SIZE;
            if (p.beds().length != n) {
                return;
            }
            float[] bed = new float[n];
            for (int k = 0; k < n; k++) {
                bed[k] = p.beds()[k];
            }
            coast = CoastWater.fromBed(p.originX(), p.originZ(), level.getSeaLevel(), bed, coast);
            startTime = level.getGameTime() - coast.water.ticks();
            return;
        }
        CoastWater c = coast;
        if (c == null || c.water.originX != p.originX() || c.water.originZ != p.originZ()) {
            return;
        }
        for (int k = 0; k < p.cells().length; k++) {
            int cell = p.cells()[k];
            if (cell >= 0 && cell < c.water.nx * c.water.nz) {
                c.water.setBed(cell % c.water.nx, cell / c.water.nx, p.beds()[k]);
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
