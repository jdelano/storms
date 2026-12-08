package dev.storms.server;

import dev.storms.StormsConfig;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * Keeps a tornado from littering the world with items. A tornado breaks hundreds of blocks a
 * minute, and each can drop something: the block itself, and the torches, flowers, crops and
 * doors that stood on it, which vanilla always drops. Thousands of loose items make a world lag.
 *
 * <p>While a tornado does damage (and while its debris lands), every item and experience orb
 * that appears is counted against a cap on the items tornadoes have dropped in the dimension that
 * are still lying around. Past the cap the drop is discarded: the storm blew it away. A tornado
 * travels fast, so the cap counts its whole trail, not just the items near it. The items that do
 * drop despawn after
 * {@link #LIFESPAN} ticks instead of the usual five minutes. What spills out of a container the
 * tornado destroys is never discarded.
 */
public final class TornadoDrops {
    /** Two minutes. */
    public static final int LIFESPAN = 20 * 120;
    /** Marks an item a tornado dropped, in its persistent data. */
    private static final String TAG = "storms_tornado_drop";
    /** Ticks between recounts of the items tornadoes have dropped. */
    private static final int RECOUNT_INTERVAL = 40;

    private static final Map<ServerLevel, int[]> LOOSE = new WeakHashMap<>();
    /** The level whose tornado is doing damage right now, or null. */
    private static ServerLevel scope;

    private TornadoDrops() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(TornadoDrops::onEntityJoin);
    }

    /** Runs {@code task}, counting every item it drops against the cap. */
    public static void during(ServerLevel level, Runnable task) {
        ServerLevel outer = scope;
        scope = level;
        try {
            task.run();
        } finally {
            scope = outer;
        }
    }

    /**
     * Runs {@code task} with no cap on what it drops: what spills out of a chest or a furnace the
     * tornado wrecks belongs to someone, and is never thrown away.
     */
    public static void exempt(Runnable task) {
        ServerLevel outer = scope;
        scope = null;
        try {
            task.run();
        } finally {
            scope = outer;
        }
    }

    /**
     * Counts the items tornadoes have dropped that are still lying around (picked up, merged and
     * despawned ones drop out), every couple of seconds while there are storms.
     */
    static void tick(ServerLevel level) {
        if (level.getGameTime() % RECOUNT_INTERVAL != 0) {
            return;
        }
        int count = level.getEntities(EntityType.ITEM, item -> item.getPersistentData().getBooleanOr(TAG, false)).size();
        LOOSE.computeIfAbsent(level, l -> new int[1])[0] = count;
    }

    /**
     * Whether a tornado may drop one more item now. Counts it if so. For drops made outside
     * {@link #during}.
     */
    public static boolean allowDrop(ServerLevel level) {
        int[] loose = LOOSE.computeIfAbsent(level, l -> new int[1]);
        if (loose[0] >= StormsConfig.SERVER.maxTornadoDrops.get()) {
            return false;
        }
        loose[0]++;
        return true;
    }

    private static void onEntityJoin(EntityJoinLevelEvent event) {
        if (scope == null || event.getLevel() != scope || event.loadedFromDisk()) {
            return;
        }
        Entity entity = event.getEntity();
        if (!(entity instanceof ItemEntity) && !(entity instanceof ExperienceOrb)) {
            return;
        }
        if (!allowDrop(scope)) {
            event.setCanceled(true);
            return;
        }
        if (entity instanceof ItemEntity item) {
            item.lifespan = Math.min(item.lifespan, LIFESPAN);
            item.getPersistentData().putBoolean(TAG, true);
        }
    }
}
