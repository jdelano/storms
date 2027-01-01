package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.registry.ModDamageTypes;
import dev.storms.registry.ModTags;
import dev.storms.sim.StormState;
import dev.storms.sim.StormSurge;
import dev.storms.sim.ShallowWater;
import dev.storms.sim.Tsunami;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.tags.FluidTags;
import net.neoforged.neoforge.common.Tags;
import org.jetbrains.annotations.Nullable;

/**
 * Floods low-lying land with real water when the sea rises: the storm surge of a hurricane
 * coming ashore, and tsunamis. Around each player it works out how high the sea stands now along
 * the coast, and spreads water inland from the open sea over everything below that level that the
 * water can reach (through doorways, under trees, up rivers), losing a block of height every 20
 * blocks inland as the ground slows it. As the sea falls again the water drains away, and every
 * block a flood placed is remembered, so none of it is left behind.
 *
 * <p>The water is ordinary water, so it spills over the flood's edges and runs downhill like any
 * other; but the water blocks a flood placed never make new water sources, so nothing it spills
 * stays behind after it drains.
 */
public final class FloodManager {
    private static final Map<ServerLevel, FloodManager> MANAGERS = new WeakHashMap<>();
    /** Height the flood loses per block it runs inland. */
    static final double LOSS = Tsunami.INLAND_LOSS;
    /** How far below sea level a flood fills hollows in the land it runs over. */
    private static final int HOLLOW_DEPTH = 6;
    /**
     * Sea deeper than this is open sea, where the flood raises no water above the surface: a
     * tsunami is low out there and only builds up high in the shallows and on land, and the wave
     * itself is drawn by the client. Stacking real water over the open sea cost a great deal and
     * left pillars of it standing as it drained.
     */
    private static final int SHALLOWS = 6;
    /** Width of the band at the edge of the flooded area over which the flood level falls away. */
    private static final int EDGE = 20;
    private static final int COLUMNS_PER_TICK = 3000;
    private static final int DRAIN_CHECKS_PER_TICK = 12000;
    private static final int NONE = Integer.MIN_VALUE;
    /** How hard storm surge water pushes, for its depth, next to a tsunami's. */
    private static final double SURGE_FORCE = 0.75;

    private final ServerLevel level;
    private final FloodSavedData data;
    private final int seaLevel;

    // The current sweep outward from the sea.
    private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
    private final IntArrayFIFOQueue queueInland = new IntArrayFIFOQueue();
    private final LongOpenHashSet seen = new LongOpenHashSet();
    /** Columns' distance inland from the sea in the last finished sweep, and in this one. */
    private Long2IntOpenHashMap inland = new Long2IntOpenHashMap();
    private Long2IntOpenHashMap inlandNext = new Long2IntOpenHashMap();
    private boolean sweeping;

    // What raises the sea, sampled on a 4-block grid and refreshed every few ticks.
    private final Long2DoubleOpenHashMap riseCache = new Long2DoubleOpenHashMap();
    private final Long2DoubleOpenHashMap tsunamiCache = new Long2DoubleOpenHashMap();
    private List<StormState> hurricanes = List.of();
    private List<Tsunami> tsunamis = List.of();
    private final List<Anchor> anchors = new ArrayList<>();
    private final Map<UUID, double[]> seaward = new HashMap<>();
    /** The stretches of coast round players where a tsunami is worked out as water really moves. */
    private final Map<UUID, dev.storms.sim.CoastWater> coasts = new HashMap<>();
    /** Columns of blocks the water broke, cracking and spraying, and when they give way. */
    private record Crack(long[] blocks, int landX, int landZ, long due) {
    }

    private final List<Crack> cracks = new ArrayList<>();

    /** A block the water is forcing its way through, and until when. */
    private record Leak(int dirX, int dirZ, float force, int head, long until) {
    }

    private final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Leak> leaks = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
    private boolean leaksSent;
    /** Ticks a block the water broke cracks and sprays before it gives way, at least, and how much more at most. */
    private static final int CRACK_MIN = 30;
    private static final int CRACK_SPREAD = 40;
    private long[] loweredList = new long[0];
    private int loweredCursor;

    // Draining.
    private long[] drainList = new long[0];
    /** Running water left by a flood, still to be mopped up. */
    private final LongArrayFIFOQueue mop = new LongArrayFIFOQueue();
    private final LongOpenHashSet mopQueued = new LongOpenHashSet();
    /**
     * Columns drained since the flood went down, with the highest block drained in each: once it
     * has all gone they are looked over for running water that got away from {@link #mopAround}.
     */
    private final Long2IntOpenHashMap drained = new Long2IntOpenHashMap();
    private long[] lookOver = new long[0];
    private int lookOverCursor;
    private long lastDrained;
    private int drainCursor;
    private int budget;
    private int radius;
    private boolean changed;

    // What the water does to what stands in it.
    private final FloodDamage damage;
    /** The deepest the water has been in each column since it last pushed on what's there. */
    private final Long2IntOpenHashMap struck = new Long2IntOpenHashMap();
    /** Columns whose ground a flood has already scoured. */
    private final LongOpenHashSet eroded = new LongOpenHashSet();
    private int erodedBlocks;

    /** Blocks of ground floods have scoured away since the server started: for tests. */
    public int erodedBlocks() {
        return erodedBlocks;
    }

    /** A player the flood is worked out around, and which way the open sea is from them. */
    private record Anchor(double x, double z, double seaX, double seaZ) {
    }

    private FloodManager(ServerLevel level) {
        this.level = level;
        this.data = level.getDataStorage().computeIfAbsent(FloodSavedData.TYPE);
        this.seaLevel = level.getSeaLevel();
        inland.defaultReturnValue(-1);
        inlandNext.defaultReturnValue(-1);
        riseCache.defaultReturnValue(Double.NaN);
        tsunamiCache.defaultReturnValue(Double.NaN);
        struck.defaultReturnValue(NONE);
        damage = new FloodDamage(level);
    }

    public static FloodManager get(ServerLevel level) {
        return MANAGERS.computeIfAbsent(level, FloodManager::new);
    }

    public static @Nullable FloodManager existing(ServerLevel level) {
        return MANAGERS.get(level);
    }

    public static void forget(ServerLevel level) {
        MANAGERS.remove(level);
    }

    /** Whether a flood placed the water at this position. */
    public static boolean isFloodWater(ServerLevel level, BlockPos pos) {
        FloodManager m = MANAGERS.get(level);
        return m != null && !m.data.placed.isEmpty() && m.data.placed.contains(pos.asLong());
    }

    /** How many blocks of the sea's own water a tsunami's drawback has taken away, still to put back. */
    public int loweredBlocks() {
        return data.lowered.size();
    }

    /** How many stretches of coast round players have a tsunami worked out as water really moves. */
    public int coastCount() {
        return coasts.size();
    }

    /** How many water blocks floods have placed and not yet drained. */
    public int floodedBlocks() {
        return data.placed.size();
    }

    /** The highest level the sea is raised to anywhere near (x, z) right now, blocks above sea level. */
    public double riseAt(int x, int z) {
        return rise(x, z);
    }

    public void tick() {
        StormsConfig.Server cfg = StormsConfig.SERVER;
        List<StormState> h = new ArrayList<>();
        if (cfg.stormSurge.get()) {
            StormManager storms = StormManager.existing(level);
            if (storms != null) {
                for (StormState s : storms.storms()) {
                    if (s.isHurricane()) {
                        h.add(s);
                    }
                }
            }
        }
        hurricanes = h;
        QuakeManager quakes = QuakeManager.existing(level);
        tsunamis = quakes == null ? List.of() : quakes.tsunamis();
        updateCoasts();
        boolean active = !hurricanes.isEmpty() || !tsunamis.isEmpty();
        if (!active && data.placed.isEmpty() && data.lowered.isEmpty() && mop.isEmpty() && drained.isEmpty()) {
            sweeping = false;
            return;
        }
        radius = cfg.floodRadius.get();
        budget = cfg.floodBlocksPerTick.get();
        updateAnchors();
        if ((level.getGameTime() & 3) == 0) {
            riseCache.clear();
            tsunamiCache.clear();
        }
        if (active && !anchors.isEmpty()) {
            sweep();
        } else {
            sweeping = false;
            inland.clear();
            inlandNext.clear();
            struck.clear();
            eroded.clear();
        }
        drain(active);
        restore(active);
        crumble();
        if (!active && data.placed.isEmpty()) {
            lookOver();
        }
        mop();
        if (changed && level.getGameTime() % 100 == 0) {
            data.setDirty();
            changed = false;
        }
    }

    /**
     * Sets up a stretch of coast around each player a tsunami is about to reach, runs the water on
     * over each, and lets them go once the waves have been and gone.
     */
    private void updateCoasts() {
        if (tsunamis.isEmpty() && hurricanes.isEmpty()) {
            coasts.clear();
            return;
        }
        for (ServerPlayer p : level.players()) {
            dev.storms.sim.CoastWater cw = coasts.get(p.getUUID());
            if (cw != null && cw.covers(p.getX(), p.getZ())) {
                continue;
            }
            if (cw != null) {
                // Moved on: a new stretch round the player, carrying on the water where they overlap.
                coasts.put(p.getUUID(), dev.storms.sim.CoastWater.around(p.getX(), p.getZ(), seaLevel,
                    (x, z) -> dev.storms.world.Seabed.floor(level, x, z), cw));
                continue;
            }
            boolean coming = false;
            for (Tsunami t : tsunamis) {
                coming |= dev.storms.sim.CoastWater.coming(t, p.getX(), p.getZ());
            }
            for (StormState s : hurricanes) {
                coming |= dev.storms.sim.CoastWater.surgeNear(s, p.getX(), p.getZ());
            }
            if (coming) {
                coasts.put(p.getUUID(), dev.storms.sim.CoastWater.around(p.getX(), p.getZ(), seaLevel,
                    (x, z) -> dev.storms.world.Seabed.floor(level, x, z)));
            }
        }
        coasts.keySet().removeIf(id -> level.getPlayerByUUID(id) == null);
        for (dev.storms.sim.CoastWater cw : coasts.values()) {
            cw.tick(tsunamis, hurricanes);
        }
        coasts.values().removeIf(dev.storms.sim.CoastWater::done);
        sendBeds();
        carryInDrawnWater();
    }

    /** Which coast each player's client was last sent the ground of. */
    private final Map<ServerPlayer, dev.storms.sim.CoastWater> bedSent = new WeakHashMap<>();
    /** Columns whose ground changed since, per coast: index → height. */
    private final Map<dev.storms.sim.CoastWater, it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap> bedChanged = new HashMap<>();

    /**
     * Sends each player's client the ground under their coast water as the server reads it, when
     * it's set up or moved on, and the columns that changed since: the client works out the same
     * water over the same ground.
     */
    private void sendBeds() {
        for (ServerPlayer p : level.players()) {
            dev.storms.sim.CoastWater cw = coasts.get(p.getUUID());
            if (cw == null) {
                bedSent.remove(p);
                continue;
            }
            if (bedSent.get(p) != cw) {
                bedSent.put(p, cw);
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, new dev.storms.network.CoastBedPayload(
                    cw.water.originX, cw.water.originZ, cw.water.ticks(), true, new int[0], cw.beds()));
                continue;
            }
            it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap changed = bedChanged.get(cw);
            if (changed != null && !changed.isEmpty()) {
                int[] cells = changed.keySet().toIntArray();
                short[] beds = new short[cells.length];
                for (int k = 0; k < cells.length; k++) {
                    beds[k] = (short) changed.get(cells[k]);
                }
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, new dev.storms.network.CoastBedPayload(
                    cw.water.originX, cw.water.originZ, cw.water.ticks(), false, cells, beds));
            }
        }
        bedChanged.clear();
    }

    /**
     * What's in the drawn water of a coast worked out moving (no water blocks there) is carried
     * along by the current, floats up, and held under runs out of air; knocked off its feet by a
     * fast, deep rush of water, once in a while.
     */
    private void carryInDrawnWater() {
        if (coasts.isEmpty()) {
            return;
        }
        java.util.Set<net.minecraft.world.entity.Entity> done = new java.util.HashSet<>();
        int reach = StormsConfig.SERVER.floodRadius.get();
        for (ServerPlayer p : level.players()) {
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(p.getX() - reach, p.getY() - 32.0, p.getZ() - reach,
                p.getX() + reach, p.getY() + 32.0, p.getZ() + reach);
            for (net.minecraft.world.entity.Entity e : level.getEntities((net.minecraft.world.entity.Entity) null, box, e -> !e.isSpectator())) {
                if (!done.add(e) || e.isInWater()) {
                    continue;
                }
                dev.storms.sim.CoastWater cw = coastAt(e.getX(), e.getZ());
                if (cw == null) {
                    continue;
                }
                carry(e, cw);
            }
        }
    }

    private void carry(net.minecraft.world.entity.Entity e, dev.storms.sim.CoastWater coast) {
        ShallowWater w = coast.water;
        double surface = w.surfaceAt(e.getX(), e.getZ());
        if (Double.isNaN(surface) || surface <= e.getY() + 0.2) {
            return;
        }
        if (e instanceof ServerPlayer sp && (sp.isCreative() || !EntityWindPhysics.windCatches(sp))) {
            return;
        }
        int i = w.column(e.getX());
        int j = w.row(e.getZ());
        double depth = w.depth(i, j);
        double[] vel = new double[2];
        w.velocity(i, j, vel);
        double speed = Math.hypot(vel[0], vel[1]);
        double carry = speed > 0.7 ? 0.7 / speed : 1.0;
        net.minecraft.world.phys.Vec3 m = e.getDeltaMovement();
        double under = surface - e.getY();
        // It floats up toward the surface, and the water drags it along with the current.
        double up = Math.min(0.12, m.y + (under > e.getBbHeight() * 0.6 ? 0.1 : 0.05));
        double mx = m.x * 0.9 + (vel[0] * carry - m.x * 0.9) * 0.45;
        double mz = m.z * 0.9 + (vel[1] * carry - m.z * 0.9) * 0.45;
        if (e instanceof net.minecraft.world.entity.LivingEntity living) {
            if (speed > 0.22 && depth >= 1.0 && (level.getGameTime() + e.getId()) % 200 == 0) {
                up += 0.25 + 0.03 * depth;
                living.hurtServer(level, level.damageSources().source(ModDamageTypes.TSUNAMI), (float) Math.min(10.0, 0.5 * depth));
            }
            if (surface > living.getEyeY() && !living.canBreatheUnderwater()) {
                int air = living.getAirSupply() - 5;
                if (air <= -20) {
                    air = 0;
                    living.hurtServer(level, level.damageSources().drown(), 2.0F);
                }
                living.setAirSupply(air);
            }
        }
        e.setDeltaMovement(mx, up, mz);
        e.fallDistance = 0.0F;
        if (e instanceof ServerPlayer) {
            e.hurtMarked = true;
        }
    }

    /** The stretch of coast where the water is worked out as it really moves at a point, if any. */
    public @Nullable dev.storms.sim.CoastWater coastAt(double x, double z) {
        for (dev.storms.sim.CoastWater cw : coasts.values()) {
            if (cw.covers(x, z)) {
                return cw;
            }
        }
        return null;
    }

    /**
     * The highest block of water the simulated tsunami fills in a column, or {@link #NONE}: a block
     * is water if the surface stands over its middle.
     */
    private static int simulatedTop(dev.storms.sim.CoastWater cw, int x, int z) {
        int i = cw.water.column(x + 0.5);
        int j = cw.water.row(z + 0.5);
        if (cw.water.depth(i, j) < 0.35) {
            return NONE;
        }
        return (int) Math.floor(cw.water.surface(i, j) - 0.5);
    }

    private void updateAnchors() {
        anchors.clear();
        boolean needSea = !hurricanes.isEmpty();
        long now = level.getGameTime();
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator()) {
                continue;
            }
            double sx = 0;
            double sz = 0;
            if (needSea) {
                double[] cached = seaward.get(p.getUUID());
                if (cached == null || now - (long) cached[2] > 200 || Math.hypot(cached[3] - p.getX(), cached[4] - p.getZ()) > 64) {
                    double bearing = StormManager.get(level).openSeaBearing(p.getX(), p.getZ());
                    cached = Double.isNaN(bearing)
                        ? new double[]{0, 0, now, p.getX(), p.getZ()}
                        : new double[]{Math.cos(bearing), Math.sin(bearing), now, p.getX(), p.getZ()};
                    seaward.put(p.getUUID(), cached);
                }
                sx = cached[0];
                sz = cached[1];
            }
            anchors.add(new Anchor(p.getX(), p.getZ(), sx, sz));
        }
    }

    private @Nullable Anchor nearest(double x, double z) {
        Anchor best = null;
        double bestD = Double.MAX_VALUE;
        for (Anchor a : anchors) {
            double dx = a.x - x;
            double dz = a.z - z;
            double d = dx * dx + dz * dz;
            if (d < bestD) {
                bestD = d;
                best = a;
            }
        }
        return best;
    }

    private static long column(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    private static int columnX(long c) {
        return (int) (c >> 32);
    }

    private static int columnZ(long c) {
        return (int) c;
    }

    // ------------------------------------------------------------------------------------------
    // How high the sea is

    /** Height the sea is raised to near (x, z), blocks above sea level: the higher of surge and tsunami. */
    private double rise(int x, int z) {
        long cell = column(x >> 2, z >> 2);
        double v = riseCache.get(cell);
        if (!Double.isNaN(v)) {
            return v;
        }
        double cx = (x & ~3) + 2.0;
        double cz = (z & ~3) + 2.0;
        double tsunami = 0;
        for (Tsunami t : tsunamis) {
            tsunami = Math.max(tsunami, t.riseAt(cx, cz));
        }
        double best = tsunami;
        if (!hurricanes.isEmpty()) {
            Anchor a = nearest(cx, cz);
            double sx = a == null ? 0 : a.seaX;
            double sz = a == null ? 0 : a.seaZ;
            for (StormState s : hurricanes) {
                best = Math.max(best, StormSurge.at(s, cx, cz, sx, sz));
            }
        }
        riseCache.put(cell, best);
        tsunamiCache.put(cell, tsunami);
        return best;
    }

    private double tsunamiRise(int x, int z) {
        rise(x, z);
        double v = tsunamiCache.get(column(x >> 2, z >> 2));
        return Double.isNaN(v) ? 0.0 : v;
    }

    /**
     * The highest block the flood fills at a column {@code inland} blocks from the sea, or
     * {@link #NONE} if it doesn't reach that far or is outside the flooded area round players.
     */
    private int floodTop(int x, int z, int inlandDist) {
        Anchor a = nearest(x + 0.5, z + 0.5);
        if (a == null) {
            return NONE;
        }
        double r = Math.hypot(a.x - (x + 0.5), a.z - (z + 0.5));
        if (r > radius) {
            return NONE;
        }
        double fade = Math.max(0.0, r - (radius - EDGE)) * 0.35;
        // Tsunamis and storm surges flood only where they're worked out as water really moves
        // (around the players): there's no water of blocks piled up anywhere, and no flood that
        // doesn't go round the hills.
        dev.storms.sim.CoastWater cw = coastAt(x + 0.5, z + 0.5);
        return cw == null ? NONE : simulatedTop(cw, x, z);
    }

    /** Height a hurricane's storm surge raises the sea to near (x, z), blocks above sea level. */
    private double surgeRise(int x, int z) {
        if (hurricanes.isEmpty()) {
            return 0.0;
        }
        Anchor a = nearest(x + 0.5, z + 0.5);
        double sx = a == null ? 0 : a.seaX;
        double sz = a == null ? 0 : a.seaZ;
        double best = 0.0;
        for (StormState s : hurricanes) {
            best = Math.max(best, StormSurge.at(s, x + 0.5, z + 0.5, sx, sz));
        }
        return best;
    }

    // ------------------------------------------------------------------------------------------
    // Spreading inland

    /** Open sea at the surface: where a flood starts from. */
    private boolean isSeaSurface(int x, int z, BlockPos.MutableBlockPos pos) {
        pos.set(x, seaLevel - 1, z);
        BlockState state = level.getBlockState(pos);
        FluidState fluid = state.getFluidState();
        return fluid.is(FluidTags.WATER) && fluid.isSource() && !data.placed.contains(pos.asLong());
    }

    /**
     * Open sea too deep for a flood to raise water over (see {@link #SHALLOWS}): water at the
     * surface (whatever may be running over it) and still water deep down, so not land over a
     * pocket of water underground.
     */
    private boolean isDeepSea(int x, int z, BlockPos.MutableBlockPos pos) {
        pos.set(x, seaLevel - 1, z);
        if (!level.getBlockState(pos).getFluidState().is(FluidTags.WATER)) {
            return false;
        }
        pos.set(x, seaLevel - 1 - SHALLOWS, z);
        FluidState fluid = level.getBlockState(pos).getFluidState();
        return fluid.is(FluidTags.WATER) && fluid.isSource();
    }

    private void startSweep() {
        seen.clear();
        queue.clear();
        queueInland.clear();
        inlandNext.clear();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (Anchor a : anchors) {
            int ax = (int) Math.floor(a.x);
            int az = (int) Math.floor(a.z);
            for (int dx = -radius; dx <= radius; dx += 8) {
                for (int dz = -radius; dz <= radius; dz += 8) {
                    if (dx * dx + dz * dz > radius * radius) {
                        continue;
                    }
                    int x = ax + dx;
                    int z = az + dz;
                    if (!LoadedChunks.has(level, x >> 4, z >> 4) || !isSeaSurface(x, z, pos)) {
                        continue;
                    }
                    var biome = level.getBiome(pos);
                    if (!biome.is(BiomeTags.IS_OCEAN) && !biome.is(BiomeTags.IS_DEEP_OCEAN) && !biome.is(BiomeTags.IS_BEACH)) {
                        continue;
                    }
                    long c = column(x, z);
                    if (seen.add(c)) {
                        queue.enqueue(c);
                        queueInland.enqueue(0);
                    }
                }
            }
        }
        sweeping = true;
    }

    private void sweep() {
        if (!sweeping) {
            startSweep();
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int n = 0; n < COLUMNS_PER_TICK && budget > 0 && !queue.isEmpty(); n++) {
            long c = queue.dequeueLong();
            int d = queueInland.dequeueInt();
            if (!visit(c, d, pos)) {
                // Out of water for this tick: carry on from here next tick.
                queue.enqueueFirst(c);
                queueInland.enqueueFirst(d);
                break;
            }
        }
        if (queue.isEmpty()) {
            Long2IntOpenHashMap done = inlandNext;
            inlandNext = inland;
            inland = done;
            sweeping = false;
        }
    }

    /**
     * Floods one column up to the level the sea reaches there, and passes the flood on to its
     * neighbours if it is wet. Returns false if it ran out of this tick's budget part way.
     */
    private boolean visit(long c, int d, BlockPos.MutableBlockPos pos) {
        int x = columnX(c);
        int z = columnZ(c);
        // Placing water updates the blocks beside it: they must be loaded too.
        if (!LoadedChunks.around(level, x, z)) {
            return true;
        }
        boolean sea = isSeaSurface(x, z, pos) || data.lowered.contains(BlockPos.asLong(x, seaLevel - 1, z));
        if (sea) {
            d = 0;
        }
        inlandNext.put(c, d);
        if (sea && !lowerSea(x, z, pos)) {
            return false;
        }
        int top = floodTop(x, z, d);
        if (top == NONE) {
            if (sea) {
                // Drawn back: still sea, for spreading the flood on from.
                enqueue(column(x + 1, z), d + 1);
                enqueue(column(x - 1, z), d + 1);
                enqueue(column(x, z + 1), d + 1);
                enqueue(column(x, z - 1), d + 1);
            }
            return true;
        }
        boolean wet = sea;
        int floor = seaLevel - 1 - HOLLOW_DEPTH;
        if (isDeepSea(x, z, pos)) {
            // Open sea: the flood passes on toward the shore without raising water here.
            top = Integer.MIN_VALUE;
        }
        // The water's push: its depth, and the current's head where it's worked out moving.
        double head = sea ? 0.0 : currentHead(x, z);
        int force = top + (int) Math.floor(head);
        if (!sea && force > struck.get(c)) {
            if (budget <= 0) {
                return false;
            }
            strike(x, z, top, floor, pos, head);
            struck.put(c, force);
        }
        dev.storms.sim.CoastWater drawn = coastAt(x + 0.5, z + 0.5);
        if (drawn != null) {
            // Where the tsunami is worked out moving, its water over the land and the shallows is
            // drawn, not built of blocks: no blocky water, and far less work. It still strikes
            // what stands in it (above), and the flood still spreads on from here.
            boolean wetHere = sea || drawn.water.depth(drawn.water.column(x + 0.5), drawn.water.row(z + 0.5)) > 0.35;
            if (wetHere && !sea && head >= 1.0) {
                erode(x, z, head, pos);
            }
            if (wetHere && !sea) {
                wash(drawn, x, z, head, pos);
            }
            if (wetHere) {
                enqueue(column(x + 1, z), d + 1);
                enqueue(column(x - 1, z), d + 1);
                enqueue(column(x, z + 1), d + 1);
                enqueue(column(x, z - 1), d + 1);
            }
            return true;
        }
        for (int y = top; y >= floor; y--) {
            pos.set(x, y, z);
            long key = pos.asLong();
            BlockState state = level.getBlockState(pos);
            if (data.placed.contains(key)) {
                if (state.is(Blocks.WATER)) {
                    wet = true;
                    continue;
                }
                data.placed.remove(key);
            }
            FluidState fluid = state.getFluidState();
            if (fluid.is(FluidTags.WATER) && fluid.isSource()) {
                // The sea, a river or a lake: water already.
                wet = true;
                break;
            }
            if (floodable(state)) {
                if (budget <= 0) {
                    return false;
                }
                place(pos, state);
                wet = true;
                continue;
            }
            if (state.is(BlockTags.LEAVES)) {
                // Water runs in under a tree's canopy.
                continue;
            }
            break;
        }
        if (wet) {
            enqueue(column(x + 1, z), d + 1);
            enqueue(column(x - 1, z), d + 1);
            enqueue(column(x, z + 1), d + 1);
            enqueue(column(x, z - 1), d + 1);
        }
        return true;
    }

    private void enqueue(long c, int d) {
        if (seen.add(c)) {
            queue.enqueue(c);
            queueInland.enqueue(d);
        }
    }

    /** What water fills on its way in: air, running water, and what ordinary water washes away. */
    private static boolean floodable(BlockState state) {
        if (state.isAir() || state.is(Blocks.WATER)) {
            return true;
        }
        if (state.hasBlockEntity() || !state.getFluidState().isEmpty() || state.blocksMotion()) {
            return false;
        }
        Block block = state.getBlock();
        return !(block instanceof LiquidBlockContainer) && !(block instanceof DoorBlock) && !state.is(BlockTags.SIGNS)
            && !state.is(Blocks.LADDER) && !state.is(Blocks.SUGAR_CANE) && !state.is(Blocks.BUBBLE_COLUMN)
            && !state.is(ModTags.QUAKE_PROOF);
    }

    private void place(BlockPos pos, BlockState replaced) {
        if (!replaced.isAir() && !replaced.is(Blocks.WATER) && !replaced.is(BlockTags.REPLACEABLE)
            && !replaced.is(BlockTags.REPLACEABLE_BY_TREES) && !replaced.is(BlockTags.FLOWERS)) {
            // Torches, crops and the like wash out as items, as they would in ordinary water.
            Block.dropResources(replaced, level, pos);
        }
        level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
        data.placed.add(pos.asLong());
        budget--;
        changed = true;
    }

    /**
     * The water pushes on what stands in the column, now that it is deeper there than when it last
     * did (see {@link FloodDamage}): a tsunami at full force, a storm surge less hard.
     */
    /**
     * The flood tears out what ordinary water would wash away, and more: grass, flowers, crops,
     * saplings, sugar cane, torches and the like, gone with the water (no items left strewn about),
     * where it stands a block deep or runs fast over them.
     */
    private void wash(dev.storms.sim.CoastWater cw, int x, int z, double head, BlockPos.MutableBlockPos pos) {
        int i = cw.water.column(x + 0.5);
        int j = cw.water.row(z + 0.5);
        double d = cw.water.depth(i, j);
        if (d < 1.0 && head < 0.3) {
            return;
        }
        double s = cw.water.surface(i, j);
        // Down through what the water covers to the ground.
        int y = (int) Math.floor(s);
        int bottom = y - (int) Math.ceil(d) - 2;
        while (y > bottom) {
            pos.set(x, y, z);
            if (level.getBlockState(pos).blocksMotion()) {
                break;
            }
            y--;
        }
        // From the top of what grows there (a stalk of cane stands above the water) down to it.
        for (int yy = Math.min(y + 4, (int) Math.floor(s) + 3); yy > y; yy--) {
            pos.set(x, yy, z);
            BlockState state = level.getBlockState(pos);
            if (!state.isAir() && (floodable(state) || state.is(Blocks.SUGAR_CANE)) && !state.is(Blocks.WATER)) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                changed = true;
            }
        }
    }

    /**
     * Fast water scours the ground it runs over, a little: now and then it strips away the top
     * block of soft ground (sand, gravel, soil), more often the faster it runs, once a flood.
     * Only above the sea, where the water is on the land, and never under a building.
     */
    private void erode(int x, int z, double head, BlockPos.MutableBlockPos pos) {
        long c = column(x, z);
        if (eroded.contains(c)) {
            return;
        }
        eroded.add(c);
        int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        if (top < seaLevel) {
            return;
        }
        double p = Math.min(0.25, 0.06 * (head - 0.5));
        long h = (x * 341873128712L) ^ (z * 132897987541L) ^ (level.getGameTime() / 6000L);
        h = (h ^ (h >>> 29)) * 0xBF58476D1CE4E5B9L;
        if (((h >>> 11) & 0xFFFF) / 65536.0 >= p) {
            return;
        }
        int depthOf = head >= 5.0 ? 2 : 1;
        for (int k = 0; k < depthOf; k++) {
            pos.set(x, top - k, z);
            if (pos.getY() < seaLevel) {
                break;
            }
            BlockState state = level.getBlockState(pos);
            boolean soft = state.is(BlockTags.SAND) || state.is(BlockTags.DIRT) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY)
                || state.is(Blocks.DIRT_PATH) || state.is(Blocks.FARMLAND) || state.is(Blocks.SNOW_BLOCK);
            if (!soft || state.hasBlockEntity()) {
                break;
            }
            BlockPos above = pos.above();
            BlockState over = level.getBlockState(above);
            if (!over.isAir() && !over.blocksMotion() && over.getFluidState().isEmpty()) {
                level.destroyBlock(above, false);
            }
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            erodedBlocks++;
        }
        opened(x, z);
    }

    /**
     * Water pours through a floor that gave way into the space under it, as real water that runs on
     * through the cave (remembered, and drained with the rest of the flood).
     */
    private void pour(long[] through) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (long key : through) {
            p.set(key);
            // Only into what's under the ground: a cave or a cellar. A roof that gave way lets the
            // drawn water into the house, not real water to run out of its door.
            int ground = Integer.MAX_VALUE;
            for (int dx = -4; dx <= 4; dx += 4) {
                for (int dz = -4; dz <= 4; dz += 4) {
                    if (dx != 0 || dz != 0) {
                        ground = Math.min(ground, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR,
                            p.getX() + dx, p.getZ() + dz));
                    }
                }
            }
            if (p.getY() >= ground - 1) {
                continue;
            }
            for (int k = 0; k < 5; k++) {
                BlockState state = level.getBlockState(p);
                if (!state.isAir() && !state.is(Blocks.WATER)) {
                    break;
                }
                if (state.isAir()) {
                    level.setBlock(p, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
                    data.placed.add(p.asLong());
                    changed = true;
                }
                p.move(0, -1, 0);
            }
        }
    }

    /** What's knocked down no longer holds the water back: the simulation's ground there is looked at again. */
    private void opened(int x, int z) {
        for (dev.storms.sim.CoastWater cw : coasts.values()) {
            if (!cw.water.contains(x + 0.5, z + 0.5)) {
                continue;
            }
            int i = cw.water.column(x + 0.5);
            int j = cw.water.row(z + 0.5);
            double f = dev.storms.sim.CoastWater.cellFloor((gx, gz) -> dev.storms.world.Seabed.floor(level, gx, gz),
                cw.water.originX, cw.water.originZ, i, j);
            if (!Double.isNaN(f) && Math.round(f) != Math.round(cw.water.bed(i, j))) {
                cw.water.setBed(i, j, (float) Math.round(f));
                bedChanged.computeIfAbsent(cw, k -> new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap()).put(j * cw.water.nx + i,
                    (int) Math.round(f));
            }
        }
    }

    /**
     * Walls the water cracked give way when their time comes, in a burst of water; leaks dry up;
     * and the leaks are sent to the players near them, for drawing.
     */
    private void crumble() {
        long now = level.getGameTime();
        if (!cracks.isEmpty()) {
            java.util.Iterator<Crack> it = cracks.iterator();
            while (it.hasNext()) {
                Crack c = it.next();
                if (c.due() > now) {
                    continue;
                }
                it.remove();
                if (damage.collapse(c.blocks(), c.landX(), c.landZ()) > 0) {
                    for (long b : c.blocks()) {
                        Leak was = leaks.get(b);
                        leaks.put(b, new Leak(c.landX(), c.landZ(), 2.0F, was == null ? 3 : was.head(), now + 12));
                    }
                    opened(BlockPos.getX(c.blocks()[0]), BlockPos.getZ(c.blocks()[0]));
                }
            }
        }
        if (!leaks.isEmpty()) {
            leaks.long2ObjectEntrySet().removeIf(e -> e.getValue().until() < now);
        }
        if ((now & 3) != 0 || leaks.isEmpty() && !leaksSent) {
            return;
        }
        List<dev.storms.network.LeakPayload.Leak> out = new ArrayList<>();
        for (var e : leaks.long2ObjectEntrySet()) {
            Leak l = e.getValue();
            out.add(new dev.storms.network.LeakPayload.Leak(e.getLongKey(), l.dirX(), l.dirZ(), l.force(), l.head()));
            if (out.size() >= 512) {
                break;
            }
        }
        dev.storms.network.LeakPayload payload = new dev.storms.network.LeakPayload(out);
        for (ServerPlayer p : level.players()) {
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, payload);
        }
        leaksSent = !out.isEmpty();
    }

    /**
     * The push of the current where the tsunami is worked out moving, as the depth of still water
     * that would push as hard: its velocity head u²/2g where it meets what stands in its way
     * (blocks and ticks are taken as metres and 1/20 s), capped.
     */
    private double currentHead(int x, int z) {
        dev.storms.sim.CoastWater cw = coastAt(x + 0.5, z + 0.5);
        if (cw == null) {
            return 0.0;
        }
        double[] v = new double[2];
        cw.water.velocity(cw.water.column(x + 0.5), cw.water.row(z + 0.5), v);
        double metresPerSecond = Math.hypot(v[0], v[1]) * 20.0;
        return Math.min(MAX_HEAD, IMPACT * metresPerSecond * metresPerSecond / (2.0 * 9.81));
    }

    /** The share of the current's full stagnation pressure a block in its way takes. */
    private static final double IMPACT = 0.8;
    /** The most the current's push adds to the water's depth, blocks. */
    private static final double MAX_HEAD = 10.0;

    private void strike(int x, int z, int top, int floor, BlockPos.MutableBlockPos pos, double head) {
        StormsConfig.Server cfg = StormsConfig.SERVER;
        Tsunami pushing = null;
        double highest = 0.0;
        for (Tsunami t : tsunamis) {
            double r = t.riseAt(x + 0.5, z + 0.5);
            if (r > highest) {
                highest = r;
                pushing = t;
            }
        }
        if ((pushing == null || highest < 1.0) && !tsunamis.isEmpty() && coastAt(x + 0.5, z + 0.5) != null) {
            // Where the tsunami is worked out moving, whichever of its waves this is.
            pushing = tsunamis.get(0);
            highest = 1.0;
        }
        double fx;
        double fz;
        double scale;
        if (pushing != null && highest >= 1.0) {
            if (!cfg.tsunamiDamage.get()) {
                return;
            }
            // The way the water runs: the simulated current, or away from where the tsunami came from.
            double d = Math.max(1.0, Math.hypot(x + 0.5 - pushing.x, z + 0.5 - pushing.z));
            fx = (x + 0.5 - pushing.x) / d;
            fz = (z + 0.5 - pushing.z) / d;
            dev.storms.sim.CoastWater cw = coastAt(x + 0.5, z + 0.5);
            if (cw != null) {
                double[] v = new double[2];
                cw.water.velocity(cw.water.column(x + 0.5), cw.water.row(z + 0.5), v);
                double sp = Math.hypot(v[0], v[1]);
                if (sp > 0.02) {
                    fx = v[0] / sp;
                    fz = v[1] / sp;
                }
            }
            scale = 1.0;
        } else {
            Anchor a = hurricanes.isEmpty() || !cfg.surgeDamage.get() ? null : nearest(x + 0.5, z + 0.5);
            if (a == null || a.seaX == 0 && a.seaZ == 0) {
                return;
            }
            fx = -a.seaX;
            fz = -a.seaZ;
            dev.storms.sim.CoastWater cw = coastAt(x + 0.5, z + 0.5);
            if (cw != null) {
                double[] v = new double[2];
                cw.water.velocity(cw.water.column(x + 0.5), cw.water.row(z + 0.5), v);
                double sp = Math.hypot(v[0], v[1]);
                if (sp > 0.02) {
                    fx = v[0] / sp;
                    fz = v[1] / sp;
                }
            }
            scale = SURGE_FORCE;
        }
        // The ground under the water: the first natural block down, or water that was there before.
        int ground = floor;
        for (int y = top; y > floor; y--) {
            pos.set(x, y, z);
            BlockState state = level.getBlockState(pos);
            FluidState fluid = state.getFluidState();
            if (isTerrain(state) || fluid.isSource() && fluid.is(FluidTags.WATER) && !data.placed.contains(pos.asLong())) {
                ground = y;
                break;
            }
        }
        if (top - ground < 1) {
            return;
        }
        FloodDamage.Blow blow = damage.strike(x, z, ground, top, fx, fz, scale, head, level.getSeed());
        long now = level.getGameTime();
        if (!blow.failing.isEmpty()) {
            // It cracks, the water spraying through, and gives way a moment later.
            long[] blocks = blow.failing.toLongArray();
            long due = now + CRACK_MIN + level.getRandom().nextInt(CRACK_SPREAD);
            cracks.add(new Crack(blocks, blow.landX, blow.landZ, due));
            for (long b : blocks) {
                if (BlockPos.getY(b) <= top) {
                    leaks.put(b, new Leak(blow.landX, blow.landZ, 1.0F, top - BlockPos.getY(b) + (int) head, due));
                }
            }
        }
        for (int k = 0; k < blow.straining.size(); k++) {
            long b = blow.straining.getLong(k);
            leaks.put(b, new Leak(blow.landX, blow.landZ, blow.strain.getFloat(k), top - BlockPos.getY(b) + (int) head, now + 240));
        }
        // The water's weight on a thin floor over a cave.
        long[] through = damage.floor(x, z, top, level.getSeed());
        int broken = through.length > 0 ? damage.breakFloor(through) : 0;
        if (broken > 0) {
            opened(x, z);
            pour(through);
            budget -= broken;
            changed = true;
        }
    }

    /** For tests: the highest water a column's blocks have been tested against, and how far inland it is. */
    public String describeColumn(int x, int z) {
        long c = column(x, z);
        int top = struck.get(c);
        return "struck " + (top == NONE ? "never" : Integer.toString(top)) + ", inland " + (inland.containsKey(c) ? inland.get(c) : -1)
            + ", next " + (inlandNext.containsKey(c) ? inlandNext.get(c) : -1);
    }

    /** The ground itself, which the water runs over rather than tearing away. */
    static boolean isTerrain(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(BlockTags.BASE_STONE_OVERWORLD)
            || state.is(Tags.Blocks.GRAVELS) || state.is(BlockTags.TERRACOTTA) || state.is(Tags.Blocks.SANDSTONE_BLOCKS)
            || state.is(Tags.Blocks.ORES) || state.is(Tags.Blocks.STONES) || state.is(Blocks.CLAY) || state.is(BlockTags.ICE)
            || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.DIRT_PATH) || state.is(Blocks.FARMLAND);
    }

    // ------------------------------------------------------------------------------------------
    // Draining

    /**
     * Works through the water floods placed, a slice each tick, and removes what is above the
     * level the sea stands at now, or all of it once the sea is back to normal or no player is
     * near.
     */
    private void drain(boolean active) {
        if (data.placed.isEmpty()) {
            drainList = new long[0];
            drainCursor = 0;
            return;
        }
        if (drainCursor >= drainList.length) {
            drainList = data.placed.toLongArray();
            drainCursor = 0;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int n = 0; n < DRAIN_CHECKS_PER_TICK && budget > 0 && drainCursor < drainList.length; n++) {
            long key = drainList[drainCursor++];
            if (!data.placed.contains(key)) {
                continue;
            }
            int x = BlockPos.getX(key);
            int y = BlockPos.getY(key);
            int z = BlockPos.getZ(key);
            if (!LoadedChunks.has(level, x >> 4, z >> 4)) {
                continue;
            }
            if (active && y <= keepTop(x, z)) {
                continue;
            }
            // Take the flood water above it first, so it doesn't pour down into the gap.
            int high = y;
            while (data.placed.contains(BlockPos.asLong(x, high + 1, z))) {
                high++;
            }
            for (int yy = high; yy >= y; yy--) {
                pos.set(x, yy, z);
                remove(pos);
            }
        }
    }

    /**
     * The tsunami's drawback: where the simulated sea has drawn back below its level over the
     * shallows, takes away the sea's own water above it, baring the sea bed; it's remembered and
     * put back as the waves come in again (see {@link #restore}). Returns false if it ran out of
     * this tick's budget part way.
     */
    private boolean lowerSea(int x, int z, BlockPos.MutableBlockPos pos) {
        dev.storms.sim.CoastWater cw = coastAt(x + 0.5, z + 0.5);
        if (cw == null || isDeepSea(x, z, pos)) {
            return true;
        }
        int i = cw.water.column(x + 0.5);
        int j = cw.water.row(z + 0.5);
        double surface = cw.water.depth(i, j) < ShallowWater.DRY ? cw.water.bed(i, j) : cw.water.surface(i, j);
        if (surface > seaLevel - 0.6) {
            return true;
        }
        for (int y = seaLevel - 1; y + 0.5 > surface; y--) {
            pos.set(x, y, z);
            long key = pos.asLong();
            if (data.placed.contains(key) || data.lowered.contains(key)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (!state.is(Blocks.WATER) || !state.getFluidState().isSource()) {
                break;
            }
            if (budget <= 0) {
                return false;
            }
            // Without telling the water round it, or it would pour straight back in.
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            data.lowered.add(key);
            budget--;
            changed = true;
        }
        return true;
    }

    /**
     * Puts back the sea's water a drawback took away, where the simulated sea has come back up
     * over it, or all of it once the tsunami is over or no one is near to see.
     */
    private void restore(boolean active) {
        if (data.lowered.isEmpty()) {
            loweredList = new long[0];
            loweredCursor = 0;
            return;
        }
        if (loweredCursor >= loweredList.length) {
            loweredList = data.lowered.toLongArray();
            loweredCursor = 0;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int n = 0; n < DRAIN_CHECKS_PER_TICK && budget > 0 && loweredCursor < loweredList.length; n++) {
            long key = loweredList[loweredCursor++];
            if (!data.lowered.contains(key)) {
                continue;
            }
            pos.set(key);
            if (!LoadedChunks.has(level, pos.getX() >> 4, pos.getZ() >> 4)) {
                continue;
            }
            dev.storms.sim.CoastWater cw = active ? coastAt(pos.getX() + 0.5, pos.getZ() + 0.5) : null;
            if (cw != null) {
                int i = cw.water.column(pos.getX() + 0.5);
                int j = cw.water.row(pos.getZ() + 0.5);
                if (cw.water.depth(i, j) > ShallowWater.DRY && cw.water.surface(i, j) < pos.getY() + 0.5) {
                    continue;
                }
            }
            data.lowered.remove(key);
            changed = true;
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || state.is(Blocks.WATER)) {
                level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
                budget--;
            }
        }
    }

    /** The highest flood block to keep in a column, or {@link #NONE} to drain it all. */
    private int keepTop(int x, int z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        if (isDeepSea(x, z, pos)) {
            return NONE;
        }
        long c = column(x, z);
        int d = inland.get(c);
        if (d < 0) {
            d = inlandNext.get(c);
        }
        if (d < 0) {
            return NONE;
        }
        return floodTop(x, z, d);
    }

    private void remove(BlockPos pos) {
        data.placed.remove(pos.asLong());
        changed = true;
        BlockState state = level.getBlockState(pos);
        if (state.is(Blocks.WATER)) {
            // Without telling the water round it, or the flood water still there would pour into
            // the gap as running water and take a long time to dry up.
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            budget--;
        } else if (state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED)) {
            // Something came to rest in the flood water and filled with it, a block falling into
            // it say: the water goes with the flood, or it would run out of the block for ever.
            level.setBlock(pos, state.setValue(BlockStateProperties.WATERLOGGED, false), Block.UPDATE_CLIENTS);
            budget--;
        } else if (state.getFluidState().isSource() && state.getFluidState().is(FluidTags.WATER)) {
            // Kelp that grew up into the flood water, or a bubble column that rose into it: it
            // can't stand out of the water, and would keep water running out of it for ever.
            Block.dropResources(state, level, pos);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            budget--;
        }
        long c = column(pos.getX(), pos.getZ());
        drained.put(c, Math.max(drained.getOrDefault(c, Integer.MIN_VALUE), pos.getY()));
        lastDrained = level.getGameTime();
        mopAround(pos);
    }

    /**
     * A second before the last of a flood has drained, looks over every column it drained for
     * running water still there, and mops it up.
     */
    private void lookOver() {
        if (drained.isEmpty() || level.getGameTime() - lastDrained < 20) {
            return;
        }
        if (lookOverCursor >= lookOver.length) {
            lookOver = drained.keySet().toLongArray();
            lookOverCursor = 0;
        }
        int floor = seaLevel - 1 - HOLLOW_DEPTH;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int n = 0; n < COLUMNS_PER_TICK && lookOverCursor < lookOver.length; n++) {
            long c = lookOver[lookOverCursor++];
            int top = drained.remove(c);
            int x = columnX(c);
            int z = columnZ(c);
            if (!LoadedChunks.has(level, x >> 4, z >> 4)) {
                continue;
            }
            for (int y = top + 1; y >= floor; y--) {
                pos.set(x, y, z);
                BlockState state = level.getBlockState(pos);
                if (state.is(Blocks.WATER) && !state.getFluidState().isSource() && mopQueued.add(pos.asLong())) {
                    mop.enqueue(pos.asLong());
                }
            }
        }
    }

    /**
     * Running water beside a block the flood has drained from: water that ran out of the flood,
     * which is mopped up too. Water above sea level that was there before (a lake or a spring) is
     * told to flow back into the gap; the sea and rivers are left alone, as they were.
     */
    private void mopAround(BlockPos pos) {
        if (!LoadedChunks.around(level, pos.getX(), pos.getZ())) {
            return;
        }
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        int floor = seaLevel - 1 - HOLLOW_DEPTH;
        for (Direction d : Direction.values()) {
            n.setWithOffset(pos, d);
            long key = n.asLong();
            if (n.getY() < floor || data.placed.contains(key)) {
                continue;
            }
            BlockState state = level.getBlockState(n);
            FluidState fluid = state.getFluidState();
            if (!fluid.is(FluidTags.WATER)) {
                continue;
            }
            if (!fluid.isSource() && state.is(Blocks.WATER)) {
                if (mopQueued.add(key)) {
                    mop.enqueue(key);
                }
            } else if (n.getY() >= seaLevel) {
                level.scheduleTick(n.immutable(), fluid.getType(), fluid.getType().getTickDelay(level));
            }
        }
    }

    /** Mops up running water left by a flood, up to this tick's budget. */
    private void mop() {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (budget > 0 && !mop.isEmpty()) {
            long key = mop.dequeueLong();
            mopQueued.remove(key);
            pos.set(key);
            if (!LoadedChunks.has(level, pos.getX() >> 4, pos.getZ() >> 4) || data.placed.contains(key)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (state.is(Blocks.WATER) && !state.getFluidState().isSource()) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                budget--;
                mopAround(pos);
            }
        }
    }
}
