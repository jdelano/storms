package dev.storms.server;

import dev.storms.registry.ModTags;
import dev.storms.sim.Tsunami;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;

/**
 * What flood water does to what stands in it. The water pushes on every block it runs into,
 * harder the deeper the water over the block: plants, leaves and glass go first, then wooden
 * walls and doors, then tree trunks, and only very deep water moves a lone stone wall (stone,
 * brick and concrete are heavy, and stand up to water better than to wind). A block
 * the water only runs past takes half the push, one sheltered behind others none, and one
 * backed by a solid block on its landward side holds half as much again. A block that gives
 * way takes what stood on it down too (the rest of a wall, the roof edge over it), and a tree
 * snapped at its trunk is carried off whole.
 *
 * <p>Whether a block gives way is decided once for each wave and depth, not rolled again every
 * time the flood looks at it, so a wall strong enough to hold the water back keeps holding it.
 */
final class FloodDamage {
    /** How far above the water a collapse can carry on up a wall or tree. */
    private static final int MAX_COLLAPSE = 24;
    private static final int MAX_TREE_LOGS = 200;
    private static final int MAX_TREE_LEAVES = 600;
    /** The longest trunk laid down as driftwood. */
    private static final int MAX_FALLEN = 14;

    private final ServerLevel level;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos side = new BlockPos.MutableBlockPos();

    FloodDamage(ServerLevel level) {
        this.level = level;
    }

    /**
     * The flood pushes on the column at (x, z), where its water stands up to block {@code top} over
     * ground whose highest block is {@code ground}, running in the direction (fx, fz). Returns the
     * number of blocks knocked down.
     *
     * @param depthScale how hard the water hits: 1 for a tsunami, less for slower water
     * @param head       the current's push, as the extra depth of still water that would push as
     *                   hard (its velocity head, u²/2g, at the face it strikes): a fast, breaking
     *                   rush of water hits far harder than still water as deep
     * @param seed       which flood and wave this is, so each block is decided once
     */
    Blow strike(int x, int z, int ground, int top, double fx, double fz, double depthScale, double head, long seed) {
        int landX = Math.abs(fx) >= Math.abs(fz) ? (int) Math.signum(fx) : 0;
        int landZ = landX == 0 ? (int) Math.signum(fz) : 0;
        Blow blow = new Blow(landX, landZ, top);
        // The block under this one was knocked out just now: this one falls with it.
        boolean unsupported = false;
        for (int y = ground + 1; y <= top + MAX_COLLAPSE; y++) {
            if (y > top && !unsupported) {
                break;
            }
            pos.set(x, y, z);
            BlockState state = level.getBlockState(pos);
            if (!breakable(state)) {
                unsupported = false;
                continue;
            }
            boolean fails = unsupported;
            if (!fails && y <= top) {
                double exposure = exposure(x, y, z, landX, landZ);
                if (exposure > 0) {
                    double strength = strength(state, x, y, z, landX, landZ);
                    // Water on the far side too pushes back as hard: only the current's push is left.
                    side.set(x + landX, y, z + landZ);
                    boolean balanced = level.getFluidState(side).is(net.minecraft.tags.FluidTags.WATER);
                    double depth = balanced ? 0.5 * head : top - y + 0.5 + head;
                    double load = Tsunami.waterLoad(depth * depthScale * exposure);
                    double p = Tsunami.failureChance(depth * depthScale * exposure, strength, false);
                    fails = p > 0 && unit(seed, x, y, z) < p;
                    if (!fails && !balanced && load > STRAIN * strength) {
                        // Holding, but only just: the water forces its way through the seams.
                        blow.straining.add(BlockPos.asLong(x, y, z));
                        blow.strain.add((float) Math.min(1.0, (load / strength - STRAIN) / (1.0 - STRAIN)));
                    }
                }
            }
            if (!fails) {
                unsupported = false;
                continue;
            }
            blow.failing.add(BlockPos.asLong(x, y, z));
            unsupported = true;
        }
        return blow;
    }

    /** Above this share of its strength, a block the water presses on leaks through its seams. */
    private static final double STRAIN = 0.45;
    /**
     * The most a single block stands against water: even obsidian gives way under a wave of thirty
     * blocks and more, a layer at a time. Thickness is what holds the sea back.
     */
    private static final double WATER_CAP = 240.0;
    /** The deepest a wall is counted for holding the water back, blocks. */
    private static final int MAX_THICKNESS = 4;

    /**
     * How hard a block in a wall is to push out: its own strength (capped, and masonry a little
     * better against water than wind) times how thick the wall is behind it along the way the water
     * runs, each layer behind it carrying nearly as much again: a wall three thick holds nearly
     * three times the water.
     */
    private double strength(BlockState state, int x, int y, int z, int landX, int landZ) {
        double threshold = Math.min(WATER_CAP, TornadoDamage.threshold(state, level, pos.set(x, y, z)));
        if (state.instrument() == NoteBlockInstrument.BASEDRUM) {
            threshold *= Tsunami.MASONRY;
        }
        int thick = 1;
        for (int k = 1; k < MAX_THICKNESS; k++) {
            side.set(x + landX * k, y, z + landZ * k);
            if (!level.getBlockState(side).blocksMotion()) {
                break;
            }
            thick++;
        }
        pos.set(x, y, z);
        return threshold * (1.0 + 0.9 * (thick - 1));
    }

    /**
     * Knocks down the blocks of a column the water broke, once they've cracked: each still there
     * goes, and a tree snapped at its trunk goes over. Returns how many blocks went.
     */
    int collapse(long[] blocks, int landX, int landZ) {
        RandomSource random = level.getRandom();
        int broken = 0;
        for (long key : blocks) {
            pos.set(key);
            BlockState state = level.getBlockState(pos);
            if (!breakable(state)) {
                continue;
            }
            int x = pos.getX();
            int y = pos.getY();
            int z = pos.getZ();
            TornadoDamage.breakBlock(level, pos.immutable(), state, random.nextInt(8) == 0, random);
            broken++;
            if (state.is(BlockTags.LOGS)) {
                broken += fellTree(x, y, z, state, landX, landZ, random);
            }
        }
        return broken;
    }

    /**
     * The water's weight on the floor it stands on: a floor only a block or two thick over an open
     * space (a cave, a cellar) gives way under enough water, and the flood pours in. Returns the
     * floor's blocks that give way, top down, or an empty array.
     */
    long[] floor(int x, int z, int top, long seed) {
        int min = level.getMinY();
        int y = top;
        while (y > min) {
            pos.set(x, y, z);
            BlockState state = level.getBlockState(pos);
            if (state.blocksMotion()) {
                break;
            }
            y--;
        }
        double depth = top - y;
        if (depth < 1.5) {
            return new long[0];
        }
        // How thick the floor is, down to the space under it.
        double strength = Double.MAX_VALUE;
        int thick = 0;
        int yy = y;
        while (thick < 3) {
            pos.set(x, yy, z);
            BlockState state = level.getBlockState(pos);
            if (!state.blocksMotion()) {
                break;
            }
            if (!floorBreakable(state)) {
                return new long[0];
            }
            strength = Math.min(strength, Math.min(WATER_CAP, TornadoDamage.threshold(state, level, pos)));
            thick++;
            yy--;
        }
        if (thick == 0 || thick >= 3) {
            return new long[0];
        }
        for (int k = 0; k < 2; k++) {
            pos.set(x, yy - k, z);
            BlockState under = level.getBlockState(pos);
            if (!under.isAir() && under.getFluidState().isEmpty()) {
                return new long[0];
            }
        }
        double p = Tsunami.failureChance(depth, strength * (1.0 + 0.9 * (thick - 1)), false);
        if (p <= 0.0 || unit(seed ^ 0x5EEDL, x, y, z) >= p) {
            return new long[0];
        }
        long[] out = new long[thick];
        for (int k = 0; k < thick; k++) {
            out[k] = BlockPos.asLong(x, y - k, z);
        }
        return out;
    }

    /** Breaks through a floor the water's weight gave way, ground or building alike. Returns how many blocks went. */
    int breakFloor(long[] blocks) {
        RandomSource random = level.getRandom();
        int broken = 0;
        for (long key : blocks) {
            pos.set(key);
            BlockState state = level.getBlockState(pos);
            if (!state.blocksMotion() || !floorBreakable(state)) {
                continue;
            }
            TornadoDamage.breakBlock(level, pos.immutable(), state, random.nextInt(8) == 0, random);
            broken++;
        }
        return broken;
    }

    /** What the water's weight can break through: ground or building, but not bedrock or the like. */
    private boolean floorBreakable(BlockState state) {
        return !state.hasBlockEntity() && state.getDestroySpeed(level, pos) >= 0.0F && !state.is(ModTags.QUAKE_PROOF)
            && !state.is(ModTags.TORNADO_PROOF);
    }

    /** What the water did to one column: blocks cracking, to give way shortly, and blocks straining but holding. */
    static final class Blow {
        final int landX;
        final int landZ;
        final int top;
        final LongArrayList failing = new LongArrayList();
        final LongArrayList straining = new LongArrayList();
        final it.unimi.dsi.fastutil.floats.FloatArrayList strain = new it.unimi.dsi.fastutil.floats.FloatArrayList();

        Blow(int landX, int landZ, int top) {
            this.landX = landX;
            this.landZ = landZ;
            this.top = top;
        }
    }

    /**
     * How much of the current's push a block at (x, y, z) takes: all of it if the water runs
     * straight into its seaward face, half if it only runs past its side, and none if it is
     * sheltered all round (the back of a wall, the far side of a hill).
     */
    private double exposure(int x, int y, int z, int landX, int landZ) {
        side.set(x - landX, y, z - landZ);
        if (!level.getBlockState(side).blocksMotion()) {
            return 1.0;
        }
        side.set(x + landZ, y, z + landX);
        if (!level.getBlockState(side).blocksMotion()) {
            return 0.5;
        }
        side.set(x - landZ, y, z - landX);
        return level.getBlockState(side).blocksMotion() ? 0.0 : 0.5;
    }

    /** What running water can knock over: not the ground itself, nor anything with contents. */
    static boolean breakable(BlockState state) {
        if (state.isAir() || !state.getFluidState().isEmpty() || state.hasBlockEntity() || !state.blocksMotion()) {
            return false;
        }
        return !FloodManager.isTerrain(state) && !state.is(ModTags.QUAKE_PROOF) && !state.is(ModTags.TORNADO_PROOF);
    }

    /**
     * A log just snapped at (x, y, z). If it was a tree's trunk, the tree goes over: its crown is
     * stripped away by the water, and its trunk falls downstream, left lying on the ground as
     * driftwood. Logs that aren't a tree (a log cabin's walls) are left to fall a column at a time.
     */
    private int fellTree(int x, int y, int z, BlockState trunk, int dirX, int dirZ, RandomSource random) {
        LongArrayList logs = new LongArrayList();
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        long start = BlockPos.asLong(x, y, z);
        seen.add(start);
        queue.enqueue(start);
        int upright = 0;
        boolean leafy = false;
        while (!queue.isEmpty()) {
            long key = queue.dequeueLong();
            int bx = BlockPos.getX(key);
            int by = BlockPos.getY(key);
            int bz = BlockPos.getZ(key);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long n = BlockPos.asLong(bx + dx, by + dy, bz + dz);
                        if (!seen.add(n) || !LoadedChunks.around(level, bx + dx, bz + dz)) {
                            continue;
                        }
                        pos.set(bx + dx, by + dy, bz + dz);
                        BlockState state = level.getBlockState(pos);
                        if (state.is(BlockTags.LOGS) && breakable(state)) {
                            if (logs.size() >= MAX_TREE_LOGS) {
                                // Too big for a tree: someone's building.
                                return 0;
                            }
                            logs.add(n);
                            queue.enqueue(n);
                            if (!state.hasProperty(BlockStateProperties.AXIS)
                                || state.getValue(BlockStateProperties.AXIS) == Direction.Axis.Y) {
                                upright++;
                            }
                        } else if (naturalLeaves(state)) {
                            leafy = true;
                        }
                    }
                }
            }
        }
        if (!leafy || logs.size() < 2 || upright < 0.6 * logs.size()) {
            return 0;
        }
        int broken = 0;
        LongArrayFIFOQueue leaves = new LongArrayFIFOQueue();
        LongOpenHashSet leafSeen = new LongOpenHashSet();
        for (int i = 0; i < logs.size(); i++) {
            long key = logs.getLong(i);
            BlockPos at = BlockPos.of(key);
            BlockState state = level.getBlockState(at);
            if (state.is(BlockTags.LOGS)) {
                TornadoDamage.breakBlock(level, at, state, random.nextInt(8) == 0, random);
                broken++;
            }
            for (Direction d : Direction.values()) {
                long n = at.relative(d).asLong();
                if (leafSeen.add(n)) {
                    leaves.enqueue(n);
                }
            }
        }
        // The leaves that grew from these logs: out from them, never back toward another tree's
        // trunk (a leaf nearer some other log has a smaller distance).
        int count = 0;
        while (!leaves.isEmpty() && count < MAX_TREE_LEAVES) {
            long key = leaves.dequeueLong();
            BlockPos at = BlockPos.of(key);
            if (!LoadedChunks.around(level, at.getX(), at.getZ())) {
                continue;
            }
            BlockState state = level.getBlockState(at);
            if (!naturalLeaves(state)) {
                continue;
            }
            int distance = state.getValue(LeavesBlock.DISTANCE);
            level.setBlock(at, state.getFluidState().createLegacyBlock(), Block.UPDATE_ALL);
            count++;
            for (Direction d : Direction.values()) {
                BlockPos n = at.relative(d);
                if (!leafSeen.add(n.asLong())) {
                    continue;
                }
                BlockState next = level.getBlockState(n);
                if (naturalLeaves(next) && next.getValue(LeavesBlock.DISTANCE) >= distance) {
                    leaves.enqueue(n.asLong());
                }
            }
        }
        lay(x, y, z, trunk, dirX, dirZ, Math.min(MAX_FALLEN, upright));
        return broken + count;
    }

    /**
     * A tree's trunk fallen over downstream from where it snapped: logs lying along the way the
     * water runs, resting on the ground, as far as there's room for them.
     */
    private void lay(int x, int y, int z, BlockState trunk, int dirX, int dirZ, int length) {
        if (dirX == 0 && dirZ == 0 || length < 2) {
            return;
        }
        BlockState lying = trunk.hasProperty(BlockStateProperties.AXIS)
            ? trunk.setValue(BlockStateProperties.AXIS, dirX != 0 ? Direction.Axis.X : Direction.Axis.Z) : trunk;
        int bx = x;
        int by = y;
        int bz = z;
        for (int k = 0; k < length; k++) {
            if (k > 0) {
                bx += dirX;
                bz += dirZ;
            }
            if (!LoadedChunks.around(level, bx, bz)) {
                return;
            }
            // It comes to rest on the ground, a block or two down a slope.
            for (int drop = 0; drop < 3; drop++) {
                pos.set(bx, by - 1, bz);
                BlockState under = level.getBlockState(pos);
                if (under.blocksMotion()) {
                    break;
                }
                by--;
            }
            pos.set(bx, by, bz);
            BlockState here = level.getBlockState(pos);
            if (!here.isAir() && !here.is(net.minecraft.world.level.block.Blocks.WATER) && !here.canBeReplaced()) {
                return;
            }
            level.setBlock(pos, lying, Block.UPDATE_ALL);
        }
    }

    private static boolean naturalLeaves(BlockState state) {
        return state.getBlock() instanceof LeavesBlock && !state.getValue(LeavesBlock.PERSISTENT);
    }

    /** A number in [0, 1) fixed for this block and flood: whether it gives way is decided once. */
    static double unit(long seed, int x, int y, int z) {
        long h = seed ^ x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) * 0x1.0p-53;
    }
}
