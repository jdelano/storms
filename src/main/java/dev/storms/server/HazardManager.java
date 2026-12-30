package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.block.MeteoriteBlock;
import dev.storms.network.HazardSyncPayload;
import dev.storms.registry.ModBlocks;
import dev.storms.sim.Earthquake;
import dev.storms.sim.Meteor;
import dev.storms.sim.Sinkhole;
import dev.storms.sim.Slide;
import dev.storms.sim.Tsunami;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

/**
 * Meteors, landslides, avalanches and sinkholes in one dimension, and what they do to the world:
 * a meteor blasting out its crater, knocking down and burning what's around and setting off an
 * earthquake (or a tsunami, out at sea); a landslide or an avalanche tearing material off a
 * slope and piling it up at the bottom; a sinkhole swallowing the ground. Landslides and
 * avalanches also start on their own near strong earthquakes and big impacts, in heavy rain on
 * steep ground and in blizzards on snowy slopes.
 *
 * <p>None of these are saved: one under way when the world closes is over when it opens, though
 * whatever was changed stays changed.
 */
public final class HazardManager {
    private static final Map<ServerLevel, HazardManager> MANAGERS = new WeakHashMap<>();
    private static final int FLAGS = Block.UPDATE_CLIENTS;
    /** Blocks changed at most each tick, across everything carving the land. */
    private static final int BUDGET = 3500;
    private static final int MAX_FALLING = 70;

    private final ServerLevel level;
    private final List<Meteor> meteors = new ArrayList<>();
    private final List<Slide> slides = new ArrayList<>();
    private final List<Sinkhole> sinkholes = new ArrayList<>();
    private final List<Crater> craters = new ArrayList<>();
    private final List<SlideWork> slideWork = new ArrayList<>();
    private final List<HoleWork> holeWork = new ArrayList<>();
    private final Set<Integer> seenQuakes = new HashSet<>();
    private final Random random = new Random();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private int nextId = 1;
    private boolean dirty;
    private boolean synced = true;
    private int budget;

    private HazardManager(ServerLevel level) {
        this.level = level;
    }

    public static HazardManager get(ServerLevel level) {
        return MANAGERS.computeIfAbsent(level, HazardManager::new);
    }

    public static @Nullable HazardManager existing(ServerLevel level) {
        return MANAGERS.get(level);
    }

    public static void forget(ServerLevel level) {
        MANAGERS.remove(level);
    }

    public List<Meteor> meteors() {
        return meteors;
    }

    public List<Slide> slides() {
        return slides;
    }

    public List<Sinkhole> sinkholes() {
        return sinkholes;
    }

    public int count() {
        return meteors.size() + slides.size() + sinkholes.size();
    }

    /** Ends everything at once. What was changed stays changed. */
    public void clear() {
        meteors.clear();
        slides.clear();
        sinkholes.clear();
        craters.clear();
        slideWork.clear();
        holeWork.clear();
        sync();
    }

    // ---- Starting them -------------------------------------------------------------------------

    /** Sends a meteor of a given diameter down onto a spot, with fragments if it's big. */
    public Meteor meteor(double x, double z, double size) {
        double bearing = random.nextDouble() * Math.PI * 2.0;
        double elevation = Math.toRadians(25.0 + random.nextDouble() * 25.0);
        Meteor m = spawnMeteor(x, z, size, bearing, elevation, 0, false);
        for (int i = 0; i < m.fragments(); i++) {
            double[] f = m.fragment(i);
            Meteor frag = spawnMeteor(x + f[0], z + f[1], f[2], bearing + (random.nextDouble() - 0.5) * 0.05, elevation, -(3 + random.nextInt(20)),
                true);
            frag.fragment = true;
        }
        sync();
        return m;
    }

    private Meteor spawnMeteor(double x, double z, double size, double bearing, double elevation, int age, boolean fragment) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        // Load where it will land, to know what's there.
        level.getChunk(bx >> 4, bz >> 4);
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
        pos.set(bx, top - 1, bz);
        // At sea: deep water, even under sea ice.
        boolean ocean = waterDepth(bx, top - 1, bz) >= 4;
        int y = ocean ? top : groundTop(bx, bz);
        Meteor m = new Meteor(nextId++, random.nextLong(), size, x, y, z, bearing, elevation);
        m.ocean = ocean;
        m.age = age;
        m.fragment = fragment;
        meteors.add(m);
        return m;
    }

    /**
     * Starts a landslide or an avalanche on the steepest slope near a spot that can make one:
     * steep enough, and for an avalanche, under snow. Returns null if there's none.
     */
    public @Nullable Slide slide(Slide.Kind kind, double x, double z) {
        double need = kind == Slide.Kind.AVALANCHE ? 0.55 : 0.7;
        List<double[]> candidates = new ArrayList<>();
        for (int dx = -56; dx <= 56; dx += 2) {
            for (int dz = -56; dz <= 56; dz += 2) {
                if (dx * dx + dz * dz > 56 * 56) {
                    continue;
                }
                int bx = (int) Math.floor(x) + dx;
                int bz = (int) Math.floor(z) + dz;
                if (!LoadedChunks.has(level, (bx - 4) >> 4, (bz - 4) >> 4) || !LoadedChunks.has(level, (bx + 4) >> 4, (bz + 4) >> 4)) {
                    continue;
                }
                int h = groundTop(bx, bz);
                double steep = steepness(bx, h, bz);
                if (steep < need || kind == Slide.Kind.AVALANCHE && !snowy(bx, h, bz)) {
                    continue;
                }
                // Higher up and steeper is better: more to come down, further to go.
                candidates.add(new double[]{steep * 10.0 + h * 0.2 - Math.hypot(dx, dz) * 0.05, bx, bz});
            }
        }
        candidates.sort((p, q) -> Double.compare(q[0], p[0]));
        // The best few, until one makes a proper run: a slope can end in a hollow.
        for (int c = 0; c < Math.min(8, candidates.size()); c++) {
            int sx = (int) candidates.get(c)[1];
            int sz = (int) candidates.get(c)[2];
            // Up to the top of the slope, where it breaks away (but not onto the flat above it).
            for (int k = 0; k < 10; k++) {
                int here = groundTop(sx, sz);
                int bestH = here;
                int nx = sx;
                int nz = sz;
                for (int d = 0; d < 8; d++) {
                    double a2 = d * Math.PI / 4.0;
                    int ax = sx + (int) Math.round(Math.cos(a2) * 2.0);
                    int az = sz + (int) Math.round(Math.sin(a2) * 2.0);
                    int h = groundTop(ax, az);
                    if (h > bestH && h - here <= 6 && steepness(ax, h, az) >= need * 0.8 && (kind != Slide.Kind.AVALANCHE || snowy(ax, h, az))) {
                        bestH = h;
                        nx = ax;
                        nz = az;
                    }
                }
                if (nx == sx && nz == sz) {
                    break;
                }
                sx = nx;
                sz = nz;
            }
            double width = kind == Slide.Kind.AVALANCHE ? 12.0 + random.nextDouble() * 12.0 : 7.0 + random.nextDouble() * 6.0;
            Slide s = new Slide(nextId++, random.nextLong(), kind, width);
            s.trace(sx + 0.5, sz + 0.5, land);
            if (s.count >= 12) {
                slides.add(s);
                slideWork.add(new SlideWork(s));
                sync();
                return s;
            }
        }
        return null;
    }

    /** How steep the ground falls away from a column, the steepest way: drop per block over three. */
    private double steepness(int x, int h, int z) {
        double steep = 0.0;
        for (int k = 0; k < 4; k++) {
            int ox = k == 0 ? 3 : k == 1 ? -3 : 0;
            int oz = k == 2 ? 3 : k == 3 ? -3 : 0;
            steep = Math.max(steep, (h - groundTop(x + ox, z + oz)) / 3.0);
        }
        return steep;
    }

    /** Opens a sinkhole of a given radius at a spot. */
    public @Nullable Sinkhole sinkhole(double x, double z, double radius) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        if (!LoadedChunks.has(level, bx >> 4, bz >> 4)) {
            return null;
        }
        int top = groundTop(bx, bz);
        Sinkhole h = new Sinkhole(nextId++, random.nextLong(), bx + 0.5, bz + 0.5, top, radius);
        if (top - h.depth < level.getMinY() + 4) {
            return null;
        }
        h.flooded = top - h.depth < level.getSeaLevel() - 1;
        sinkholes.add(h);
        holeWork.add(new HoleWork(h));
        sync();
        return h;
    }

    // ---- Each tick ---------------------------------------------------------------------------

    public void tick() {
        budget = BUDGET;
        long time = level.getGameTime();
        if (time % 100 == 0) {
            quakeTriggers();
        }
        if (time % 200 == 0) {
            naturally();
        }
        if (count() == 0 && craters.isEmpty() && holeWork.isEmpty()) {
            if (!synced) {
                sync();
            }
            return;
        }
        for (int i = meteors.size() - 1; i >= 0; i--) {
            Meteor m = meteors.get(i);
            m.age++;
            if (m.age == Meteor.FALL_TICKS) {
                impact(m);
            }
            if (m.done()) {
                meteors.remove(i);
                dirty = true;
            }
        }
        for (int i = craters.size() - 1; i >= 0; i--) {
            if (carve(craters.get(i))) {
                craters.remove(i);
            }
        }
        for (int i = slides.size() - 1; i >= 0; i--) {
            Slide s = slides.get(i);
            s.step(1);
            if (s.done()) {
                slides.remove(i);
                dirty = true;
            }
        }
        for (int i = slideWork.size() - 1; i >= 0; i--) {
            if (work(slideWork.get(i))) {
                slideWork.remove(i);
            }
        }
        for (int i = sinkholes.size() - 1; i >= 0; i--) {
            Sinkhole h = sinkholes.get(i);
            h.age++;
            if (h.age == Sinkhole.CRACK_TICKS) {
                level.playSound(null, BlockPos.containing(h.x, h.surfaceY, h.z), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS,
                    (float) (2.0 + h.radius * 0.3), 0.45F);
            }
            if (h.done()) {
                sinkholes.remove(i);
                dirty = true;
            }
        }
        for (int i = holeWork.size() - 1; i >= 0; i--) {
            if (work(holeWork.get(i))) {
                holeWork.remove(i);
            }
        }
        if (dirty || time % 10 == 0) {
            sync();
            dirty = false;
        }
    }

    // ---- Meteors ------------------------------------------------------------------------------

    /** The crater a meteor is blasting out, column by column. */
    private static final class Crater {
        final Meteor m;
        final int x0;
        final int z0;
        final int size;
        final float[] delta;
        final short[] ground;
        int cursor;
        boolean meteorite;

        Crater(Meteor m) {
            this.m = m;
            int r = (int) Math.ceil(m.craterRadius() * 1.75);
            this.size = 2 * r + 1;
            this.x0 = (int) Math.floor(m.x) - r;
            this.z0 = (int) Math.floor(m.z) - r;
            this.delta = new float[size * size];
            this.ground = new short[size * size];
        }
    }

    private void impact(Meteor m) {
        dirty = true;
        boolean damage = StormsConfig.SERVER.meteorDamage.get();
        int bx = (int) Math.floor(m.x);
        int bz = (int) Math.floor(m.z);
        // The ground shakes for miles.
        if (!m.fragment || m.size >= 1.5) {
            QuakeManager.get(level).startEarthquake(m.x, m.z, m.magnitude(), random.nextDouble() * Math.PI, false);
        }
        blast(m);
        if (m.ocean) {
            if (m.size >= 4.0 && StormsConfig.SERVER.tsunamis.get()) {
                QuakeManager.get(level).startTsunami(m.x, m.z, Math.min(Tsunami.MAX_HEIGHT, 1.6 * m.size));
            }
            return;
        }
        if (damage && LoadedChunks.has(level, bx >> 4, bz >> 4)) {
            Crater c = new Crater(m);
            for (int i = 0; i < c.size; i++) {
                for (int k = 0; k < c.size; k++) {
                    int idx = i * c.size + k;
                    int x = c.x0 + k;
                    int z = c.z0 + i;
                    double dx = x + 0.5 - m.x;
                    double dz = z + 0.5 - m.z;
                    double r = Math.hypot(dx, dz);
                    if (r > m.craterRadius() * 1.75 || !LoadedChunks.has(level, x >> 4, z >> 4)
                        || dev.storms.weather.ChunkWeather.isShielded(level, new BlockPos(x, level.getSeaLevel(), z))) {
                        c.delta[idx] = Float.NaN;
                        continue;
                    }
                    c.delta[idx] = (float) m.profile(r, Math.atan2(dz, dx));
                    c.ground[idx] = (short) groundTop(x, z);
                }
            }
            craters.add(c);
        }
        // Its heat sets the land alight all around.
        int fires = 5 + (int) (m.size * 2.0);
        for (int k = 0; k < fires; k++) {
            double a = random.nextDouble() * Math.PI * 2.0;
            double r = m.craterRadius() * 0.9 + random.nextDouble() * (m.fireRadius() - m.craterRadius() * 0.9);
            FireManager.get(level).ignite(m.x + Math.cos(a) * r, m.z + Math.sin(a) * r);
        }
        // The shock can bring down slopes nearby.
        if (m.size >= 2.0) {
            triggerSlides(m.x, m.z, m.blastRadius() * 1.5, Math.min(0.9, m.size / 8.0));
        }
    }

    /** Hurts, throws back and sets alight whatever's caught in the blast. */
    private void blast(Meteor m) {
        double radius = m.blastRadius() * (m.ocean ? 0.6 : 1.0);
        AABB box = new AABB(m.x - radius, m.y - radius * 0.5, m.z - radius, m.x + radius, m.y + radius, m.z + radius);
        for (Entity e : level.getEntities((Entity) null, box, e -> e instanceof LivingEntity || e instanceof ItemEntity)) {
            double dx = e.getX() - m.x;
            double dy = e.getY() - m.y;
            double dz = e.getZ() - m.z;
            double d = Math.sqrt(dx * dx + dy * dy * 0.5 + dz * dz);
            double f = 1.0 - d / radius;
            if (f <= 0.0) {
                continue;
            }
            double push = f * Math.min(3.0, 0.8 + 0.25 * m.size);
            double h = Math.max(0.5, Math.hypot(dx, dz));
            e.push(dx / h * push, 0.35 * f + 0.1, dz / h * push);
            e.hurtMarked = true;
            if (e instanceof LivingEntity && !e.isInvulnerable()) {
                e.hurt(level.damageSources().explosion(null, null), (float) ((6.0 + 14.0 * m.size) * f * f));
                if (d < m.fireRadius() * 0.5 && !e.fireImmune()) {
                    e.igniteForSeconds((float) (4.0 + 6.0 * f));
                }
            }
        }
    }

    /** Blasts out the next part of a crater. Returns true once it's done. */
    private boolean carve(Crater c) {
        Meteor m = c.m;
        int n = c.size * c.size;
        while (c.cursor < n && budget > 0) {
            int idx = c.cursor++;
            float delta = c.delta[idx];
            if (Float.isNaN(delta)) {
                continue;
            }
            int x = c.x0 + idx % c.size;
            int z = c.z0 + idx / c.size;
            int ground = c.ground[idx];
            int target = ground + Math.round(delta);
            double r = Math.hypot(x + 0.5 - m.x, z + 0.5 - m.z);
            budget -= clearAbove(x, ground, z, 26);
            if (target < ground) {
                for (int y = target; y < ground; y++) {
                    pos.set(x, y, z);
                    BlockState st = level.getBlockState(pos);
                    if (st.getDestroySpeed(level, pos) >= 0.0F && !st.hasBlockEntity()) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
                    }
                }
                pos.set(x, target - 1, z);
                if (level.getBlockState(pos).getDestroySpeed(level, pos) >= 0.0F) {
                    double inner = r / m.craterRadius();
                    level.setBlock(pos, inner < 0.55 ? scorched(x, z) : wall(x, z), FLAGS);
                }
                budget -= ground - target + 1;
            } else if (target > ground) {
                // The rim, and the ejecta thrown out over the land around.
                for (int y = ground; y < target; y++) {
                    pos.set(x, y, z);
                    BlockState here = level.getBlockState(pos);
                    if (here.isAir() || here.canBeReplaced()) {
                        level.setBlock(pos, y == target - 1 ? ejectaTop(x, z) : ejecta(x, z, y), FLAGS);
                    }
                }
                budget -= target - ground;
            } else if (random.nextInt(3) > 0) {
                pos.set(x, ground - 1, z);
                if (level.getBlockState(pos).is(BlockTags.DIRT)) {
                    level.setBlock(pos, random.nextBoolean() ? Blocks.COARSE_DIRT.defaultBlockState() : Blocks.GRAVEL.defaultBlockState(), FLAGS);
                }
            }
        }
        if (c.cursor >= n && !c.meteorite) {
            c.meteorite = true;
            placeMeteorite(c);
            return true;
        }
        return false;
    }

    /** The meteorite itself, still glowing hot, half buried in the crater's floor. */
    private void placeMeteorite(Crater c) {
        Meteor m = c.m;
        int bx = (int) Math.floor(m.x);
        int bz = (int) Math.floor(m.z);
        int floor = groundTop(bx, bz) - 1;
        double rr = Math.max(0.2, m.size * 0.3);
        int r = (int) Math.ceil(rr);
        BlockState hot = ModBlocks.METEORITE.get().defaultBlockState().setValue(MeteoriteBlock.HOT, true);
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dy * dy + dz * dz > rr * rr + 0.3) {
                        continue;
                    }
                    pos.set(bx + dx, floor + dy, bz + dz);
                    if (level.getBlockState(pos).getDestroySpeed(level, pos) >= 0.0F) {
                        level.setBlock(pos, hot, FLAGS);
                    }
                }
            }
        }
    }

    /** Rock in patches, as it lies, not a checkerboard: smooth noise picks the kind. */
    private static double patch(int x, int z, long salt) {
        return dev.storms.physics.Noise.fractal2(salt, x / 5.5, z / 5.5);
    }

    /** The crater's floor: rock melted and scorched by the impact. */
    private BlockState scorched(int x, int z) {
        double n = patch(x, z, 71);
        return n < -0.2 ? Blocks.BLACKSTONE.defaultBlockState() : n < 0.25 ? Blocks.BASALT.defaultBlockState()
            : n < 0.55 ? Blocks.TUFF.defaultBlockState() : Blocks.SMOOTH_BASALT.defaultBlockState();
    }

    /** The crater's walls: shattered bedrock. */
    private BlockState wall(int x, int z) {
        double n = patch(x, z, 72);
        return n < -0.15 ? Blocks.STONE.defaultBlockState() : n < 0.2 ? Blocks.TUFF.defaultBlockState()
            : n < 0.45 ? Blocks.GRAVEL.defaultBlockState() : Blocks.COBBLESTONE.defaultBlockState();
    }

    /** Ejecta: the rubble thrown out of the crater, mostly earth near the surface, rock lower. */
    private BlockState ejecta(int x, int z, int y) {
        double n = patch(x, z, 73);
        return n < 0.1 ? Blocks.DIRT.defaultBlockState() : n < 0.4 ? Blocks.STONE.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
    }

    private BlockState ejectaTop(int x, int z) {
        double n = patch(x, z, 74);
        return n < -0.1 ? Blocks.COARSE_DIRT.defaultBlockState() : n < 0.2 ? Blocks.DIRT.defaultBlockState()
            : n < 0.45 ? Blocks.GRAVEL.defaultBlockState() : Blocks.COBBLESTONE.defaultBlockState();
    }

    // ---- Landslides and avalanches ------------------------------------------------------------------

    /** What a slide has torn away so far, to lay down where it stops. */
    private static final class SlideWork {
        final Slide s;
        int doneTo = -1;
        int soil;
        int rock;
        int gravel;
        int sand;
        int snow;
        double thickness = -1.0;
        final Set<Long> touched = new HashSet<>();

        SlideWork(Slide s) {
            this.s = s;
        }

        int total() {
            return soil + rock + gravel + sand + snow;
        }
    }

    /** Works the land as far as the slide's front has got. Returns true once it's over. */
    private boolean work(SlideWork w) {
        Slide s = w.s;
        boolean damage = StormsConfig.SERVER.slideDamage.get();
        int to = (int) Math.floor(s.front);
        while (w.doneTo < to && budget > 0) {
            int i = ++w.doneTo;
            if (damage) {
                if (s.eroding(i)) {
                    erode(w, i);
                } else {
                    deposit(w, i);
                }
            }
        }
        if (level.getGameTime() % 2 == 0 && s.moving()) {
            sweep(s);
        }
        return !s.moving() && w.doneTo >= s.count - 1;
    }

    private void erode(SlideWork w, int i) {
        Slide s = w.s;
        double half = s.widths[i] * 0.5;
        int r = (int) Math.ceil(half);
        int cx = (int) Math.floor(s.xs[i]);
        int cz = (int) Math.floor(s.zs[i]);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                double d = Math.hypot(dx, dz);
                if (d > half) {
                    continue;
                }
                int x = cx + dx;
                int z = cz + dz;
                long key = ((long) x << 32) ^ (z & 0xFFFFFFFFL);
                if (!w.touched.add(key) || !LoadedChunks.has(level, x >> 4, z >> 4)) {
                    continue;
                }
                int top = groundTop(x, z);
                // Trees are snapped and swept away.
                budget -= clearAbove(x, top, z, 24);
                double q = d / half;
                if (s.kind == Slide.Kind.AVALANCHE) {
                    for (int k = 0; k < 4; k++) {
                        pos.set(x, top - 1 - k, z);
                        BlockState st = level.getBlockState(pos);
                        if (st.is(Blocks.SNOW)) {
                            w.snow += st.getValue(SnowLayerBlock.LAYERS) >= 4 ? 1 : 0;
                        } else if (st.is(Blocks.SNOW_BLOCK) || st.is(Blocks.POWDER_SNOW)) {
                            w.snow++;
                        } else {
                            break;
                        }
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
                        budget--;
                    }
                    // A snow layer lying on top of the ground at the column.
                    pos.set(x, top, z);
                    if (level.getBlockState(pos).is(Blocks.SNOW)) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
                    }
                } else {
                    int depth = 1 + (int) Math.round(2.6 * (1.0 - q * q));
                    for (int k = 0; k < depth; k++) {
                        pos.set(x, top - 1 - k, z);
                        BlockState st = level.getBlockState(pos);
                        if (st.isAir() || !st.getFluidState().isEmpty() || st.hasBlockEntity() || st.getDestroySpeed(level, pos) < 0.0F
                            || st.getDestroySpeed(level, pos) > 4.0F) {
                            break;
                        }
                        if (st.is(BlockTags.DIRT) || st.is(Blocks.CLAY) || st.is(Blocks.MUD) || st.is(Blocks.SNOW_BLOCK)) {
                            w.soil++;
                        } else if (st.is(Blocks.GRAVEL)) {
                            w.gravel++;
                        } else if (st.is(BlockTags.SAND)) {
                            w.sand++;
                        } else {
                            w.rock++;
                        }
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
                        budget--;
                    }
                }
            }
        }
    }

    private void deposit(SlideWork w, int i) {
        Slide s = w.s;
        if (w.thickness < 0.0) {
            // Spread what came down over the ground where it stops.
            double area = 0.0;
            for (int k = i; k < s.count; k++) {
                area += s.widths[k] * 0.7;
            }
            w.thickness = Math.max(1.0, Math.min(s.kind == Slide.Kind.AVALANCHE ? 6.0 : 5.0, w.total() / Math.max(1.0, area)));
        }
        if (w.total() <= 0) {
            return;
        }
        double half = s.widths[i] * 0.5 * 1.15;
        int r = (int) Math.ceil(half);
        int cx = (int) Math.floor(s.xs[i]);
        int cz = (int) Math.floor(s.zs[i]);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                double d = Math.hypot(dx, dz);
                if (d > half || w.total() <= 0) {
                    continue;
                }
                int x = cx + dx;
                int z = cz + dz;
                long key = ((long) x << 32) ^ (z & 0xFFFFFFFFL);
                if (!w.touched.add(key) || !LoadedChunks.has(level, x >> 4, z >> 4)) {
                    continue;
                }
                int top = groundTop(x, z);
                budget -= clearAbove(x, top, z, 6);
                pos.set(x, top - 1, z);
                if (!level.getFluidState(pos).isEmpty()) {
                    continue;
                }
                double q = d / half;
                int layers = (int) Math.round(w.thickness * (1.0 - q * q) + random.nextDouble() * 0.8);
                for (int k = 0; k < layers && w.total() > 0; k++) {
                    pos.set(x, top + k, z);
                    BlockState here = level.getBlockState(pos);
                    if (!here.isAir() && !here.canBeReplaced()) {
                        break;
                    }
                    level.setBlock(pos, take(w, k == layers - 1), FLAGS);
                    budget--;
                }
                if (s.kind == Slide.Kind.AVALANCHE) {
                    pos.set(x, top + Math.max(0, layers), z);
                    if (level.getBlockState(pos).isAir()) {
                        level.setBlock(pos, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 1 + random.nextInt(6)), FLAGS);
                    }
                }
                lift(x, z);
            }
        }
    }

    /** One block of what came down, by how much of each kind there is. */
    private BlockState take(SlideWork w, boolean top) {
        int total = w.total();
        int k = random.nextInt(Math.max(1, total));
        if ((k -= w.snow) < 0) {
            w.snow--;
            return Blocks.SNOW_BLOCK.defaultBlockState();
        }
        if ((k -= w.soil) < 0) {
            w.soil--;
            return top || random.nextBoolean() ? Blocks.COARSE_DIRT.defaultBlockState() : Blocks.DIRT.defaultBlockState();
        }
        if ((k -= w.gravel) < 0) {
            w.gravel--;
            return Blocks.GRAVEL.defaultBlockState();
        }
        if ((k -= w.sand) < 0) {
            w.sand--;
            return Blocks.SAND.defaultBlockState();
        }
        w.rock = Math.max(0, w.rock - 1);
        return top || random.nextInt(3) == 0 ? Blocks.COBBLESTONE.defaultBlockState() : Blocks.STONE.defaultBlockState();
    }

    /** Anything caught at the slide's front is swept along with it, battered as it goes. */
    private void sweep(Slide s) {
        int f = (int) s.front;
        int a = Math.max(0, f - 5);
        int b = Math.min(s.count - 1, f + 1);
        int next = Math.min(s.count - 1, f + 1);
        int prev = Math.max(0, f - 1);
        double dx = s.xs[next] - s.xs[prev];
        double dz = s.zs[next] - s.zs[prev];
        double len = Math.max(1e-3, Math.hypot(dx, dz));
        double v = s.frontSpeed() * 0.9;
        boolean hurt = level.getGameTime() % 10 == 0;
        for (int i = a; i <= b; i++) {
            double half = s.widths[i] * 0.5;
            AABB box = new AABB(s.xs[i] - half, s.ys[i] - 3.0, s.zs[i] - half, s.xs[i] + half, s.ys[i] + 4.0, s.zs[i] + half);
            for (Entity e : level.getEntities((Entity) null, box, e -> e instanceof LivingEntity || e instanceof ItemEntity)) {
                if (e instanceof net.minecraft.world.entity.player.Player p && (p.isSpectator() || p.getAbilities().flying)) {
                    continue;
                }
                e.setDeltaMovement(dx / len * v, Math.max(e.getDeltaMovement().y, 0.05), dz / len * v);
                e.hurtMarked = true;
                if (hurt && e instanceof LivingEntity) {
                    e.hurt(level.damageSources().generic(), s.kind == Slide.Kind.AVALANCHE ? 2.0F : 3.0F);
                }
            }
        }
    }

    /** Things standing where material is laid down ride up on top of it. */
    private void lift(int x, int z) {
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        AABB box = new AABB(x, top - 8, z, x + 1, top, z + 1);
        for (Entity e : level.getEntities((Entity) null, box, e -> e instanceof LivingEntity || e instanceof ItemEntity)) {
            e.teleportTo(e.getX(), top + 0.05, e.getZ());
        }
    }

    // ---- Sinkholes -----------------------------------------------------------------------------

    private static final class HoleWork {
        final Sinkhole h;
        final int x0;
        final int z0;
        final int size;
        final BitSet carved = new BitSet();
        final short[] bottom;
        int falling;
        int floodCursor = -1;

        HoleWork(Sinkhole h) {
            this.h = h;
            int r = (int) Math.ceil(h.radius * 1.3) + 1;
            this.size = 2 * r + 1;
            this.x0 = (int) Math.floor(h.x) - r;
            this.z0 = (int) Math.floor(h.z) - r;
            this.bottom = new short[size * size];
        }
    }

    /** Opens the hole as far as its edge has got, and floods its bottom once it settles. */
    private boolean work(HoleWork w) {
        Sinkhole h = w.h;
        if (!StormsConfig.SERVER.sinkholeDamage.get()) {
            return h.done();
        }
        if (h.sinceCollapse() >= 0 && h.phase() != Sinkhole.Phase.SETTLED) {
            for (int idx = 0; idx < w.size * w.size && budget > 0; idx++) {
                if (w.carved.get(idx)) {
                    continue;
                }
                int x = w.x0 + idx % w.size;
                int z = w.z0 + idx / w.size;
                double dx = x + 0.5 - h.x;
                double dz = z + 0.5 - h.z;
                double r = Math.hypot(dx, dz);
                double a = Math.atan2(dz, dx);
                if (r >= h.edge(a)) {
                    continue;
                }
                w.carved.set(idx);
                if (!LoadedChunks.has(level, x >> 4, z >> 4)) {
                    continue;
                }
                swallow(w, x, z, h.surfaceY - (int) Math.round(h.depthAt(r, a)), idx);
            }
        }
        if (h.phase() == Sinkhole.Phase.SETTLED && h.flooded) {
            // Groundwater seeps in and fills the bottom.
            if (w.floodCursor < 0) {
                w.floodCursor = 0;
            }
            int water = Math.min(level.getSeaLevel() - 1, h.surfaceY - 4);
            while (w.floodCursor < w.size * w.size && budget > 0) {
                int idx = w.floodCursor++;
                if (!w.carved.get(idx)) {
                    continue;
                }
                int x = w.x0 + idx % w.size;
                int z = w.z0 + idx / w.size;
                for (int y = w.bottom[idx]; y < water; y++) {
                    pos.set(x, y, z);
                    if (level.getBlockState(pos).isAir()) {
                        level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
                        budget--;
                    }
                }
            }
            return w.floodCursor >= w.size * w.size;
        }
        return h.phase() == Sinkhole.Phase.SETTLED;
    }

    /** One column of ground giving way: down to the bottom, its top tumbling in. */
    private void swallow(HoleWork w, int x, int z, int bottom, int idx) {
        int top = groundTop(x, z);
        w.bottom[idx] = (short) bottom;
        // What stands on it, and its surface, fall in whole: logs and the top blocks as falling
        // blocks, now and then.
        for (int y = top + 24; y >= top; y--) {
            pos.set(x, y, z);
            BlockState st = level.getBlockState(pos);
            if (st.isAir()) {
                continue;
            }
            if (st.is(BlockTags.LEAVES) || st.canBeReplaced()) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
            } else if (st.is(BlockTags.LOGS) && w.falling < MAX_FALLING && random.nextInt(2) == 0) {
                fall(w, st, x, y, z);
            } else if (!st.hasBlockEntity() && st.getDestroySpeed(level, pos) >= 0.0F) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
            }
            budget--;
        }
        boolean tumble = w.falling < MAX_FALLING && random.nextInt(3) == 0;
        for (int y = top - 1; y >= bottom; y--) {
            pos.set(x, y, z);
            BlockState st = level.getBlockState(pos);
            if (st.isAir() || st.hasBlockEntity() || st.getDestroySpeed(level, pos) < 0.0F) {
                continue;
            }
            if (tumble && y >= top - 2 && st.getFluidState().isEmpty()) {
                fall(w, st, x, y, z);
            } else {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
            }
            budget--;
        }
        pos.set(x, bottom - 1, z);
        if (level.getBlockState(pos).getDestroySpeed(level, pos) >= 0.0F) {
            int k = random.nextInt(4);
            level.setBlock(pos, k == 0 ? Blocks.GRAVEL.defaultBlockState() : k == 1 ? Blocks.COARSE_DIRT.defaultBlockState()
                : k == 2 ? Blocks.COBBLESTONE.defaultBlockState() : Blocks.DIRT.defaultBlockState(), FLAGS);
        }
    }

    private void fall(HoleWork w, BlockState st, int x, int y, int z) {
        BlockPos at = new BlockPos(x, y, z);
        FallingBlockEntity f = FallingBlockEntity.fall(level, at, st);
        f.dropItem = false;
        f.setDeltaMovement((random.nextDouble() - 0.5) * 0.1, -0.05, (random.nextDouble() - 0.5) * 0.1);
        w.falling++;
    }

    // ---- What sets them off ------------------------------------------------------------------

    /** Strong earthquakes bring down steep slopes and snow near the people who feel them. */
    private void quakeTriggers() {
        QuakeManager quakes = QuakeManager.existing(level);
        if (quakes == null) {
            return;
        }
        for (Earthquake q : quakes.quakes()) {
            if (!seenQuakes.add(q.id) || q.magnitude < 4.5) {
                continue;
            }
            for (ServerPlayer p : level.players()) {
                if (q.intensityAt(p.getX(), p.getZ()) >= 5.0) {
                    triggerSlides(p.getX(), p.getZ(), 120.0, Math.min(0.85, (q.magnitude - 4.0) * 0.25));
                }
            }
        }
        if (seenQuakes.size() > 500) {
            seenQuakes.clear();
        }
    }

    /** Within {@code radius} of a spot, maybe brings down a slope, or the snow on one. */
    private void triggerSlides(double x, double z, double radius, double chance) {
        if (random.nextDouble() >= chance || slides.size() >= 4) {
            return;
        }
        boolean snow = level.getBiome(BlockPos.containing(x, level.getSeaLevel(), z)).value().coldEnoughToSnow(BlockPos.containing(x, 100, z),
            level.getSeaLevel());
        double a = random.nextDouble() * Math.PI * 2.0;
        double r = random.nextDouble() * radius * 0.6;
        double cx = x + Math.cos(a) * r;
        double cz = z + Math.sin(a) * r;
        if (snow && StormsConfig.SERVER.naturalAvalanches.get() && slide(Slide.Kind.AVALANCHE, cx, cz) != null) {
            return;
        }
        if (StormsConfig.SERVER.naturalLandslides.get()) {
            slide(Slide.Kind.LANDSLIDE, cx, cz);
        }
    }

    /** Natural meteors, landslides in heavy rain, avalanches in blizzards, sinkholes. */
    private void naturally() {
        if (level.players().isEmpty()) {
            return;
        }
        double frequency = StormDimensions.frequency(level);
        if (frequency <= 0.0) {
            return;
        }
        StormsConfig.Server cfg = StormsConfig.SERVER;
        ServerPlayer p = level.players().get(random.nextInt(level.players().size()));
        if (cfg.naturalMeteors.get() && random.nextDouble() < cfg.meteorFrequency.get() * frequency * 200.0 / 24000.0) {
            // Small ones are common, big ones rare.
            double size = Math.min(cfg.maxNaturalMeteorSize.get(), Meteor.MIN_SIZE * Math.pow(1.0 - random.nextDouble(), -1.0 / 1.6));
            double a = random.nextDouble() * Math.PI * 2.0;
            double d = 110.0 + random.nextDouble() * 50.0 + new Meteor(0, 0, size, 0, 0, 0, 0, 0.5).blastRadius();
            meteor(p.getX() + Math.cos(a) * d, p.getZ() + Math.sin(a) * d, size);
        }
        StormManager storms = StormManager.get(level);
        if (cfg.naturalLandslides.get() && storms.rainAt(p.getX(), p.getZ()) > 0.55 && random.nextDouble() < 0.04 * frequency) {
            double a = random.nextDouble() * Math.PI * 2.0;
            slide(Slide.Kind.LANDSLIDE, p.getX() + Math.cos(a) * 70.0, p.getZ() + Math.sin(a) * 70.0);
        }
        if (cfg.naturalAvalanches.get() && storms.blizzardSnowAt(p.getX(), p.getZ()) > 0.4 && random.nextDouble() < 0.04 * frequency) {
            double a = random.nextDouble() * Math.PI * 2.0;
            slide(Slide.Kind.AVALANCHE, p.getX() + Math.cos(a) * 70.0, p.getZ() + Math.sin(a) * 70.0);
        }
        if (cfg.naturalSinkholes.get() && random.nextDouble() < 0.0015 * frequency
            && !level.getBiome(p.blockPosition()).is(BiomeTags.IS_MOUNTAIN) && !level.getBiome(p.blockPosition()).is(BiomeTags.IS_OCEAN)) {
            double a = random.nextDouble() * Math.PI * 2.0;
            double d = 40.0 + random.nextDouble() * 120.0;
            sinkhole(p.getX() + Math.cos(a) * d, p.getZ() + Math.sin(a) * d, 2.0 + random.nextDouble() * 4.0);
        }
    }

    // ---- The land -------------------------------------------------------------------------------

    /** Removes what grows on a column, from its ground up. Returns how many blocks changed. */
    private int clearAbove(int x, int top, int z, int reach) {
        int n = 0;
        for (int y = top; y < top + reach; y++) {
            pos.set(x, y, z);
            BlockState st = level.getBlockState(pos);
            if (st.isAir()) {
                if (y > top + 2) {
                    break;
                }
                continue;
            }
            if (st.is(BlockTags.LOGS) || st.is(BlockTags.LEAVES) || st.canBeReplaced() || st.is(BlockTags.FLOWERS)
                || st.is(ModBlocks.CHARRED_LOG.get()) || st.is(Blocks.SNOW)) {
                if (st.getFluidState().isEmpty()) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
                    n++;
                }
            } else {
                break;
            }
        }
        return n;
    }

    /** The top of the ground (first air above it), under any trees. */
    private int groundTop(int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int k = 0; k < 24 && y > level.getMinY() + 1; k++) {
            p.set(x, y - 1, z);
            BlockState st = level.getBlockState(p);
            if (st.is(BlockTags.LOGS) || st.is(BlockTags.LEAVES) || st.is(ModBlocks.CHARRED_LOG.get())) {
                y--;
            } else {
                break;
            }
        }
        return y;
    }

    /** How deep the water is from a block down, counting sea ice on top of it. */
    private int waterDepth(int x, int y, int z) {
        int d = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        while (d < 12) {
            p.set(x, y - d, z);
            BlockState st = level.getBlockState(p);
            if (!level.getFluidState(p).is(FluidTags.WATER) && !st.is(BlockTags.ICE)) {
                break;
            }
            d++;
        }
        return d;
    }

    /** Whether a column is under snow. */
    private boolean snowy(int x, int top, int z) {
        pos.set(x, top, z);
        if (level.getBlockState(pos).is(Blocks.SNOW)) {
            return true;
        }
        pos.set(x, top - 1, z);
        BlockState st = level.getBlockState(pos);
        return st.is(Blocks.SNOW_BLOCK) || st.is(Blocks.POWDER_SNOW) || st.is(Blocks.SNOW);
    }

    private final Slide.Terrain land = new Slide.Terrain() {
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
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1, z);
            return level.getFluidState(p).is(FluidTags.WATER);
        }
    };

    // ---- Sync ---------------------------------------------------------------------------------

    private void sync() {
        HazardSyncPayload p = new HazardSyncPayload(meteors, slides, sinkholes);
        for (ServerPlayer player : level.players()) {
            PacketDistributor.sendToPlayer(player, p);
        }
        synced = count() == 0;
    }

    public void syncTo(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new HazardSyncPayload(meteors, slides, sinkholes));
    }

    /** Where the camera is likely watching from, for the default spot of a command. */
    static Vec3 ahead(Vec3 from, float yaw, double distance) {
        Vec3 look = Vec3.directionFromRotation(0, yaw);
        return from.add(look.x * distance, 0, look.z * distance);
    }
}
