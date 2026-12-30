package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.network.VolcanoSyncPayload;
import dev.storms.physics.Noise;
import dev.storms.registry.ModBlocks;
import dev.storms.sim.Volcano;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

/**
 * The volcanoes in one dimension, run on the {@link Volcano} model, and what they do to the world:
 * the mountain heaving up out of the ground column by column (a few hundred blocks a tick) and its
 * summit caving in to a caldera floored with magma; lava flows laying a tongue of rock down the
 * flanks, glowing magma down the middle and blackstone at the edges, burning away the trees in
 * their path and setting the woods beside them alight; lava bombs landing; pyroclastic flows
 * searing everything they pour over; ash settling over the land in layers.
 *
 * <p>Volcanoes aren't saved: one erupting when the world closes is quiet when it opens, though
 * the mountain and the rock it laid stay.
 */
public final class VolcanoManager {
    private static final Map<ServerLevel, VolcanoManager> MANAGERS = new WeakHashMap<>();
    private static final int MAX_VOLCANOES = 2;
    /** Blocks changed at most each tick while a mountain rises. */
    private static final int BUILD_BUDGET = 1600;
    private static final int SYNC_EVERY = 10;
    private static final int FLAGS = Block.UPDATE_CLIENTS;

    private final ServerLevel level;
    private final List<Site> sites = new ArrayList<>();
    private final Random random = new Random();
    private final Land land = new Land();
    private final PriorityQueue<double[]> impacts = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
    private final Set<Long> laid = new HashSet<>();
    private int nextId = 1;
    private boolean synced = true;

    /** A volcano and the state of the ground it's raising. */
    private static final class Site {
        final Volcano v;
        final int x0;
        final int z0;
        final int size;
        /** The mountain's full height above the base at each column, or NaN outside it. */
        final float[] full;
        final float[] dist;
        /** The ground's top (first air) at each column as it is now. */
        final short[] top;
        /** The ground's top before the mountain rose. */
        final short[] ground;
        final BlockState[] surface;
        final BitSet started = new BitSet();
        final int[] laidTo = new int[Volcano.MAX_FLOWS];
        int cursor;
        boolean awakened;
        boolean erupted;
        int nextQuake;

        Site(Volcano v) {
            this.v = v;
            int r = (int) Math.ceil(v.baseRadius) + 1;
            this.size = 2 * r + 1;
            this.x0 = (int) Math.floor(v.x) - r;
            this.z0 = (int) Math.floor(v.z) - r;
            this.full = new float[size * size];
            this.dist = new float[size * size];
            this.top = new short[size * size];
            this.ground = new short[size * size];
            this.surface = new BlockState[size * size];
            Arrays.fill(laidTo, -1);
        }
    }

    private VolcanoManager(ServerLevel level) {
        this.level = level;
    }

    public static VolcanoManager get(ServerLevel level) {
        return MANAGERS.computeIfAbsent(level, VolcanoManager::new);
    }

    public static @Nullable VolcanoManager existing(ServerLevel level) {
        return MANAGERS.get(level);
    }

    public static void forget(ServerLevel level) {
        MANAGERS.remove(level);
    }

    public List<Volcano> volcanoes() {
        List<Volcano> out = new ArrayList<>(sites.size());
        for (Site s : sites) {
            out.add(s.v);
        }
        return out;
    }

    /** The top of the ground a volcano sees at a column: held up from below, under any trees. */
    public int groundAt(int x, int z) {
        return land.groundTop(x, z);
    }

    /** Stops every eruption at once. What they built and laid stays. */
    public void clear() {
        sites.clear();
        impacts.clear();
        laid.clear();
        sync();
    }

    /**
     * Wakes a volcano at a spot. With a mountain near, it erupts from the top of it, blowing out a
     * caldera; otherwise it raises its own mountain there first. Returns null if there's no room
     * (too close to the sky) or already as many as may erupt at once.
     */
    public @Nullable Volcano start(double x, double z) {
        if (sites.size() >= MAX_VOLCANOES) {
            return null;
        }
        boolean damage = StormsConfig.SERVER.volcanoDamage.get();
        // Look over the land around for a mountain to erupt from.
        List<Integer> heights = new ArrayList<>();
        int peak = Integer.MIN_VALUE;
        int peakX = (int) x;
        int peakZ = (int) z;
        for (int dx = -96; dx <= 96; dx += 6) {
            for (int dz = -96; dz <= 96; dz += 6) {
                if (dx * dx + dz * dz > 96 * 96) {
                    continue;
                }
                int bx = (int) Math.floor(x) + dx;
                int bz = (int) Math.floor(z) + dz;
                if (!LoadedChunks.has(level, bx >> 4, bz >> 4)) {
                    continue;
                }
                int h = land.groundTop(bx, bz);
                if (dx * dx + dz * dz <= 40 * 40) {
                    heights.add(h);
                }
                if (h > peak) {
                    peak = h;
                    peakX = bx;
                    peakZ = bz;
                }
            }
        }
        if (heights.isEmpty()) {
            return null;
        }
        heights.sort(Integer::compare);
        int base = heights.get(heights.size() / 2);
        base = Math.max(base, level.getSeaLevel() - 6);
        int roof = level.getMaxY() - 24;
        Volcano v;
        if (peak - base >= 32) {
            v = new Volcano(nextId++, random.nextLong(), peakX + 0.5, peakZ + 0.5, base, peak, 96.0, 14.0, false);
        } else if (damage) {
            int height = Math.min(64, roof - base);
            if (height < 30) {
                return null;
            }
            v = new Volcano(nextId++, random.nextLong(), Math.floor(x) + 0.5, Math.floor(z) + 0.5, base, base + height, 84.0, 20.0, true);
        } else {
            // Only for show: it erupts from the ground where it stands.
            int h = land.groundTop((int) Math.floor(x), (int) Math.floor(z));
            v = new Volcano(nextId++, random.nextLong(), Math.floor(x) + 0.5, Math.floor(z) + 0.5, base, h, 84.0, 6.0, false);
        }
        Site s = new Site(v);
        prepare(s);
        sites.add(s);
        // The ground shakes as the magma forces its way up.
        QuakeManager.get(level).startEarthquake(v.x, v.z, v.builds ? 6.4 : 5.4, random.nextDouble() * Math.PI, false);
        s.nextQuake = v.builds ? Volcano.BUILD_TICKS / 2 : 900;
        sync();
        return v;
    }

    /** Reads the ground over the mountain's footprint, and works out its shape there. */
    private void prepare(Site s) {
        Volcano v = s.v;
        for (int i = 0; i < s.size; i++) {
            for (int k = 0; k < s.size; k++) {
                int idx = i * s.size + k;
                int bx = s.x0 + k;
                int bz = s.z0 + i;
                double dx = bx + 0.5 - v.x;
                double dz = bz + 0.5 - v.z;
                double r = Math.hypot(dx, dz);
                s.dist[idx] = (float) r;
                boolean carveOnly = !v.builds;
                if (r >= v.baseRadius || carveOnly && r >= v.calderaRadius + 3.0 || !StormsConfig.SERVER.volcanoDamage.get()
                    || !LoadedChunks.has(level, bx >> 4, bz >> 4)) {
                    s.full[idx] = Float.NaN;
                    continue;
                }
                s.full[idx] = (float) v.profile(r, Math.atan2(dz, dx));
                int top = land.groundTop(bx, bz);
                s.top[idx] = (short) top;
                s.ground[idx] = (short) top;
                BlockState surf = level.getBlockState(new BlockPos(bx, top - 1, bz));
                s.surface[idx] = surf.getFluidState().isEmpty() ? surf : Blocks.SAND.defaultBlockState();
            }
        }
    }

    public void tick() {
        if (sites.isEmpty()) {
            if (!synced) {
                sync();
            }
            return;
        }
        long time = level.getGameTime();
        for (int i = sites.size() - 1; i >= 0; i--) {
            Site s = sites.get(i);
            Volcano v = s.v;
            Volcano.Phase before = v.phase;
            v.step(1, random, land);
            if (v.phase != before) {
                onPhase(s, before);
            }
            if (v.phase == Volcano.Phase.BUILDING || v.phase == Volcano.Phase.AWAKENING && !v.builds) {
                shape(s);
                if (v.phase == Volcano.Phase.BUILDING) {
                    liftEntities(s);
                }
            } else if (!s.awakened) {
                // Finish any columns still short of their height, then it's done.
                shape(s);
                s.awakened = true;
            }
            if (s.nextQuake > 0 && v.phaseTicks == s.nextQuake && v.phase != Volcano.Phase.DORMANT) {
                quake(s);
            }
            if (StormsConfig.SERVER.volcanoDamage.get()) {
                layFlows(s);
            }
            bombs(s, time);
            if (time % 5 == 0) {
                pyroclastic(s);
                flowHeat(s);
            }
            ashfall(s);
            if (v.done()) {
                coolCaldera(s);
                sites.remove(i);
            }
        }
        landBombs(time);
        if (time % SYNC_EVERY == 0) {
            sync();
        }
    }

    private void onPhase(Site s, Volcano.Phase before) {
        Volcano v = s.v;
        if (v.phase == Volcano.Phase.AWAKENING) {
            QuakeManager.get(level).startEarthquake(v.x, v.z, 5.6, random.nextDouble() * Math.PI, false);
            s.nextQuake = 0;
        } else if (v.phase == Volcano.Phase.ERUPTING) {
            // The blast as it opens up, heard for miles.
            for (ServerPlayer p : level.players()) {
                double dx = v.x - p.getX();
                double dz = v.z - p.getZ();
                double d = Math.hypot(dx, dz);
                if (d < 900) {
                    double k = Math.min(1.0, 40.0 / Math.max(1.0, d));
                    p.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(
                        net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.GENERIC_EXPLODE.value()),
                        SoundSource.WEATHER, p.getX() + dx * k, p.getY() + 10, p.getZ() + dz * k, 8.0F, 0.45F, random.nextLong()));
                }
            }
            s.nextQuake = 600 + random.nextInt(900);
        }
    }

    private void quake(Site s) {
        Volcano v = s.v;
        double m = v.phase == Volcano.Phase.BUILDING ? 6.0 : 3.8 + random.nextDouble() * 1.2;
        QuakeManager.get(level).startEarthquake(v.x + (random.nextDouble() - 0.5) * 40.0, v.z + (random.nextDouble() - 0.5) * 40.0, m,
            random.nextDouble() * Math.PI, false);
        s.nextQuake = v.phase == Volcano.Phase.ERUPTING ? v.phaseTicks + 600 + random.nextInt(900) : 0;
    }

    // ---- The mountain rising ------------------------------------------------------------------

    /** Raises (or, as the summit caves in, lowers) the columns furthest from their height. */
    private void shape(Site s) {
        Volcano v = s.v;
        double g = v.growth();
        int n = s.size * s.size;
        int budget = BUILD_BUDGET;
        int scanned = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (; scanned < n && budget > 0; scanned++) {
            int idx = (s.cursor + scanned) % n;
            float full = s.full[idx];
            if (Float.isNaN(full)) {
                continue;
            }
            double r = s.dist[idx];
            int bx = s.x0 + idx % s.size;
            int bz = s.z0 + idx / s.size;
            int cur = s.top[idx];
            int target;
            if (v.builds) {
                // On the level summit at the middle, on the land as it lies at the foot, and
                // never lower than the ground was.
                int ground = s.ground[idx];
                double base = Noise.lerp(Noise.smoothstep(0.25, 0.95, r / v.baseRadius), v.baseY, ground);
                target = (int) Math.round(base + v.grow(full, r, g));
                if (r >= v.calderaRadius + 3.0) {
                    target = Math.max(target, ground);
                }
            } else {
                // Blowing out a caldera in the top of a mountain that was there.
                target = Math.min(cur, v.baseY + (int) Math.round(full));
            }
            if (target > cur) {
                boolean first = !s.started.get(idx);
                if (first) {
                    clearAbove(bx, cur, bz, pos);
                    s.started.set(idx);
                }
                int to = Math.min(target, cur + 3);
                double f = full / Math.max(1.0, v.height());
                BlockState surf = surfaceFor(s, idx, r, f, g);
                boolean soil = surf.is(BlockTags.DIRT) || surf.is(Blocks.SAND);
                for (int y = cur; y < to - 1; y++) {
                    pos.set(bx, y, bz);
                    level.setBlock(pos, soil && to - 1 - y <= 3 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState(), FLAGS);
                }
                // The surface laid last time is buried now: soil or rock like the rest inside.
                pos.set(bx, cur - 1, bz);
                if (!first) {
                    level.setBlock(pos, soil && to - cur <= 3 ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState(), FLAGS);
                } else if (level.getBlockState(pos).is(Blocks.GRASS_BLOCK)) {
                    level.setBlock(pos, Blocks.DIRT.defaultBlockState(), FLAGS);
                }
                pos.set(bx, to - 1, bz);
                level.setBlock(pos, surf, FLAGS);
                budget -= to - cur + 1;
                s.top[idx] = (short) to;
            } else if (target < cur && (s.started.get(idx) || !v.builds)) {
                // The summit caving in: down to the caldera floor, its walls and the magma in it.
                int to = Math.max(target, cur - 4);
                for (int y = to; y < cur; y++) {
                    pos.set(bx, y, bz);
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
                }
                pos.set(bx, to - 1, bz);
                level.setBlock(pos, r < v.calderaRadius - 1.0 ? Blocks.MAGMA_BLOCK.defaultBlockState()
                    : random.nextBoolean() ? Blocks.BLACKSTONE.defaultBlockState() : Blocks.BASALT.defaultBlockState(), FLAGS);
                budget -= cur - to + 1;
                s.top[idx] = (short) to;
                s.started.set(idx);
            }
        }
        s.cursor = (s.cursor + scanned) % n;
    }

    /** The rock a column of the mountain is topped with: soil low down, bare rock and ash high up. */
    private BlockState surfaceFor(Site s, int idx, double r, double f, double g) {
        Volcano v = s.v;
        double n = Noise.fractal2(v.seed + 11, (s.x0 + idx % s.size) / 9.0, (s.z0 + idx / s.size) / 9.0);
        if (r < v.calderaRadius + 3.0) {
            return g >= 0.82 && r < v.calderaRadius - 1.0 ? Blocks.MAGMA_BLOCK.defaultBlockState()
                : n < 0.0 ? Blocks.BLACKSTONE.defaultBlockState() : Blocks.BASALT.defaultBlockState();
        }
        if (f > 0.72) {
            return n < -0.3 ? Blocks.TUFF.defaultBlockState() : n < 0.35 ? Blocks.BASALT.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState();
        }
        if (f > 0.42) {
            return n < -0.25 ? Blocks.TUFF.defaultBlockState() : n < 0.2 ? Blocks.ANDESITE.defaultBlockState()
                : n < 0.5 ? Blocks.STONE.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
        }
        BlockState orig = s.surface[idx] == null ? Blocks.GRASS_BLOCK.defaultBlockState() : s.surface[idx];
        if (!orig.isSolidRender()) {
            orig = Blocks.GRASS_BLOCK.defaultBlockState();
        }
        if (f > 0.18) {
            return n < -0.35 ? Blocks.GRAVEL.defaultBlockState() : n < 0.1 ? Blocks.COARSE_DIRT.defaultBlockState()
                : n < 0.35 ? Blocks.STONE.defaultBlockState() : orig;
        }
        return orig;
    }

    /** Knocks down what grows on a column before the ground heaves it up. */
    private void clearAbove(int bx, int top, int bz, BlockPos.MutableBlockPos pos) {
        for (int y = top; y < top + 24; y++) {
            pos.set(bx, y, bz);
            BlockState st = level.getBlockState(pos);
            if (st.isAir()) {
                if (y > top + 2) {
                    break;
                }
                continue;
            }
            if (st.is(BlockTags.LOGS) || st.is(BlockTags.LEAVES) || st.canBeReplaced() || st.is(Blocks.SNOW) || st.is(BlockTags.FLOWERS)
                || st.is(Blocks.BAMBOO) || st.is(Blocks.CACTUS) || st.is(Blocks.SUGAR_CANE)) {
                if (random.nextInt(14) == 0) {
                    level.destroyBlock(pos.immutable(), false);
                } else {
                    level.setBlock(pos, st.getFluidState().is(FluidTags.WATER) ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), FLAGS);
                }
            } else {
                break;
            }
        }
    }

    /** Once it's quiet, the magma floor of the caldera has cooled to rock. */
    private void coolCaldera(Site s) {
        Volcano v = s.v;
        if (!StormsConfig.SERVER.volcanoDamage.get()) {
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int r = (int) Math.ceil(v.calderaRadius);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int bx = (int) Math.floor(v.x) + dx;
                int bz = (int) Math.floor(v.z) + dz;
                if (dx * dx + dz * dz > r * r || !LoadedChunks.has(level, bx >> 4, bz >> 4)) {
                    continue;
                }
                pos.set(bx, land.groundTop(bx, bz) - 1, bz);
                if (level.getBlockState(pos).is(Blocks.MAGMA_BLOCK)) {
                    level.setBlock(pos, random.nextBoolean() ? Blocks.BASALT.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState(), FLAGS);
                }
            }
        }
    }

    /** Anything standing on the rising ground rides up with it, rather than being buried. */
    private void liftEntities(Site s) {
        Volcano v = s.v;
        AABB box = new AABB(v.x - v.baseRadius, level.getMinY(), v.z - v.baseRadius, v.x + v.baseRadius, level.getMaxY(), v.z + v.baseRadius);
        for (Entity e : level.getEntities((Entity) null, box, e -> e instanceof LivingEntity || e instanceof ItemEntity)) {
            int k = (int) Math.floor(e.getX()) - s.x0;
            int i = (int) Math.floor(e.getZ()) - s.z0;
            if (k < 0 || i < 0 || k >= s.size || i >= s.size) {
                continue;
            }
            int top = s.top[i * s.size + k];
            if (!Float.isNaN(s.full[i * s.size + k]) && e.getY() < top && e.getY() > top - 6) {
                e.teleportTo(e.getX(), top + 0.05, e.getZ());
                e.fallDistance = 0;
            }
        }
    }

    // ---- Lava flows ---------------------------------------------------------------------------

    /** Lays the rock of each flow as far as its front has crept. */
    private void layFlows(Site s) {
        for (Volcano.LavaFlow f : s.v.flows) {
            int to = (int) Math.floor(f.front);
            for (int i = s.laidTo[f.index] + 1; i <= to && i < f.count; i++) {
                layPoint(f, i);
                s.laidTo[f.index] = i;
            }
        }
    }

    private void layPoint(Volcano.LavaFlow f, int i) {
        double cx = f.xs[i];
        double cz = f.zs[i];
        double half = f.widths[i] * 0.5;
        int r = (int) Math.ceil(half);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean trees = false;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                double d = Math.hypot(dx, dz);
                if (d > half) {
                    continue;
                }
                int bx = (int) Math.floor(cx) + dx;
                int bz = (int) Math.floor(cz) + dz;
                long key = ((long) bx << 32) ^ (bz & 0xFFFFFFFFL);
                if (!LoadedChunks.has(level, bx >> 4, bz >> 4) || !laid.add(key)) {
                    continue;
                }
                int top = land.groundTop(bx, bz);
                // Burning away what grows there.
                for (int y = top; y < top + 20; y++) {
                    pos.set(bx, y, bz);
                    BlockState st = level.getBlockState(pos);
                    if (st.isAir()) {
                        if (y > top + 1) {
                            break;
                        }
                        continue;
                    }
                    if (st.is(BlockTags.LOGS) || st.is(BlockTags.LEAVES)) {
                        trees = true;
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
                    } else if (st.canBeReplaced() || st.is(BlockTags.FLOWERS) || st.is(Blocks.SNOW)
                        || st.is(ModBlocks.VOLCANIC_ASH.get())) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
                    } else {
                        break;
                    }
                }
                pos.set(bx, top - 1, bz);
                if (level.getFluidState(pos).is(FluidTags.WATER)) {
                    // Lava running into water: quenched to rock, in a burst of steam.
                    level.setBlock(pos, random.nextInt(3) == 0 ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.BASALT.defaultBlockState(), FLAGS);
                    if (random.nextInt(6) == 0) {
                        level.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 2.0F, 0.6F + random.nextFloat() * 0.3F);
                    }
                    continue;
                }
                // The ground under the flow becomes the rock it will cool to. The lava itself is drawn
                // over it, and burns whatever wades in.
                BlockState rock = random.nextInt(3) == 0 ? Blocks.BASALT.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState();
                level.setBlock(pos, rock, FLAGS);
            }
        }
        // The woods beside the flow catch fire from it.
        if (trees || i % 5 == 0) {
            double nx = i + 1 < f.count ? f.zs[i + 1] - cz : 0.0;
            double nz = i + 1 < f.count ? cx - f.xs[i + 1] : 1.0;
            double len = Math.max(1e-3, Math.hypot(nx, nz));
            double side = (half + 3.0) * (random.nextBoolean() ? 1 : -1);
            FireManager.get(level).ignite(cx + nx / len * side, cz + nz / len * side);
        }
        if (trees) {
            FireManager.get(level).ignite(cx, cz);
        }
    }

    /** Anything wading into a flow burns. */
    private void flowHeat(Site s) {
        for (Volcano.LavaFlow f : s.v.flows) {
            if (f.stoppedFor > Volcano.COOL_TICKS) {
                continue;
            }
            int to = Math.min(f.count - 1, (int) f.front);
            for (int i = 0; i <= to; i += 3) {
                double half = f.widths[i] * 0.5;
                AABB box = new AABB(f.xs[i] - half, f.ys[i] - 1.0, f.zs[i] - half, f.xs[i] + half, f.ys[i] + 3.0, f.zs[i] + half);
                for (Entity e : level.getEntities((Entity) null, box, e -> e instanceof LivingEntity && !e.fireImmune())) {
                    e.igniteForSeconds(8.0F);
                    e.hurt(level.damageSources().lava(), 4.0F);
                }
            }
        }
    }

    // ---- Lava bombs ---------------------------------------------------------------------------

    private void bombs(Site s, long time) {
        Volcano v = s.v;
        for (double[] vel : v.bombsAt(v.age)) {
            double[] at = v.landing(vel, land);
            impacts.add(new double[]{time + at[3], at[0], at[1], at[2], v.id});
        }
    }

    private void landBombs(long time) {
        boolean damage = StormsConfig.SERVER.volcanoDamage.get();
        int n = 0;
        while (!impacts.isEmpty() && impacts.peek()[0] <= time && n++ < 40) {
            double[] b = impacts.poll();
            int bx = (int) Math.floor(b[1]);
            int bz = (int) Math.floor(b[3]);
            if (!LoadedChunks.has(level, bx >> 4, bz >> 4)) {
                continue;
            }
            int top = land.groundTop(bx, bz);
            BlockPos at = new BlockPos(bx, top, bz);
            AABB box = new AABB(at).inflate(2.5);
            for (Entity e : level.getEntities((Entity) null, box, e -> e instanceof LivingEntity && !e.fireImmune())) {
                e.igniteForSeconds(6.0F);
                e.hurt(level.damageSources().lava(), 6.0F);
            }
            if (random.nextInt(4) == 0) {
                level.playSound(null, at, SoundEvents.LAVA_POP, SoundSource.BLOCKS, 3.0F, 0.5F + random.nextFloat() * 0.4F);
            }
            if (!damage) {
                continue;
            }
            BlockState ground = level.getBlockState(at.below());
            if (random.nextInt(3) == 0 && !ground.isAir() && ground.getDestroySpeed(level, at.below()) >= 0 && ground.getFluidState().isEmpty()) {
                // The bomb's crust, cooled black where it landed.
                level.setBlock(at.below(), Blocks.BLACKSTONE.defaultBlockState(), FLAGS);
            }
            if (random.nextInt(3) == 0) {
                FireManager.get(level).ignite(b[1], b[3]);
            }
        }
        if (impacts.size() > 4000) {
            impacts.clear();
        }
    }

    // ---- Pyroclastic flows ---------------------------------------------------------------------

    private void pyroclastic(Site s) {
        Volcano v = s.v;
        for (Volcano.Pyroclastic p : v.pyroclastic) {
            double t = v.age - p.start;
            double front = p.front(t);
            double back = Math.max(v.calderaRadius, front - 45.0);
            double reach = front + 6.0;
            AABB box = new AABB(v.x - reach, v.baseY - 20, v.z - reach, v.x + reach, v.summitY + 30, v.z + reach);
            for (Entity e : level.getEntities((Entity) null, box, e -> e instanceof LivingEntity && !e.fireImmune())) {
                double dx = e.getX() - v.x;
                double dz = e.getZ() - v.z;
                double d = Math.hypot(dx, dz);
                double off = Math.abs(Math.atan2(Math.sin(Math.atan2(dz, dx) - p.angle), Math.cos(Math.atan2(dz, dx) - p.angle)));
                if (d >= back && d <= reach && off < p.spread + 4.0 / Math.max(10.0, d)) {
                    e.igniteForSeconds(10.0F);
                    e.hurt(level.damageSources().inFire(), 3.0F);
                }
            }
            if (t < p.reach / p.speed && StormsConfig.SERVER.volcanoDamage.get()) {
                // The searing cloud sets the woods alight and leaves ash where it passed.
                for (int k = 0; k < 3; k++) {
                    double a = p.angle + (random.nextDouble() - 0.5) * 2.0 * p.spread;
                    double d = front - random.nextDouble() * 20.0;
                    double x = v.x + Math.cos(a) * d;
                    double z = v.z + Math.sin(a) * d;
                    if (random.nextInt(4) == 0) {
                        FireManager.get(level).ignite(x, z);
                    }
                    addAsh((int) Math.floor(x), (int) Math.floor(z), 3);
                }
            }
        }
    }

    // ---- Ash fall ------------------------------------------------------------------------------

    private void ashfall(Site s) {
        Volcano v = s.v;
        double density = v.ashCloudDensity();
        if (!StormsConfig.SERVER.volcanoDamage.get() || density < 0.2 || v.phase == Volcano.Phase.DORMANT) {
            return;
        }
        double radius = Math.min(260.0, v.ashCloudRadius());
        double heading = StormManager.get(level).prevailingHeading();
        int n = (int) (14 * density);
        for (int k = 0; k < n; k++) {
            double r = Math.sqrt(random.nextDouble()) * radius;
            double a = random.nextDouble() * Math.PI * 2.0;
            double x = v.x + Math.cos(a) * r + Math.cos(heading) * r * 0.35;
            double z = v.z + Math.sin(a) * r + Math.sin(heading) * r * 0.35;
            int most = 1 + (int) Math.round(5.0 * Math.max(0.0, 1.0 - r / 160.0));
            addAsh((int) Math.floor(x), (int) Math.floor(z), most);
        }
    }

    /** Adds a layer of ash to the top of a column, up to {@code most} layers deep. */
    private void addAsh(int bx, int bz, int most) {
        if (!LoadedChunks.has(level, bx >> 4, bz >> 4)) {
            return;
        }
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
        BlockPos at = new BlockPos(bx, top, bz);
        BlockState here = level.getBlockState(at);
        BlockState below = level.getBlockState(at.below());
        BlockState ash = ModBlocks.VOLCANIC_ASH.get().defaultBlockState();
        if (below.is(ModBlocks.VOLCANIC_ASH.get())) {
            int layers = below.getValue(SnowLayerBlock.LAYERS);
            if (layers < Math.min(8, most)) {
                level.setBlock(at.below(), below.setValue(SnowLayerBlock.LAYERS, layers + 1), FLAGS);
            }
            return;
        }
        if (!below.getFluidState().isEmpty() || below.is(Blocks.MAGMA_BLOCK) || !below.isFaceSturdy(level, at.below(), Direction.UP)) {
            return;
        }
        if (here.isAir() || here.canBeReplaced() && here.getFluidState().isEmpty()) {
            level.setBlock(at, ash, FLAGS);
        }
    }

    // ---- Sync ---------------------------------------------------------------------------------

    private VolcanoSyncPayload payload() {
        List<Volcano> vs = new ArrayList<>(sites.size());
        List<Double> wx = new ArrayList<>(sites.size());
        List<Double> wz = new ArrayList<>(sites.size());
        double heading = StormManager.get(level).prevailingHeading();
        for (Site s : sites) {
            vs.add(s.v);
            wx.add(Math.cos(heading) * 6.0);
            wz.add(Math.sin(heading) * 6.0);
        }
        return new VolcanoSyncPayload(vs, wx, wz);
    }

    private void sync() {
        VolcanoSyncPayload p = payload();
        for (ServerPlayer player : level.players()) {
            PacketDistributor.sendToPlayer(player, p);
        }
        synced = sites.isEmpty();
    }

    public void syncTo(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, payload());
    }

    // ---- The land, as the model sees it ---------------------------------------------------------

    private final class Land implements Volcano.Terrain {
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        /**
         * The top of the ground (first air above it), under any trees and plants, and held up from
         * below: under a floating island, or an overhang with open air beneath it, it's the ground
         * beneath that. A cave inside a hill doesn't count: its air is closed in, so the hill stands.
         */
        int groundTop(int x, int z) {
            int y = treeless(x, z, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z));
            for (int k = 0; k < 3; k++) {
                int below = groundUnderGap(x, z, y);
                if (below < 0) {
                    break;
                }
                y = treeless(x, z, below);
            }
            return y;
        }

        private int treeless(int x, int z, int y) {
            int floor = level.getMinY();
            while (y > floor + 1) {
                pos.set(x, y - 1, z);
                BlockState st = level.getBlockState(pos);
                if (st.is(BlockTags.LOGS) || st.is(BlockTags.LEAVES) || st.is(Blocks.BAMBOO) || st.is(Blocks.CACTUS)) {
                    y--;
                } else {
                    break;
                }
            }
            return y;
        }

        /**
         * If the solid at the top of a column stands over a gap of air that's open to the sky round
         * about, the top of the ground under the gap; otherwise -1.
         */
        private int groundUnderGap(int x, int z, int top) {
            int floor = Math.max(level.getMinY() + 2, level.getSeaLevel() - 24);
            int solid = 0;
            int run = 0;
            for (int y = top - 1; y > floor; y--) {
                pos.set(x, y, z);
                if (open(pos)) {
                    if (++run < 4) {
                        continue;
                    }
                    if (!openAround(x, z, y + 1)) {
                        // A cave: the ground above it is ground.
                        return -1;
                    }
                    int g = y;
                    while (g > floor) {
                        pos.set(x, g - 1, z);
                        if (!open(pos)) {
                            break;
                        }
                        g--;
                    }
                    return g;
                }
                run = 0;
                if (++solid > 48) {
                    // Solid a long way down: real ground.
                    return -1;
                }
            }
            return -1;
        }

        /** Air, or something hanging in it you could pass through: vines, cobwebs, plants. */
        private boolean open(BlockPos p) {
            BlockState st = level.getBlockState(p);
            return st.isAir() || st.getFluidState().isEmpty() && st.getCollisionShape(level, p).isEmpty();
        }

        /** Whether the air at a height runs clear sideways from a column to land lower than it. */
        private boolean openAround(int x, int z, int y) {
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (int d = 0; d < 8; d++) {
                double a = d * Math.PI / 4.0;
                for (int r = 1; r <= 32; r++) {
                    int ax = x + (int) Math.round(Math.cos(a) * r);
                    int az = z + (int) Math.round(Math.sin(a) * r);
                    if (!LoadedChunks.has(level, ax >> 4, az >> 4)) {
                        break;
                    }
                    p.set(ax, y, az);
                    if (!open(p)) {
                        break;
                    }
                    if (level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ax, az) <= y) {
                        return true;
                    }
                }
            }
            return false;
        }

        @Override
        public double height(int x, int z) {
            if (!LoadedChunks.has(level, x >> 4, z >> 4)) {
                return level.getMaxY();
            }
            return groundTop(x, z);
        }

        @Override
        public boolean water(int x, int z) {
            if (!LoadedChunks.has(level, x >> 4, z >> 4)) {
                return false;
            }
            pos.set(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1, z);
            return level.getFluidState(pos).is(FluidTags.WATER);
        }
    }
}
