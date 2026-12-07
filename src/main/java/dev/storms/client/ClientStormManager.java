package dev.storms.client;

import dev.storms.network.StormSyncPayload;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoState;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Client copy of the storms in the player's dimension.
 *
 * <p>The server sends snapshots ten times a second. Between snapshots every storm and tornado is
 * extrapolated along its velocity, and each new snapshot is blended in over a few ticks, so the
 * funnel never visibly jumps.
 */
public final class ClientStormManager {
    private static final double DT = 0.05;
    private static final double BLEND = 0.25;
    private static final double SNAP_DISTANCE = 48.0;
    /**
     * Forget storms if the server goes silent for this long. It's only a safety net: the server
     * sends an empty list when its storms are gone and a full one on login, respawn and dimension
     * change, so this is long enough to ride out a badly lagging server.
     */
    private static final int TIMEOUT_TICKS = 600;

    private static final Map<Integer, StormState> TARGETS = new HashMap<>();
    private static final Map<Integer, StormState> DISPLAY = new HashMap<>();
    private static final List<StormState> VIEW = new ArrayList<>();
    private static final List<StormState> VIEW_RO = Collections.unmodifiableList(VIEW);
    private static int ticksSinceSync;
    private static long clientTicks;

    private ClientStormManager() {
    }

    /** Storms as currently displayed (smoothed, extrapolated). */
    public static Collection<StormState> storms() {
        return VIEW_RO;
    }

    public static StormState storm(int id) {
        return DISPLAY.get(id);
    }

    public static TornadoState tornado(int stormId, int tornadoId) {
        StormState s = DISPLAY.get(stormId);
        if (s == null || s.tornado == null || s.tornado.id != tornadoId) {
            return null;
        }
        return s.tornado;
    }

    public static long clientTicks() {
        return clientTicks;
    }

    public static void clear() {
        TARGETS.clear();
        DISPLAY.clear();
        VIEW.clear();
    }

    public static void onSync(StormSyncPayload payload) {
        ticksSinceSync = 0;
        Map<Integer, StormState> received = new HashMap<>();
        for (StormState s : payload.storms()) {
            received.put(s.id, s);
        }
        TARGETS.keySet().retainAll(received.keySet());
        DISPLAY.keySet().retainAll(received.keySet());
        for (StormState s : received.values()) {
            StormState target = TARGETS.get(s.id);
            if (target == null) {
                TARGETS.put(s.id, s.copy());
            } else {
                target.copyFrom(s);
            }
            StormState shown = DISPLAY.get(s.id);
            if (shown == null) {
                DISPLAY.put(s.id, s.copy());
            } else {
                blendFrom(shown, s);
            }
        }
        rebuildView();
    }

    /** Takes everything from the snapshot except positions, which are blended in during ticks. */
    private static void blendFrom(StormState shown, StormState s) {
        double x = shown.x;
        double z = shown.z;
        TornadoState oldT = shown.tornado;
        double tx = 0;
        double tz = 0;
        double topX = 0;
        double topZ = 0;
        double ground = 0;
        int tid = oldT == null ? -1 : oldT.id;
        if (oldT != null) {
            tx = oldT.x;
            tz = oldT.z;
            topX = oldT.topX;
            topZ = oldT.topZ;
            ground = oldT.groundY;
        }
        shown.copyFrom(s);
        if (Math.hypot(s.x - x, s.z - z) < SNAP_DISTANCE) {
            shown.x = x;
            shown.z = z;
        }
        TornadoState t = shown.tornado;
        if (t != null && t.id == tid && Math.hypot(t.x - tx, t.z - tz) < SNAP_DISTANCE) {
            t.x = tx;
            t.z = tz;
            t.topX = topX;
            t.topZ = topZ;
            t.groundY = ground;
            t.syncVortex();
        }
    }

    private static void rebuildView() {
        VIEW.clear();
        VIEW.addAll(DISPLAY.values());
        VIEW.sort((a, b) -> Integer.compare(a.id, b.id));
    }

    public static void tick() {
        clientTicks++;
        if (DISPLAY.isEmpty()) {
            return;
        }
        if (++ticksSinceSync > TIMEOUT_TICKS) {
            clear();
            return;
        }
        for (StormState target : TARGETS.values()) {
            advance(target);
        }
        for (StormState shown : DISPLAY.values()) {
            advance(shown);
            StormState target = TARGETS.get(shown.id);
            if (target == null) {
                continue;
            }
            shown.x += (target.x - shown.x) * BLEND;
            shown.z += (target.z - shown.z) * BLEND;
            TornadoState t = shown.tornado;
            TornadoState tt = target.tornado;
            if (t != null && tt != null && t.id == tt.id) {
                t.x += (tt.x - t.x) * BLEND;
                t.z += (tt.z - t.z) * BLEND;
                t.topX += (tt.topX - t.topX) * BLEND;
                t.topZ += (tt.topZ - t.topZ) * BLEND;
                t.groundY += (tt.groundY - t.groundY) * 0.15;
                t.syncVortex();
            }
        }
    }

    private static void advance(StormState s) {
        s.x += s.vx * DT;
        s.z += s.vz * DT;
        s.age++;
        TornadoState t = s.tornado;
        if (t != null) {
            t.x += t.vx * DT;
            t.z += t.vz * DT;
            t.topX += s.vx * DT;
            t.topZ += s.vz * DT;
            t.age++;
            t.stageTicks++;
            if (t.subVortices > 0) {
                double omega = 0.5 * t.vMax / Math.max(1.0, 0.8 * t.coreRadius);
                t.subVortexPhase = (t.subVortexPhase + omega * DT) % (Math.PI * 2.0);
            }
            t.syncVortex();
        }
    }
}
