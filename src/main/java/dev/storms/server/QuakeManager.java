package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.network.QuakeSyncPayload;
import dev.storms.physics.Noise;
import dev.storms.registry.ModAttributes;
import dev.storms.registry.ModBlocks;
import dev.storms.registry.ModDamageTypes;
import dev.storms.registry.ModTags;
import dev.storms.sim.Earthquake;
import dev.storms.sim.ShallowWater;
import dev.storms.sim.Tsunami;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Earthquakes and tsunamis in one dimension: starts them (naturally, from commands and as
 * aftershocks), tears the ground open along a fault that breaks the surface, shakes weak parts of
 * buildings and cave roofs down around players, and sends a tsunami ashore when a big quake
 * strikes in or near the sea. The flooding itself is {@link FloodManager}'s.
 */
public final class QuakeManager {
    private static final Map<ServerLevel, QuakeManager> MANAGERS = new WeakHashMap<>();
    private static final int NATURAL_CHECK_INTERVAL = 600;
    /** Blocks dropping into a chasm, at most, at once. */
    private static final int MAX_FALLING = 300;
    /** Ticks a block dropping into a chasm is kept for: by then it has fallen out of sight. */
    private static final int FALLING_LIFETIME = 50;
    /** At most this many blocks shaken down falling at once. */
    private static final int MAX_SHAKEN = 200;
    private static final int SHAKEN_LIFETIME = 200;
    /** How deep the rupture cuts at once as it passes; the rest of the chasm opens after. */
    private static final int FRONT_DEPTH = 20;
    /** Blocks cut from one column at a time while a chasm deepens. */
    private static final int DEEPEN_STEP = 24;
    /** How far from a player shaking brings blocks down. */
    private static final int SHAKE_RADIUS = 48;
    /** Positions examined around each player per tick in the strongest shaking. */
    private static final int SHAKE_SAMPLES = 700;
    /** How far down from the top of a column shaking looks for something with nothing under it. */
    private static final int SURFACE_SEARCH = 12;
    /** Blocks shaken down per tick, at most. */
    private static final int MAX_COLLAPSES = 30;
    /** Positions examined around each player per tick for sand to settle, while it shakes hardest. */
    private static final int SAND_SAMPLES = 320;
    /** How wide the patches of shaken sand are, roughly, in blocks. */
    private static final double SHAKEN_SAND_PATCH = 10.0;

    private final ServerLevel level;
    private final QuakeSavedData data;
    /** Chasm columns still to be cut deeper. */
    private final ArrayDeque<Column> deepening = new ArrayDeque<>();
    /** Chunks that loaded along a finished fault, still to have the chasm cut into them. */
    private final LongArrayFIFOQueue pendingChunks = new LongArrayFIFOQueue();
    private final LongOpenHashSet pendingSet = new LongOpenHashSet();
    private final List<Falling> falling = new ArrayList<>();
    /** Blocks shaken down, still falling. */
    private final List<Falling> shaken = new ArrayList<>();
    private final double[] point = new double[2];
    private int lastSynced = -1;

    private QuakeManager(ServerLevel level) {
        this.level = level;
        this.data = level.getDataStorage().computeIfAbsent(QuakeSavedData.TYPE);
        for (QuakeSavedData.Fault f : data.faults) {
            f.footprint = footprint(f.quake);
        }
    }

    public static QuakeManager get(ServerLevel level) {
        return MANAGERS.computeIfAbsent(level, QuakeManager::new);
    }

    public static @Nullable QuakeManager existing(ServerLevel level) {
        return MANAGERS.get(level);
    }

    public static void forget(ServerLevel level) {
        MANAGERS.remove(level);
    }

    public List<Earthquake> quakes() {
        return data.quakes;
    }

    public List<Tsunami> tsunamis() {
        return data.tsunamis;
    }

    public ServerLevel level() {
        return level;
    }

    /** Stops every earthquake, aftershock and tsunami. A flood already ashore drains away. */
    /** Who each tsunami's front has knocked down, by tsunami and wave. */
    private final Map<Long, java.util.Set<java.util.UUID>> struckBy = new java.util.HashMap<>();

    public void clear() {
        data.quakes.clear();
        data.aftershocks.clear();
        data.tsunamis.clear();
        struckBy.clear();
        // A rupture still running stops where it is; finished chasms stay.
        data.faults.removeIf(f -> !f.complete());
        deepening.clear();
        data.setDirty();
        sync(true);
    }

    // ------------------------------------------------------------------------------------------
    // Starting earthquakes and tsunamis

    /**
     * Starts an earthquake with its epicentre at (x, z). Big ones near the sea send a tsunami
     * ashore, and from magnitude 5 aftershocks follow.
     */
    public Earthquake startEarthquake(double x, double z, double magnitude, double strike, boolean aftershock) {
        RandomSource random = level.getRandom();
        Earthquake q = new Earthquake(data.nextId(), random.nextLong(), x, z, magnitude, strike);
        data.quakes.add(q);
        StormsConfig.Server cfg = StormsConfig.SERVER;
        if (q.ruptures() && cfg.faultRupture.get()) {
            QuakeSavedData.Fault fault = new QuakeSavedData.Fault(q);
            fault.footprint = footprint(q);
            fault.opened = new LongOpenHashSet();
            data.faults.add(fault);
            while (data.faults.size() > QuakeSavedData.MAX_FAULTS) {
                data.faults.removeFirst();
            }
        } else {
            q.ruptureFront = 0.5 * q.faultLength();
        }
        reportFelt(q, aftershock);
        if (!aftershock && cfg.aftershocks.get() && q.magnitude >= 5.0) {
            scheduleAftershocks(q);
        }
        if (cfg.tsunamis.get() && q.magnitude >= cfg.tsunamiMinMagnitude.get()) {
            tryTsunami(q);
        }
        data.setDirty();
        sync(true);
        return q;
    }

    /**
     * Starts a tsunami at sea at (x, z), the given height where it comes ashore, and warns players
     * on the coast it is heading for.
     */
    public Tsunami startTsunami(double x, double z, double height) {
        Tsunami t = new Tsunami(data.nextId(), level.getRandom().nextLong(), x, z, height);
        data.tsunamis.add(t);
        warnTsunami(t);
        data.setDirty();
        sync(true);
        return t;
    }

    /** A tsunami if the quake struck under the sea or close enough to it to move the sea floor. */
    private void tryTsunami(Earthquake q) {
        StormManager storms = StormManager.get(level);
        double sx = q.x;
        double sz = q.z;
        if (!storms.isOpenSea(q.x, q.z)) {
            double bearing = storms.openSeaBearing(q.x, q.z);
            if (Double.isNaN(bearing)) {
                return;
            }
            // The fault runs on out under the sea: the wave starts a way out from the shore.
            double cs = Math.cos(bearing);
            double sn = Math.sin(bearing);
            double out = 600.0;
            for (double d = 16.0; d <= 600.0; d += 16.0) {
                if (storms.isOpenSea(q.x + cs * d, q.z + sn * d)) {
                    out = d;
                    break;
                }
            }
            sx += cs * (out + 250.0);
            sz += sn * (out + 250.0);
        }
        startTsunami(sx, sz, Tsunami.heightFor(q.magnitude));
    }

    private void scheduleAftershocks(Earthquake q) {
        RandomSource random = level.getRandom();
        int count = Math.min(6, 1 + (int) Math.floor((q.magnitude - 5.0) * 1.5));
        double largest = Earthquake.largestAftershock(q.magnitude);
        double half = 0.5 * q.faultLength();
        long now = level.getGameTime();
        for (int i = 0; i < count; i++) {
            double m = i == 0 ? largest - 0.3 * random.nextDouble()
                : Earthquake.rollMagnitude(random.nextDouble(), Math.max(2.5, q.magnitude - 3.0), largest, 1.0);
            // Most come soon after; the odd one minutes later (Omori's law, roughly).
            double delay = q.durationTicks() + 100 + 3600.0 * Math.pow(random.nextDouble(), 2.0);
            double along = (random.nextDouble() * 2.0 - 1.0) * Math.max(half, 8.0);
            q.tracePoint(along, (random.nextDouble() * 2.0 - 1.0) * 12.0, point);
            data.aftershocks.add(new QuakeSavedData.Aftershock(now + (long) delay, point[0], point[1], m,
                q.strike + (random.nextDouble() - 0.5) * 0.4));
        }
    }

    // ------------------------------------------------------------------------------------------
    // Ticking

    public void tick() {
        StormsConfig.Server cfg = StormsConfig.SERVER;
        long now = level.getGameTime();
        if (now % NATURAL_CHECK_INTERVAL == 0 && cfg.naturalEarthquakes.get()) {
            trySpawnNaturally();
        }
        if (!data.aftershocks.isEmpty()) {
            Iterator<QuakeSavedData.Aftershock> it = data.aftershocks.iterator();
            List<QuakeSavedData.Aftershock> due = new ArrayList<>();
            while (it.hasNext()) {
                QuakeSavedData.Aftershock a = it.next();
                if (a.due() <= now) {
                    due.add(a);
                    it.remove();
                }
            }
            for (QuakeSavedData.Aftershock a : due) {
                startEarthquake(a.x(), a.z(), a.magnitude(), a.strike(), true);
            }
        }

        int collapses = 0;
        Iterator<Earthquake> it = data.quakes.iterator();
        while (it.hasNext()) {
            Earthquake q = it.next();
            q.age++;
            QuakeSavedData.Fault fault = faultOf(q);
            if (fault != null && !fault.complete()) {
                rupture(q, fault);
            }
            if (cfg.earthquakeDamage.get()) {
                collapses += shakeDown(q, MAX_COLLAPSES - collapses);
            }
            settleSand(q);
            if ((q.age & 1) == 0) {
                jostle(q);
            }
            if (q.finished()) {
                it.remove();
                data.setDirty();
            }
        }
        if (now % 10 == 0) {
            checkSkipped();
        }
        deepen(cfg.quakeBlocksPerTick.get());
        carvePendingChunks();
        tickFalling();
        tickTsunamis();
        if (now % 100 == 0 && (!data.quakes.isEmpty() || !data.tsunamis.isEmpty())) {
            data.setDirty();
        }
        sync(false);
    }

    private void trySpawnNaturally() {
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) {
            return;
        }
        // dimensionFrequencies: how often natural earthquakes come to this dimension.
        double frequency = StormDimensions.frequency(level);
        if (frequency <= 0.0) {
            return;
        }
        RandomSource random = level.getRandom();
        StormsConfig.Server cfg = StormsConfig.SERVER;
        // earthquakeFrequency per player per day, checked every 30 seconds.
        double chance = cfg.earthquakeFrequency.get() * NATURAL_CHECK_INTERVAL / 24000.0 * players.size() * frequency;
        if (random.nextDouble() >= Math.min(1.0, chance)) {
            return;
        }
        ServerPlayer target = players.get(random.nextInt(players.size()));
        double max = cfg.maxNaturalMagnitude.get();
        double magnitude = Earthquake.rollMagnitude(random.nextDouble(), Math.min(3.0, max), max, 0.9);
        // Somewhere it will be felt.
        double reach = Earthquake.reach(magnitude, 3.0);
        double dist = Noise.clamp((0.15 + 0.55 * random.nextDouble()) * reach, 24.0, 1500.0);
        double ang = random.nextDouble() * Math.PI * 2.0;
        startEarthquake(target.getX() + Math.cos(ang) * dist, target.getZ() + Math.sin(ang) * dist, magnitude,
            random.nextDouble() * Math.PI, false);
    }

    private @Nullable QuakeSavedData.Fault faultOf(Earthquake q) {
        for (QuakeSavedData.Fault f : data.faults) {
            if (f.quake == q) {
                return f;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------
    // The rupture

    /** Unzips the fault a little further each way, opening the chasm under the front. */
    private void rupture(Earthquake q, QuakeSavedData.Fault fault) {
        double half = 0.5 * q.faultLength();
        double from = q.ruptureFront;
        double to = Math.min(half, from + Earthquake.RUPTURE_SPEED);
        double wide = q.maxHalfWidth();
        if (fault.opened == null) {
            fault.opened = new LongOpenHashSet();
            fault.resumed = true;
        }
        for (double along = from; along < to; along += 0.5) {
            for (int side = -1; side <= 1; side += 2) {
                if (side < 0 && along == 0.0) {
                    continue;
                }
                double s = side * along;
                for (double across = -wide; across <= wide; across += 0.5) {
                    q.tracePoint(s, across, point);
                    int x = (int) Math.floor(point[0]);
                    int z = (int) Math.floor(point[1]);
                    // A column in a chunk that isn't loaded is cut when it loads.
                    if (!LoadedChunks.has(level, x >> 4, z >> 4)) {
                        fault.skipped.add(ChunkPos.pack(x >> 4, z >> 4));
                        continue;
                    }
                    if (!fault.opened.add(BlockPos.asLong(x, 0, z))) {
                        continue;
                    }
                    double depth = q.chasmDepthAt(x + 0.5, z + 0.5);
                    if (depth > 0) {
                        openColumn(q, fault, x, z, depth, true);
                    }
                }
            }
        }
        q.ruptureFront = to;
        if (to >= half) {
            // Chunks that loaded after the front went by still need cutting.
            for (long chunk : fault.footprint) {
                if (LoadedChunks.has(level, ChunkPos.getX(chunk), ChunkPos.getZ(chunk))) {
                    queueChunk(chunk);
                }
            }
            data.setDirty();
        }
    }

    /**
     * Opens one column of a chasm: the top few blocks drop in as falling blocks (if a player
     * is near enough to see), the next {@link #FRONT_DEPTH} are cut at once, and the rest are
     * left for {@link #deepen}.
     */
    private void openColumn(Earthquake q, QuakeSavedData.Fault fault, int x, int z, double depth, boolean dramatic) {
        if (!LoadedChunks.has(level, x >> 4, z >> 4)) {
            return;
        }
        fault.carvedChunks.add(ChunkPos.pack(x >> 4, z >> 4));
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, top, z);
        if (top < level.getMinY() || !level.getBlockState(pos).getFluidState().isEmpty()) {
            // Sea, river or lake on top: leave it, and the water pours into the chasm beside it.
            return;
        }
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        int bottom = Math.max(level.getMinY(), ground - (int) Math.ceil(depth) + 1);
        boolean abyss = bottom <= level.getMinY();
        // Block updates only where the blocks beside it are loaded (see LoadedChunks).
        boolean safe = LoadedChunks.around(level, x, z);
        boolean edge = safe && isEdge(q, x, z);
        RandomSource random = level.getRandom();
        int drop = dramatic && safe && falling.size() < MAX_FALLING && nearPlayer(x, z, 96.0) ? 1 + random.nextInt(2) : 0;
        // As the rupture tears through, the top of the chasm opens at once; cut later, a few blocks,
        // and the rest bit by bit.
        int frontBottom = Math.max(bottom, top - (dramatic ? FRONT_DEPTH : 4));
        for (int y = top - drop; y >= frontBottom; y--) {
            pos.setY(y);
            cut(pos, edge || safe && y == bottom, abyss);
        }
        for (int y = top - drop + 1; y <= top; y++) {
            pos.setY(y);
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            if (state.hasBlockEntity() || state.getDestroySpeed(level, pos) < 0 || !state.getFluidState().isEmpty()
                || state.getCollisionShape(level, pos).isEmpty()) {
                cut(pos, safe, abyss);
                continue;
            }
            FallingBlockEntity block = FallingBlockEntity.fall(level, pos.immutable(), state);
            block.dropItem = false;
            block.disableDrop();
            falling.add(new Falling(block, level.getGameTime()));
        }
        if (frontBottom > bottom) {
            deepening.add(new Column(x, z, frontBottom - 1, bottom, edge, abyss, safe));
        }
    }

    /** Whether a chasm column has a neighbour outside the chasm: its walls get block updates. */
    private static boolean isEdge(Earthquake q, int x, int z) {
        return q.chasmDepthAt(x + 1.5, z + 0.5) <= 0 || q.chasmDepthAt(x - 0.5, z + 0.5) <= 0
            || q.chasmDepthAt(x + 0.5, z + 1.5) <= 0 || q.chasmDepthAt(x + 0.5, z - 0.5) <= 0;
    }

    /**
     * Removes one block of a chasm. Inside it, without neighbour updates (its neighbours are going
     * too); at its walls and floor with them, so sand slides in and water and lava pour in.
     * Bedrock goes only where the chasm has no bottom.
     */
    private void cut(BlockPos pos, boolean update, boolean abyss) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return;
        }
        if ((state.getDestroySpeed(level, pos) < 0 && !(abyss && state.is(Blocks.BEDROCK))) || state.is(ModTags.QUAKE_PROOF)) {
            return;
        }
        if (state.hasBlockEntity()) {
            if (update) {
                level.destroyBlock(pos, true);
                return;
            }
            Block.dropResources(state, level, pos, level.getBlockEntity(pos));
        }
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), update ? Block.UPDATE_ALL : Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    /** Cuts the chasms deeper, up to {@code budget} blocks this tick. */
    private void deepen(int budget) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (budget > 0 && !deepening.isEmpty()) {
            Column c = deepening.poll();
            if (!LoadedChunks.has(level, c.x >> 4, c.z >> 4)) {
                continue;
            }
            int stop = Math.max(c.bottom, c.next - DEEPEN_STEP + 1);
            for (int y = c.next; y >= stop; y--) {
                pos.set(c.x, y, c.z);
                cut(pos, c.edge || c.safe && y == c.bottom, c.abyss);
                budget--;
            }
            if (stop > c.bottom) {
                deepening.add(new Column(c.x, c.z, stop - 1, c.bottom, c.edge, c.abyss, c.safe));
            }
        }
    }

    private record Column(int x, int z, int next, int bottom, boolean edge, boolean abyss, boolean safe) {
    }

    private record Falling(FallingBlockEntity entity, long spawned) {
    }

    private void tickFalling() {
        long now = level.getGameTime();
        expire(falling, now, FALLING_LIFETIME);
        // Anything shaken down that's still falling after this long is falling into an abyss.
        expire(shaken, now, SHAKEN_LIFETIME);
    }

    private static void expire(List<Falling> list, long now, int lifetime) {
        list.removeIf(f -> {
            if (f.entity().isRemoved()) {
                return true;
            }
            if (now - f.spawned() > lifetime) {
                f.entity().discard();
                return true;
            }
            return false;
        });
    }

    /** The chunks a fault's chasm runs through. */
    private static LongOpenHashSet footprint(Earthquake q) {
        LongOpenHashSet chunks = new LongOpenHashSet();
        double half = 0.5 * q.faultLength();
        double wide = q.maxHalfWidth() + 1.0;
        double[] p = new double[2];
        for (double along = -half; along <= half; along += 4.0) {
            for (double across = -wide; across <= wide; across += 2.0) {
                q.tracePoint(along, across, p);
                chunks.add(ChunkPos.pack(((int) Math.floor(p[0])) >> 4, ((int) Math.floor(p[1])) >> 4));
            }
        }
        return chunks;
    }

    /**
     * A chunk has loaded: if a chasm runs through it where the rupture has already been, and it
     * isn't cut yet, cut it.
     */
    public void onChunkLoad(LevelChunk chunk) {
        if (data.faults.isEmpty()) {
            return;
        }
        long key = ChunkPos.pack(chunk.getPos().x(), chunk.getPos().z());
        for (QuakeSavedData.Fault f : data.faults) {
            if (f.footprint != null && f.footprint.contains(key)
                && (f.byColumn() || f.complete() && !f.carvedChunks.contains(key))) {
                queueChunk(key);
                return;
            }
        }
    }

    /** Chunks the rupture skipped that are loaded now: they're cut. */
    private void checkSkipped() {
        for (QuakeSavedData.Fault f : data.faults) {
            if (f.skipped.isEmpty()) {
                continue;
            }
            var it = f.skipped.iterator();
            while (it.hasNext()) {
                long chunk = it.nextLong();
                if (LoadedChunks.has(level, ChunkPos.getX(chunk), ChunkPos.getZ(chunk))) {
                    queueChunk(chunk);
                    it.remove();
                }
            }
        }
    }

    private void queueChunk(long chunk) {
        if (pendingSet.add(chunk)) {
            pendingChunks.enqueue(chunk);
        }
    }

    private void carvePendingChunks() {
        for (int n = 0; n < 1 && !pendingChunks.isEmpty() && deepening.size() < 20000; n++) {
            long key = pendingChunks.dequeueLong();
            pendingSet.remove(key);
            int cx = ChunkPos.getX(key);
            int cz = ChunkPos.getZ(key);
            if (!LoadedChunks.has(level, cx, cz)) {
                continue;
            }
            for (QuakeSavedData.Fault f : data.faults) {
                if (f.footprint == null || !f.footprint.contains(key)) {
                    continue;
                }
                // Column by column if we know which are cut; otherwise the whole chunk, once.
                boolean byColumn = f.byColumn();
                if (!byColumn && (!f.complete() || !f.carvedChunks.add(key))) {
                    continue;
                }
                Earthquake q = f.quake;
                for (int dx = 0; dx < 16; dx++) {
                    for (int dz = 0; dz < 16; dz++) {
                        int x = (cx << 4) + dx;
                        int z = (cz << 4) + dz;
                        double depth = q.chasmDepthAt(x + 0.5, z + 0.5);
                        if (depth <= 0) {
                            continue;
                        }
                        if (byColumn) {
                            // Ahead of the rupture: it opens these itself when it gets there.
                            if (Math.abs(q.alongOf(x + 0.5, z + 0.5)) > q.ruptureFront
                                || !f.opened.add(BlockPos.asLong(x, 0, z))) {
                                continue;
                            }
                        }
                        openColumn(q, f, x, z, depth, false);
                    }
                }
                data.setDirty();
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Shaking

    /**
     * Shakes down blocks around players in strong shaking: anything with nothing underneath it
     * that the shaking is strong enough to break loose (ceilings, roofs, bridges, overhangs and
     * cave roofs) falls, and windows break. Returns how many blocks came down.
     */
    private int shakeDown(Earthquake q, int allowed) {
        allowed = Math.min(allowed, MAX_SHAKEN - shaken.size());
        if (allowed <= 0) {
            return 0;
        }
        int done = 0;
        RandomSource random = level.getRandom();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (ServerPlayer player : level.players()) {
            double distance = q.distanceToFault(player.getX(), player.getZ());
            double intensity = Earthquake.intensity(q.magnitude, distance);
            double envelope = q.envelope(distance, q.age);
            if (intensity < 5.5 || envelope < 0.2) {
                continue;
            }
            // The shaking right now, in intensity: weaker while it builds and dies away.
            double now = intensity - 2.0 * (1.0 - envelope);
            int samples = (int) (SHAKE_SAMPLES * envelope * Noise.clamp((intensity - 5.5) / 3.0, 0.2, 1.0));
            for (int i = 0; i < samples && done < allowed; i++) {
                int x = (int) Math.floor(player.getX()) + random.nextInt(2 * SHAKE_RADIUS + 1) - SHAKE_RADIUS;
                int z = (int) Math.floor(player.getZ()) + random.nextInt(2 * SHAKE_RADIUS + 1) - SHAKE_RADIUS;
                if (!LoadedChunks.has(level, x >> 4, z >> 4)) {
                    continue;
                }
                if (random.nextInt(4) != 0) {
                    // Most of what can come down is near the surface: roofs, bridges, overhangs.
                    // The first block down from the top with nothing under it.
                    int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                    for (int d = 0; d < SURFACE_SEARCH; d++) {
                        pos.set(x, top - d - 1, z);
                        BlockState under = level.getBlockState(pos);
                        if (under.isAir() || under.canBeReplaced()) {
                            pos.setY(top - d);
                            if (shakeLoose(pos, now, random)) {
                                done++;
                            }
                            break;
                        }
                    }
                } else {
                    // Under the player: cave and mine roofs.
                    pos.set(x, (int) Math.floor(player.getY()) + random.nextInt(33) - 16, z);
                    if (shakeLoose(pos, now, random)) {
                        done++;
                    }
                }
            }
        }
        return done;
    }

    /**
     * Settles sand around players wherever they feel the shaking. In patches, a share of the
     * columns of sand and red sand ({@link Earthquake#settledSandShare}) turns to shaken sand: the
     * top block where the shaking is light, down to three blocks where it's strong. Whether a
     * column settles is decided once for each earthquake, so looking at it again changes nothing,
     * and each earthquake settles more.
     */
    private void settleSand(Earthquake q) {
        RandomSource random = level.getRandom();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (ServerPlayer player : level.players()) {
            double distance = q.distanceToFault(player.getX(), player.getZ());
            double envelope = q.envelope(distance, q.age);
            if (envelope < 0.2 || Earthquake.intensity(q.magnitude, Math.max(0.0, distance - SHAKE_RADIUS)) < Earthquake.FELT_INTENSITY) {
                continue;
            }
            int samples = (int) (SAND_SAMPLES * envelope);
            int px = (int) Math.floor(player.getX());
            int pz = (int) Math.floor(player.getZ());
            for (int i = 0; i < samples; i++) {
                int x = px + random.nextInt(2 * SHAKE_RADIUS + 1) - SHAKE_RADIUS;
                int z = pz + random.nextInt(2 * SHAKE_RADIUS + 1) - SHAKE_RADIUS;
                double intensity = Earthquake.intensity(q.magnitude, q.distanceToFault(x + 0.5, z + 0.5));
                double share = Earthquake.settledSandShare(intensity);
                double roll = 0.5 + 0.5 * Noise.hash(q.seed ^ 0x53414E44L, ((long) x << 32) ^ (z & 0xFFFFFFFFL));
                // Looser ground, in patches, settles more: up to about twice the share.
                if (share <= 0.0 || roll >= 1.0 - Math.pow(1.0 - share, 2.0) || !LoadedChunks.has(level, x >> 4, z >> 4)) {
                    continue;
                }
                double loose = Noise.clamp(1.0 + 1.6 * Noise.fractal2(q.seed ^ 0x5A4D5A4DL, x / SHAKEN_SAND_PATCH, z / SHAKEN_SAND_PATCH), 0.0, 2.0);
                if (roll >= 1.0 - Math.pow(1.0 - share, loose)) {
                    continue;
                }
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                settleColumn(x, top, z, Earthquake.settledSandDepth(intensity), pos);
            }
        }
    }

    /** Turns sand and red sand at the top of a column into shaken sand, down to {@code depth} blocks. */
    private void settleColumn(int x, int top, int z, int depth, BlockPos.MutableBlockPos pos) {
        for (int d = 0; d < depth; d++) {
            pos.set(x, top - d, z);
            BlockState state = level.getBlockState(pos);
            Block shaken;
            if (state.is(Blocks.SAND)) {
                shaken = ModBlocks.SHAKEN_SAND.get();
            } else if (state.is(Blocks.RED_SAND)) {
                shaken = ModBlocks.SHAKEN_RED_SAND.get();
            } else if (state.is(ModBlocks.SHAKEN_SAND.get()) || state.is(ModBlocks.SHAKEN_RED_SAND.get())) {
                continue;
            } else {
                return;
            }
            level.setBlock(pos, shaken.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    private boolean shakeLoose(BlockPos.MutableBlockPos pos, double intensity, RandomSource random) {
        if (!LoadedChunks.around(level, pos.getX(), pos.getZ())) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty() || state.hasBlockEntity()) {
            return false;
        }
        if (state.is(Tags.Blocks.GLASS_BLOCKS) || state.is(Tags.Blocks.GLASS_PANES)) {
            if (random.nextDouble() < Noise.clamp((intensity - 5.5) / 3.0, 0.0, 1.0) * 0.08) {
                level.destroyBlock(pos, false);
                return true;
            }
            return false;
        }
        if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(BlockTags.DOORS) || state.is(BlockTags.BEDS)
            || state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) || state.is(ModTags.QUAKE_PROOF)) {
            return false;
        }
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0 || state.getCollisionShape(level, pos).isEmpty()) {
            return false;
        }
        BlockPos below = pos.below();
        BlockState under = level.getBlockState(below);
        if (!under.isAir() && !under.canBeReplaced()) {
            return false;
        }
        // Wood gives way from about intensity VIII, stone from IX; a block held in on every side
        // takes more.
        double needed = 3.5 + TornadoDamage.threshold(state, level, pos) / 11.0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos side = pos.relative(d);
            if (!level.getBlockState(side).getCollisionShape(level, side).isEmpty()) {
                needed += 0.35;
            }
        }
        double p = Noise.clamp((intensity - needed) / 1.5, 0.0, 1.0) * 0.5;
        if (p <= 0 || random.nextDouble() >= p) {
            return false;
        }
        FallingBlockEntity block = FallingBlockEntity.fall(level, pos.immutable(), state);
        block.setHurtsEntities(1.0F, 20);
        shaken.add(new Falling(block, level.getGameTime()));
        return true;
    }

    /** Things on the ground near players hop and stumble while it shakes. */
    private void jostle(Earthquake q) {
        RandomSource random = level.getRandom();
        for (ServerPlayer player : level.players()) {
            double distance = q.distanceToFault(player.getX(), player.getZ());
            double shaking = Earthquake.amplitude(Earthquake.intensity(q.magnitude, distance)) * q.envelope(distance, q.age);
            if (shaking < 0.15) {
                continue;
            }
            AABB box = player.getBoundingBox().inflate(32.0, 12.0, 32.0);
            for (Entity e : level.getEntities(player, box, e -> e instanceof LivingEntity || e instanceof ItemEntity)) {
                if (e instanceof ServerPlayer || !e.onGround()) {
                    continue;
                }
                double kick = 0.06 * shaking;
                double kx = (random.nextDouble() - 0.5) * kick;
                double hop = random.nextDouble() < 0.3 * shaking ? 0.12 * shaking : 0.0;
                double kz = (random.nextDouble() - 0.5) * kick;
                // Its quake resistance steadies it.
                double keep = 1.0 - StormShelter.of(e, ModAttributes.QUAKE_RESISTANCE);
                if (keep > 0.0) {
                    e.push(kx * keep, hop * keep, kz * keep);
                }
            }
        }
    }

    private boolean nearPlayer(double x, double z, double range) {
        for (ServerPlayer p : level.players()) {
            double dx = p.getX() - x;
            double dz = p.getZ() - z;
            if (dx * dx + dz * dz < range * range) {
                return true;
            }
        }
        return false;
    }

    /** Tells each player who feels it how big it was and where. */
    private void reportFelt(Earthquake q, boolean aftershock) {
        for (ServerPlayer p : level.players()) {
            double distance = q.distanceToFault(p.getX(), p.getZ());
            double intensity = Earthquake.intensity(q.magnitude, distance);
            if (intensity < 2.0) {
                continue;
            }
            double dx = q.x - p.getX();
            double dz = q.z - p.getZ();
            double epicentre = Math.hypot(dx, dz);
            int mmi = Earthquake.roman(intensity);
            Component where = epicentre < 32.0
                ? Component.translatable("storms.quake.here")
                : Component.translatable("storms.quake.away", (int) Math.round(epicentre),
                    Component.translatable("storms.compass." + StormManager.compass(dx, dz)));
            Component msg = Component.translatable(aftershock ? "storms.quake.aftershock" : "storms.quake.felt",
                    String.format(java.util.Locale.ROOT, "%.1f", q.magnitude), where,
                    Component.translatable("storms.quake.mmi." + mmi))
                .withStyle(mmi >= 8 ? ChatFormatting.RED : mmi >= 6 ? ChatFormatting.GOLD : ChatFormatting.YELLOW);
            p.sendSystemMessage(msg);
        }
    }

    // ------------------------------------------------------------------------------------------
    // Tsunamis

    private void warnTsunami(Tsunami t) {
        for (ServerPlayer p : level.players()) {
            double d = Math.hypot(p.getX() - t.x, p.getZ() - t.z);
            if (d > 2500.0) {
                continue;
            }
            int seconds = (int) Math.max(0, Math.round((d - t.frontDistance()) / Tsunami.SPEED / 20.0));
            Component msg = Component.translatable("storms.warning.tsunami",
                    Component.translatable("storms.warning.tsunami_title").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                    (int) Math.max(1, Math.round(t.heightAt(d))), seconds)
                .withStyle(ChatFormatting.GOLD);
            p.sendSystemMessage(msg);
        }
    }

    private void tickTsunamis() {
        Iterator<Tsunami> it = data.tsunamis.iterator();
        while (it.hasNext()) {
            Tsunami t = it.next();
            t.age++;
            boolean done = t.age > 20 * 60 * 15;
            if (!done && t.age > 200) {
                done = true;
                for (ServerPlayer p : level.players()) {
                    if (!t.passed(Math.hypot(p.getX() - t.x, p.getZ() - t.z) + 120.0)) {
                        done = false;
                        break;
                    }
                }
            }
            if (done) {
                it.remove();
                struckBy.remove(t.id * 2L);
                struckBy.remove(t.id * 2L + 1);
                data.setDirty();
                continue;
            }
            sweepAlong(t);
        }
    }

    /**
     * The water carries off whatever is in it: players, animals, boats and debris are swept inland
     * as it pours in, about as fast as the water runs for its depth, and dragged back out to sea as
     * it drains. The front itself knocks people and animals off their feet, once a wave.
     */
    /**
     * Carries something along with the current where the tsunami is worked out as water really
     * moves: in with the surge, round the houses, back out with the backwash; knocked off its feet
     * by a fast, deep rush of water, once a wave.
     */
    /** Whether something stands in the drawn water of a tsunami worked out moving (no blocks there). */
    private static boolean inDrawnWater(FloodManager floods, Entity e) {
        dev.storms.sim.CoastWater cw = floods.coastAt(e.getX(), e.getZ());
        if (cw == null) {
            return false;
        }
        double surface = cw.water.surfaceAt(e.getX(), e.getZ());
        return !Double.isNaN(surface) && surface > e.getY() + 0.2;
    }

    private void sweepWithCurrent(Entity e, dev.storms.sim.CoastWater coast, Tsunami t) {
        ShallowWater w = coast.water;
        int i = w.column(e.getX());
        int j = w.row(e.getZ());
        double depth = w.depth(i, j);
        if (depth < 0.4) {
            return;
        }
        double surface = w.surfaceAt(e.getX(), e.getZ());
        if (!e.isInWater() && !Double.isNaN(surface) && surface > e.getY()) {
            // In the drawn water: it floats up toward the surface, and held under it runs out of air.
            Vec3 m = e.getDeltaMovement();
            double under = surface - e.getY();
            e.setDeltaMovement(m.x * 0.9, Math.min(0.12, m.y + (under > e.getBbHeight() * 0.6 ? 0.1 : 0.05)), m.z * 0.9);
            e.fallDistance = 0.0F;
            if (e instanceof LivingEntity living && surface > living.getEyeY() && !(e instanceof ServerPlayer sp && sp.isCreative())
                && !living.canBreatheUnderwater()) {
                int air = living.getAirSupply() - 5;
                if (air <= -20) {
                    air = 0;
                    living.hurtServer(level, level.damageSources().drown(), 2.0F);
                }
                living.setAirSupply(air);
            }
        }
        double[] vel = new double[2];
        w.velocity(i, j, vel);
        double speed = Math.hypot(vel[0], vel[1]);
        if (speed < 0.02) {
            return;
        }
        // Carried along about as fast as the water runs, a little slower the deeper it floats.
        double carry = Math.min(1.0, speed > 0.7 ? 0.7 / speed : 1.0);
        double tx = vel[0] * carry;
        double tz = vel[1] * carry;
        Vec3 v = e.getDeltaMovement();
        double up = v.y;
        if (e instanceof LivingEntity living && speed > 0.22 && depth >= 1.0) {
            java.util.Set<java.util.UUID> hit = struckBy.computeIfAbsent(t.id * 64L + w.ticks() / 400, k -> new java.util.HashSet<>());
            if (hit.add(e.getUUID())) {
                up += 0.25 + 0.03 * depth;
                living.hurtServer(level, level.damageSources().source(ModDamageTypes.TSUNAMI), (float) Math.min(10.0, 0.5 * depth));
            }
        }
        e.setDeltaMovement(v.x + (tx - v.x) * 0.45, up, v.z + (tz - v.z) * 0.45);
        if (e instanceof ServerPlayer) {
            e.hurtMarked = true;
        }
    }

    private void sweepAlong(Tsunami t) {
        int radius = StormsConfig.SERVER.floodRadius.get();
        java.util.Set<Entity> done = new java.util.HashSet<>();
        for (ServerPlayer player : level.players()) {
            double near = Math.hypot(player.getX() - t.x, player.getZ() - t.z);
            if (t.frontDistance() < near - radius - 16.0 || t.passed(near + radius)) {
                continue;
            }
            AABB box = new AABB(player.getX() - radius, player.getY() - 32.0, player.getZ() - radius,
                player.getX() + radius, player.getY() + 32.0, player.getZ() + radius);
            FloodManager floods = FloodManager.get(level);
            for (Entity e : level.getEntities((Entity) null, box, e -> !e.isSpectator() && (e.isInWater() || inDrawnWater(floods, e)))) {
                if (!done.add(e) || e instanceof ServerPlayer sp && (sp.isCreative() || !EntityWindPhysics.windCatches(sp))) {
                    continue;
                }
                dev.storms.sim.CoastWater coast = FloodManager.get(level).coastAt(e.getX(), e.getZ());
                if (coast != null) {
                    if (e.isInWater()) {
                        sweepWithCurrent(e, coast, t);
                    }
                    // In the drawn water the flood itself carries it (FloodManager).
                    continue;
                }
                double dx = e.getX() - t.x;
                double dz = e.getZ() - t.z;
                double d = Math.max(1.0, Math.hypot(dx, dz));
                double since = t.secondsSinceArrival(d, t.age);
                double current = t.current(since);
                if (Math.abs(current) < 0.03) {
                    continue;
                }
                // Out at sea the water hardly moves for how deep it is: what counts is how far the
                // tsunami has raised it.
                double depth = Math.min(waterDepth(e), t.riseAt(e.getX(), e.getZ()) + 0.5);
                if (depth < 0.4) {
                    continue;
                }
                double speed = Tsunami.currentSpeed(depth) * current;
                double ux = dx / d;
                double uz = dz / d;
                Vec3 v = e.getDeltaMovement();
                double along = v.x * ux + v.z * uz;
                double across = -v.x * uz + v.z * ux;
                along += (speed - along) * 0.5;
                across *= 0.75;
                double up = v.y;
                int wave = t.waveAt(since);
                double sinceWave = wave == 1 ? since - t.secondWaveSeconds() : since;
                if (e instanceof LivingEntity living && current > 0.5 && sinceWave < t.riseSeconds() && depth >= 1.0) {
                    java.util.Set<java.util.UUID> hit = struckBy.computeIfAbsent(t.id * 2L + wave, k -> new java.util.HashSet<>());
                    if (hit.add(e.getUUID())) {
                        up += 0.25 + 0.03 * depth;
                        living.hurtServer(level, level.damageSources().source(ModDamageTypes.TSUNAMI), (float) Math.min(10.0, 0.5 * depth));
                    }
                }
                e.setDeltaMovement(along * ux - across * uz, up, along * uz + across * ux);
                if (e instanceof ServerPlayer) {
                    e.hurtMarked = true;
                }
            }
        }
    }

    /** How deep the water is where an entity is, from the bottom up to the surface, blocks. */
    private double waterDepth(Entity e) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int x = (int) Math.floor(e.getX());
        int z = (int) Math.floor(e.getZ());
        int y0 = (int) Math.floor(e.getY());
        int surface = y0 + 24;
        for (int y = y0; y < y0 + 24; y++) {
            pos.set(x, y, z);
            if (!level.getFluidState(pos).is(FluidTags.WATER)) {
                surface = y;
                break;
            }
        }
        int bottom = y0 - 24;
        for (int y = y0; y > y0 - 24; y--) {
            pos.set(x, y, z);
            BlockState state = level.getBlockState(pos);
            if (state.blocksMotion() && state.getFluidState().isEmpty()) {
                bottom = y + 1;
                break;
            }
        }
        return surface - bottom;
    }

    // ------------------------------------------------------------------------------------------
    // Sync

    private void sync(boolean force) {
        int count = data.quakes.size() + data.tsunamis.size();
        if (count == 0 && lastSynced == 0) {
            return;
        }
        if (!force && count > 0 && level.getGameTime() % 5 != 0) {
            return;
        }
        lastSynced = count;
        PacketDistributor.sendToPlayersInDimension(level, snapshot());
    }

    public void syncTo(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, snapshot());
    }

    private QuakeSyncPayload snapshot() {
        List<Earthquake> quakes = new ArrayList<>(data.quakes.size());
        for (Earthquake q : data.quakes) {
            quakes.add(q.copy());
        }
        List<Tsunami> tsunamis = new ArrayList<>(data.tsunamis.size());
        for (Tsunami t : data.tsunamis) {
            tsunamis.add(t.copy());
        }
        return new QuakeSyncPayload(quakes, tsunamis);
    }
}
