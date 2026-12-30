package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.block.CharredLogBlock;
import dev.storms.network.FireSyncPayload;
import dev.storms.registry.ModBlocks;
import dev.storms.sim.StormState;
import dev.storms.sim.WindField;
import dev.storms.sim.Wildfire;
import dev.storms.weather.ChunkWeather;
import dev.storms.weather.WeatherMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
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
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

/**
 * The wildfires in one dimension. Each runs on the {@link Wildfire} model, reading the land as
 * fuel (grass and plants, the crowns of trees, the trunks) and burning it as the front passes:
 * grass to bare dirt, plants and leaves away, trunks to smouldering charred logs. Anyone caught
 * in the flames is set alight. Rain from a storm, or a weather controller's, douses the fire.
 *
 * <p>Fires start naturally in hot, dry country, and where a storm's lightning strikes dry ground.
 * They aren't saved: a fire burning when the world closes is out when it opens, though what it
 * burned stays burned.
 */
public final class FireManager {
    private static final Map<ServerLevel, FireManager> MANAGERS = new WeakHashMap<>();
    private static final int STEP = 10;
    /** Columns burned at most each tick, so a big fire doesn't stall the server. */
    private static final int COLUMNS_PER_TICK = 64;
    private static final int MAX_FIRES = 4;

    private final ServerLevel level;
    private final List<Wildfire> fires = new ArrayList<>();
    private final Random random = new Random();
    private final WindField field = new WindField();
    private final double[] wind = new double[3];
    private final PriorityQueue<long[]> burnQueue = new PriorityQueue<>((a, b) -> Long.compare(a[0], b[0]));
    private int nextId = 1;
    private boolean synced = true;
    private final Land land = new Land();
    private final Wildfire.Listener listener = new Wildfire.Listener() {
        @Override
        public void caught(int cx, int cz, Wildfire.Cell cell) {
            if (!StormsConfig.SERVER.firestormDamage.get()) {
                return;
            }
            long now = level.getGameTime();
            for (int dz = 0; dz < Wildfire.CELL; dz++) {
                for (int dx = 0; dx < Wildfire.CELL; dx++) {
                    // Grass and plants go first, the trees burn on behind the front.
                    long due = now + 10 + (long) (random.nextDouble() * 0.55 * cell.burnTime);
                    burnQueue.add(new long[]{due, cx * Wildfire.CELL + dx, cz * Wildfire.CELL + dz});
                }
            }
        }

        @Override
        public void doused(int cx, int cz, Wildfire.Cell cell) {
            if (random.nextInt(6) == 0) {
                level.playSound(null, new BlockPos(cx * Wildfire.CELL + 2, cell.top, cz * Wildfire.CELL + 2), SoundEvents.FIRE_EXTINGUISH,
                    SoundSource.WEATHER, 3.0F, 0.5F + random.nextFloat() * 0.3F);
            }
        }
    };

    private FireManager(ServerLevel level) {
        this.level = level;
    }

    public static FireManager get(ServerLevel level) {
        return MANAGERS.computeIfAbsent(level, FireManager::new);
    }

    public static @Nullable FireManager existing(ServerLevel level) {
        return MANAGERS.get(level);
    }

    public static void forget(ServerLevel level) {
        MANAGERS.remove(level);
    }

    public List<Wildfire> fires() {
        return fires;
    }

    /** Puts every fire out at once. What has burned stays burned. */
    public void clear() {
        fires.clear();
        burnQueue.clear();
        sync();
    }

    /**
     * Starts a fire at a block, or spreads an existing one there. Returns the fire, or null if
     * there's nothing there to burn.
     */
    public @Nullable Wildfire ignite(double x, double z) {
        for (Wildfire f : fires) {
            if (Math.hypot(f.originX - x, f.originZ - z) < Wildfire.MAX_RADIUS * 0.7) {
                return f.igniteAt(x, z, land, random, listener) ? f : null;
            }
        }
        if (fires.size() >= MAX_FIRES) {
            return null;
        }
        Wildfire f = new Wildfire(nextId++, random.nextLong(), x, z);
        // Light a little patch, so it takes hold.
        boolean lit = false;
        for (int i = 0; i < 5; i++) {
            lit |= f.igniteAt(x + (random.nextDouble() - 0.5) * 8.0, z + (random.nextDouble() - 0.5) * 8.0, land, random, listener);
        }
        if (!lit) {
            return null;
        }
        fires.add(f);
        sync();
        return f;
    }

    public void tick() {
        long time = level.getGameTime();
        if (time % STEP == 0 && !fires.isEmpty()) {
            for (int i = fires.size() - 1; i >= 0; i--) {
                Wildfire f = fires.get(i);
                windAt(f.originX, f.originZ);
                f.step(STEP, wind[0], wind[2], dryness(f.originX, f.originZ), random, land, listener);
                if (f.done()) {
                    fires.remove(i);
                }
            }
            burnEntities();
            sync();
        } else if (time % STEP == 0 && !synced) {
            sync();
        }
        burnLand(time);
        if (time % 200 == 0) {
            trySpawnNaturally();
        }
    }

    /** The wind driving a fire: the prevailing wind, and any storm's. */
    private void windAt(double x, double z) {
        double heading = StormManager.get(level).prevailingHeading();
        double base = 5.0;
        wind[0] = Math.cos(heading) * base;
        wind[1] = 0.0;
        wind[2] = Math.sin(heading) * base;
        java.util.Collection<StormState> storms = StormManager.get(level).storms();
        if (!storms.isEmpty()) {
            double[] w = new double[3];
            field.sample(storms, x, level.getSeaLevel() + 8.0, z, w);
            wind[0] += w[0];
            wind[2] += w[2];
        }
    }

    /** How readily the land burns here: hot, rainless country most, cool wet country least. */
    private double dryness(double x, double z) {
        Biome biome = level.getBiome(BlockPos.containing(x, level.getSeaLevel(), z)).value();
        double t = biome.getBaseTemperature();
        double d = 0.55 + 0.4 * (t - 0.8) + (biome.hasPrecipitation() ? 0.0 : 0.35);
        if (level.isRaining() && biome.hasPrecipitation()) {
            d *= 0.3;
        }
        return Math.max(0.15, Math.min(1.7, d)) * StormsConfig.SERVER.firestormSpread.get();
    }

    /** Sets alight anything standing in the flames. */
    private void burnEntities() {
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) {
            return;
        }
        for (Wildfire f : fires) {
            for (long k : f.burning()) {
                Wildfire.Cell c = f.cells().get(k);
                float heat = c.intensity();
                if (heat < 0.3F) {
                    continue;
                }
                int x0 = Wildfire.keyX(k) * Wildfire.CELL;
                int z0 = Wildfire.keyZ(k) * Wildfire.CELL;
                boolean near = false;
                for (ServerPlayer p : players) {
                    if (Math.abs(p.getX() - x0) < 128 && Math.abs(p.getZ() - z0) < 128) {
                        near = true;
                        break;
                    }
                }
                if (!near) {
                    continue;
                }
                AABB box = new AABB(x0, c.top - 1, z0, x0 + Wildfire.CELL, c.top + 3 + 10 * c.crown, z0 + Wildfire.CELL);
                for (Entity e : level.getEntities((Entity) null, box, e -> e instanceof LivingEntity && !e.fireImmune())) {
                    e.igniteForSeconds(4.0F + 4.0F * heat);
                }
            }
        }
    }

    /** Burns the columns whose time has come, a limited number each tick. */
    private void burnLand(long time) {
        int done = 0;
        while (!burnQueue.isEmpty() && burnQueue.peek()[0] <= time && done < COLUMNS_PER_TICK) {
            long[] job = burnQueue.poll();
            burnColumn((int) job[1], (int) job[2]);
            done++;
        }
        if (burnQueue.size() > 200000) {
            burnQueue.clear();
        }
    }

    private void burnColumn(int x, int z) {
        if (!LoadedChunks.has(level, x >> 4, z >> 4) || ChunkWeather.isShielded(level, new BlockPos(x, level.getSeaLevel(), z))) {
            return;
        }
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState charred = ModBlocks.CHARRED_LOG.get().defaultBlockState();
        for (int y = top; y >= ground - 2 && y > level.getMinY(); y--) {
            pos.set(x, y, z);
            BlockState s = level.getBlockState(pos);
            if (s.isAir()) {
                continue;
            }
            if (s.is(BlockTags.LEAVES)) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            } else if (s.is(BlockTags.LOGS_THAT_BURN)) {
                level.setBlock(pos, CharredLogBlock.from(s, charred), Block.UPDATE_CLIENTS);
            } else if (s.is(BlockTags.GRASS_BLOCKS) || s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM) || s.is(Blocks.MOSS_BLOCK)
                || s.is(Blocks.FARMLAND)) {
                level.setBlock(pos, (random.nextInt(3) == 0 ? Blocks.COARSE_DIRT : Blocks.DIRT).defaultBlockState(), Block.UPDATE_CLIENTS);
                break;
            } else if (!s.getFluidState().isEmpty()) {
                break;
            } else if (burnsAway(s, pos)) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                if (s.getBlock() instanceof DoublePlantBlock) {
                    BlockPos below = pos.below();
                    if (level.getBlockState(below).is(s.getBlock())) {
                        level.setBlock(below, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
            } else if (s.isSolidRender()) {
                break;
            }
        }
    }

    /** Plants, crops and anything else that burns away to nothing (but never a building's frame). */
    private boolean burnsAway(BlockState s, BlockPos pos) {
        if (s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS) || s.is(BlockTags.CROPS) || s.is(Blocks.SHORT_GRASS)
            || s.is(Blocks.TALL_GRASS) || s.is(Blocks.FERN) || s.is(Blocks.LARGE_FERN) || s.is(Blocks.DEAD_BUSH) || s.is(Blocks.VINE)
            || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.HAY_BLOCK) || s.is(BlockTags.REPLACEABLE_BY_TREES)) {
            return !s.is(Blocks.SNOW) && !s.is(Blocks.WATER);
        }
        return false;
    }

    // ---- Natural fires ---------------------------------------------------------------------

    private void trySpawnNaturally() {
        StormsConfig.Server cfg = StormsConfig.SERVER;
        if (!cfg.naturalFirestorms.get() || fires.size() >= 2 || level.players().isEmpty()) {
            return;
        }
        double frequency = StormDimensions.frequency(level) * cfg.firestormFrequency.get();
        if (frequency <= 0.0) {
            return;
        }
        ServerPlayer p = level.players().get(random.nextInt(level.players().size()));
        Biome biome = level.getBiome(p.blockPosition()).value();
        if (biome.hasPrecipitation() && level.isRaining()) {
            return;
        }
        // Mostly in hot country that never sees rain (savanna, badlands), now and then elsewhere
        // that's warm.
        double t = biome.getBaseTemperature();
        double chance = !biome.hasPrecipitation() && t >= 1.0 ? 0.006 : t >= 0.75 ? 0.0006 : 0.0;
        if (random.nextDouble() >= chance * frequency) {
            return;
        }
        double ang = random.nextDouble() * Math.PI * 2.0;
        double dist = 120.0 + random.nextDouble() * 200.0;
        ignite(p.getX() + Math.cos(ang) * dist, p.getZ() + Math.sin(ang) * dist);
    }

    /** A storm's lightning struck here: on dry ground out of the rain, it may start a fire. */
    public void lightningStruck(BlockPos pos) {
        if (!StormsConfig.SERVER.lightningFires.get() || StormDimensions.frequency(level) <= 0.0) {
            return;
        }
        Biome biome = level.getBiome(pos).value();
        boolean dry = !biome.hasPrecipitation() || biome.getBaseTemperature() >= 0.95;
        if (!dry || StormManager.get(level).rainAt(pos.getX(), pos.getZ()) > 0.15 || random.nextInt(4) != 0) {
            return;
        }
        ignite(pos.getX() + 0.5, pos.getZ() + 0.5);
    }

    // ---- Sync ------------------------------------------------------------------------------

    private void sync() {
        FireSyncPayload payload = FireSyncPayload.of(fires);
        for (ServerPlayer p : level.players()) {
            PacketDistributor.sendToPlayer(p, payload);
        }
        synced = fires.isEmpty();
    }

    public void syncTo(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, FireSyncPayload.of(fires));
    }

    // ---- The land, as the model sees it ------------------------------------------------------

    /** Fuel and rain, read from the world. */
    private final class Land implements Wildfire.Land {
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        @Override
        public boolean sample(int cx, int cz, float[] out) {
            int x0 = cx * Wildfire.CELL;
            int z0 = cz * Wildfire.CELL;
            if (!LoadedChunks.has(level, x0 >> 4, z0 >> 4)) {
                return false;
            }
            ChunkWeather weather = ChunkWeather.at(level, x0, z0);
            if (weather != null && weather.mode() == WeatherMode.CLEAR) {
                out[0] = 0.0F;
                out[1] = 0.0F;
                out[2] = level.getSeaLevel();
                return true;
            }
            float fuel = 0.0F;
            float crown = 0.0F;
            int topSum = 0;
            for (int dz = 0; dz < Wildfire.CELL; dz++) {
                for (int dx = 0; dx < Wildfire.CELL; dx++) {
                    int x = x0 + dx;
                    int z = z0 + dz;
                    int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                    topSum += ground;
                    pos.set(x, ground - 1, z);
                    BlockState surface = level.getBlockState(pos);
                    BlockState on = level.getBlockState(pos.above());
                    if (!surface.getFluidState().isEmpty() || on.is(Blocks.SNOW) || surface.is(Blocks.SNOW_BLOCK)) {
                        continue;
                    }
                    float f = 0.0F;
                    if (surface.is(BlockTags.GRASS_BLOCKS) || surface.is(Blocks.PODZOL) || surface.is(Blocks.MYCELIUM)
                        || surface.is(Blocks.MOSS_BLOCK)) {
                        f += 0.35F;
                    } else if (surface.is(Blocks.FARMLAND) || surface.is(Blocks.HAY_BLOCK)) {
                        f += 0.2F;
                    }
                    if (!on.isAir() && burnsAway(on, pos)) {
                        f += 0.4F;
                    }
                    if (surface.is(BlockTags.LOGS_THAT_BURN) || on.is(BlockTags.LOGS_THAT_BURN)) {
                        f += 0.3F;
                    }
                    int leaves = top - ground;
                    if (leaves > 0) {
                        f += 0.4F;
                        crown += Math.min(1.0F, leaves / 8.0F);
                    }
                    fuel += Math.min(1.0F, f);
                }
            }
            int n = Wildfire.CELL * Wildfire.CELL;
            out[0] = fuel / n;
            out[1] = crown / n;
            out[2] = topSum / (float) n;
            return true;
        }

        @Override
        public boolean raining(int cx, int cz) {
            double x = cx * Wildfire.CELL + 2.0;
            double z = cz * Wildfire.CELL + 2.0;
            StormManager storms = StormManager.get(level);
            if (storms.rainAt(x, z) > 0.3 || storms.blizzardSnowAt(x, z) > 0.3) {
                return true;
            }
            ChunkWeather weather = ChunkWeather.at(level, (int) x, (int) z);
            if (weather != null && (weather.mode() == WeatherMode.RAIN || weather.mode() == WeatherMode.THUNDER
                || weather.mode() == WeatherMode.SNOW)) {
                return true;
            }
            pos.set((int) x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) x, (int) z), (int) z);
            return level.isRainingAt(pos);
        }
    }
}
