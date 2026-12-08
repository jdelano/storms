package dev.storms.server;

import dev.storms.Storms;
import dev.storms.StormsConfig;
import dev.storms.entity.DebrisBlockEntity;
import dev.storms.network.StormSyncPayload;
import dev.storms.physics.EnhancedFujita;
import dev.storms.physics.Noise;
import dev.storms.registry.ModDamageTypes;
import dev.storms.sim.StormLifecycle;
import dev.storms.sim.StormPhase;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoState;
import dev.storms.weather.ChunkWeather;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.random.RandomGenerator;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

/**
 * Owns and simulates the storms of one dimension on the server.
 */
public final class StormManager {
    private static final Map<ServerLevel, StormManager> MANAGERS = new WeakHashMap<>();
    private static final int SPAWN_CHECK_INTERVAL = 600;
    private static final double DESPAWN_DISTANCE = 1400.0;

    private final ServerLevel level;
    private final StormSavedData data;
    private final TornadoDamage damage = new TornadoDamage();
    private final List<StormLifecycle.Event> pendingEvents = new ArrayList<>();
    private int debrisCount;
    private int lastSyncedCount = -1;

    private StormManager(ServerLevel level) {
        this.level = level;
        this.data = level.getDataStorage().computeIfAbsent(StormSavedData.TYPE);
        for (StormState s : data.storms) {
            if (s.tornado != null) {
                s.tornado.syncVortex();
            }
        }
    }

    public static StormManager get(ServerLevel level) {
        return MANAGERS.computeIfAbsent(level, StormManager::new);
    }

    /** The level's storm manager if it has one already, without creating it. */
    public static @Nullable StormManager existing(ServerLevel level) {
        return MANAGERS.get(level);
    }

    public static void forget(ServerLevel level) {
        MANAGERS.remove(level);
    }

    public Collection<StormState> storms() {
        return Collections.unmodifiableList(data.storms);
    }

    public ServerLevel level() {
        return level;
    }

    public static boolean supportsStorms(Level level) {
        return level.dimensionType().hasSkyLight() && !level.dimensionType().hasCeiling();
    }

    // ------------------------------------------------------------------------------------------
    // Environment adapter for the pure lifecycle logic

    private final StormLifecycle.Environment environment = new StormLifecycle.Environment() {
        private final RandomGenerator random = new java.util.Random();

        @Override
        public double groundHeight(double x, double z) {
            int bx = (int) Math.floor(x);
            int bz = (int) Math.floor(z);
            if (level.hasChunk(bx >> 4, bz >> 4)) {
                return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            }
            return level.getSeaLevel() + 1;
        }

        @Override
        public RandomGenerator random() {
            return random;
        }

        @Override
        public StormLifecycle.Settings settings() {
            return StormsConfig.SERVER.lifecycleSettings();
        }
    };

    public StormLifecycle.Environment environment() {
        return environment;
    }

    // ------------------------------------------------------------------------------------------
    // Creation helpers used by natural spawning and commands

    public StormState createStorm(double x, double z, double heading) {
        StormState s = StormLifecycle.createStorm(data.nextId(), level.getRandom().nextLong(), x, z, heading, environment);
        data.storms.add(s);
        data.setDirty();
        return s;
    }

    public StormState createBlizzard(double x, double z, double heading) {
        StormState s = StormLifecycle.createBlizzard(data.nextId(), level.getRandom().nextLong(), x, z, heading, environment);
        data.storms.add(s);
        data.setDirty();
        return s;
    }

    public StormState createRainstorm(double x, double z, double heading) {
        StormState s = StormLifecycle.createRainstorm(data.nextId(), level.getRandom().nextLong(), x, z, heading, environment);
        data.storms.add(s);
        data.setDirty();
        return s;
    }

    public StormState createSandstorm(double x, double z, double heading) {
        StormState s = StormLifecycle.createSandstorm(data.nextId(), level.getRandom().nextLong(), x, z, heading, environment);
        data.storms.add(s);
        data.setDirty();
        return s;
    }

    /** Creates a mature storm with a tornado already touching down at (x, z). */
    public StormState createTornado(double x, double z, double heading, EnhancedFujita rating) {
        StormState s = createStorm(x, z, heading);
        s.phase = StormPhase.MATURE;
        s.phaseTicks = 0;
        s.phaseDuration = 12000;
        s.intensity = 0.95;
        TornadoState t = StormLifecycle.spawnTornado(s, data.nextId(), rating, environment);
        // Put the vortex exactly where requested, with the storm's updraft just ahead of it.
        double[] f = new double[2];
        s.forward(f);
        s.x = x + f[0] * 12.0;
        s.z = z + f[1] * 12.0;
        t.x = x;
        t.z = z;
        t.topX = s.x;
        t.topZ = s.z;
        t.groundY = environment.groundHeight(x, z);
        t.syncVortex();
        announce(s, t);
        return s;
    }

    public void clear() {
        data.storms.clear();
        data.setDirty();
        sync(true);
    }

    public boolean remove(StormState storm) {
        boolean removed = data.storms.remove(storm);
        data.setDirty();
        return removed;
    }

    // ------------------------------------------------------------------------------------------
    // Debris accounting

    public boolean canSpawnDebris() {
        return debrisCount < StormsConfig.SERVER.maxDebrisEntities.get();
    }

    public void onDebrisSpawned() {
        debrisCount++;
    }

    // ------------------------------------------------------------------------------------------
    // Ticking

    public void tick() {
        if (data.storms.isEmpty()) {
            if ((level.getGameTime() % SPAWN_CHECK_INTERVAL) == 0) {
                trySpawnNaturally();
            }
            if (lastSyncedCount != 0) {
                sync(true);
            }
            return;
        }
        debrisCount = level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(DebrisBlockEntity.class), e -> true).size();
        TornadoDrops.tick(level);

        Iterator<StormState> it = data.storms.iterator();
        while (it.hasNext()) {
            StormState s = it.next();
            boolean alive = StormLifecycle.tick(s, environment, data::nextId, pendingEvents::add);
            if (alive && !isObserved(s)) {
                s.unobservedTicks++;
                alive = s.unobservedTicks < 1200;
            } else {
                s.unobservedTicks = 0;
            }
            if (!alive) {
                it.remove();
                continue;
            }
            if (s.tornado != null) {
                TornadoState t = s.tornado;
                TornadoDrops.during(level, () -> damage.tick(level, t, this));
            }
            if (s.isBlizzard()) {
                SnowDrifts.tick(level, s);
            } else {
                tickLightning(s);
            }
        }
        for (StormLifecycle.Event e : pendingEvents) {
            if (e.type() == StormLifecycle.EventType.TORNADO_FORMED) {
                announce(e.storm(), e.tornado());
            }
        }
        pendingEvents.clear();

        if ((level.getGameTime() % 20) == 0) {
            tickHail();
        }
        if ((level.getGameTime() % SPAWN_CHECK_INTERVAL) == 0) {
            trySpawnNaturally();
        }
        if ((level.getGameTime() % 100) == 0) {
            data.setDirty();
        }
        sync(false);
    }

    private boolean isObserved(StormState s) {
        for (ServerPlayer p : level.players()) {
            double dx = p.getX() - s.x;
            double dz = p.getZ() - s.z;
            if (dx * dx + dz * dz < DESPAWN_DISTANCE * DESPAWN_DISTANCE) {
                return true;
            }
        }
        return false;
    }

    private void sync(boolean force) {
        if (!force && (level.getGameTime() & 1) != 0) {
            return;
        }
        List<StormState> snapshot = new ArrayList<>(data.storms.size());
        for (StormState s : data.storms) {
            snapshot.add(s.copy());
        }
        lastSyncedCount = snapshot.size();
        PacketDistributor.sendToPlayersInDimension(level, new StormSyncPayload(snapshot));
    }

    /** Sends the current storms to one player (e.g. on login or dimension change). */
    public void syncTo(ServerPlayer player) {
        List<StormState> snapshot = new ArrayList<>(data.storms.size());
        for (StormState s : data.storms) {
            snapshot.add(s.copy());
        }
        PacketDistributor.sendToPlayer(player, new StormSyncPayload(snapshot));
    }

    // ------------------------------------------------------------------------------------------
    // Lightning and hail

    private void tickLightning(StormState s) {
        StormsConfig.Server cfg = StormsConfig.SERVER;
        if (!cfg.lightning.get() || s.intensity < 0.35 || !s.thundery()) {
            return;
        }
        var random = level.getRandom();
        double rate = 0.011 * s.intensity * s.intensity * Math.min(1.5, s.precipitation);
        if (s.isRainstorm()) {
            // An ordinary thunderstorm flashes less often than a supercell.
            rate *= 0.5;
        }
        if (random.nextDouble() > rate) {
            return;
        }
        // Cloud-to-ground strikes cluster in and around the precipitation core.
        double[] p = new double[2];
        double scale = s.radius / 220.0;
        if (s.isRainstorm()) {
            // A rain storm's strikes come out of its cells, anywhere under the deck.
            s.stormPoint(random.nextGaussian() * 0.35 * s.radius, random.nextGaussian() * 0.3 * s.radius, p);
            if (s.rainAt(p[0], p[1]) < 0.3) {
                return;
            }
        } else {
            s.stormPoint((40.0 + random.nextGaussian() * 70.0) * scale, (30.0 + random.nextGaussian() * 70.0) * scale, p);
        }
        int x = (int) Math.floor(p[0]);
        int z = (int) Math.floor(p[1]);
        if (!level.hasChunk(x >> 4, z >> 4)) {
            return;
        }
        BlockPos pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, new BlockPos(x, 0, z));
        if (ChunkWeather.isShielded(level, pos)) {
            return;
        }
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.EVENT);
        if (bolt != null) {
            bolt.snapTo(Vec3.atBottomCenterOf(pos));
            bolt.setVisualOnly(!cfg.lightningFire.get());
            level.addFreshEntity(bolt);
        }
    }

    /**
     * Once a second: hail hurts exposed mobs and players in the hail core, and hailstones fall
     * around players there. Chunks shielded by a weather controller get neither.
     */
    private void tickHail() {
        StormsConfig.Server cfg = StormsConfig.SERVER;
        boolean hurt = cfg.hailDamage.get();
        boolean stones = cfg.hailstones.get();
        if (!hurt && !stones) {
            return;
        }
        var random = level.getRandom();
        for (ServerPlayer player : level.players()) {
            double hail = hailAt(player.getX(), player.getZ());
            if (hail < 0.25) {
                continue;
            }
            if (stones) {
                // About one stone a second in the heart of the core, scattered around the player.
                int count = (int) (hail * 1.2 + random.nextDouble());
                for (int i = 0; i < count; i++) {
                    int x = (int) Math.floor(player.getX() + (random.nextDouble() - 0.5) * 24.0);
                    int z = (int) Math.floor(player.getZ() + (random.nextDouble() - 0.5) * 24.0);
                    if (level.hasChunk(x >> 4, z >> 4) && random.nextDouble() < hailAt(x, z) / hail
                        && !ChunkWeather.isShielded(level, new BlockPos(x, 0, z))) {
                        Remnants.dropHailstone(level, x, z, random);
                    }
                }
            }
            if (!hurt) {
                continue;
            }
            AABB area = player.getBoundingBox().inflate(32.0, 12.0, 32.0);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, area, LivingEntity::isAlive)) {
                if (e.isSpectator() || (e instanceof ServerPlayer sp && sp.getAbilities().invulnerable)) {
                    continue;
                }
                double h = hailAt(e.getX(), e.getZ());
                BlockPos head = BlockPos.containing(e.getX(), e.getEyeY() + 0.5, e.getZ());
                if (random.nextDouble() < h * 0.35 && level.canSeeSky(head) && !ChunkWeather.isShielded(level, head)) {
                    e.hurtServer(level, level.damageSources().source(ModDamageTypes.HAIL), (float) (0.5 + 1.5 * h));
                }
            }
        }
    }

    /** Rain intensity 0..1 from storms at a ground position. */
    public double rainAt(double x, double z) {
        double r = 0;
        for (StormState s : data.storms) {
            r = Math.max(r, s.rainAt(x, z));
        }
        return r;
    }

    /** Snow rate 0..1 from blizzards at a ground position. */
    public double blizzardSnowAt(double x, double z) {
        double r = 0;
        for (StormState s : data.storms) {
            if (s.isBlizzard()) {
                r = Math.max(r, s.rainAt(x, z));
            }
        }
        return r;
    }

    /**
     * Rain intensity 0..1 from storms that thunder at a ground position: supercells and the rain
     * storms with lightning in them, not blizzards or rain storms that are only rain.
     */
    public double thunderstormRainAt(double x, double z) {
        double r = 0;
        for (StormState s : data.storms) {
            if (s.thundery()) {
                r = Math.max(r, s.rainAt(x, z));
            }
        }
        return r;
    }

    public double hailAt(double x, double z) {
        double h = 0;
        for (StormState s : data.storms) {
            h = Math.max(h, s.hailAt(x, z));
        }
        return h;
    }

    // ------------------------------------------------------------------------------------------
    // Natural spawning

    private void trySpawnNaturally() {
        StormsConfig.Server cfg = StormsConfig.SERVER;
        if (!supportsStorms(level)) {
            return;
        }
        List<ServerPlayer> players = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (!p.isSpectator()) {
                players.add(p);
            }
        }
        if (players.isEmpty()) {
            return;
        }
        var random = level.getRandom();
        double chance = level.isThundering() ? cfg.spawnChanceThunder.get()
            : level.isRaining() ? cfg.spawnChanceRain.get() : cfg.spawnChanceClear.get();
        int rainstorms = (int) data.storms.stream().filter(StormState::isRainstorm).count();
        // Ordinary rain storms form on top of the supercells, on their own chance and with their
        // own room: they never make tornadoes, and they take no supercell's place, so tornadoes
        // come as often as they would without them.
        if (cfg.naturalRainstorms.get() && rainstorms < cfg.maxStormsPerDimension.get()
            && random.nextDouble() < chance * cfg.rainstormFrequency.get()) {
            ServerPlayer target = players.get(random.nextInt(players.size()));
            if (rainyClimate(target.blockPosition())) {
                spawnRainstormNear(target);
            }
        }
        if (!cfg.naturalStorms.get() || data.storms.size() - rainstorms >= cfg.maxStormsPerDimension.get()) {
            return;
        }
        if (random.nextDouble() >= chance) {
            return;
        }
        ServerPlayer target = players.get(random.nextInt(players.size()));
        if (snowyClimate(target.blockPosition())) {
            if (cfg.naturalBlizzards.get()) {
                spawnBlizzardNear(target);
            }
            return;
        }
        if (desertClimate(target.blockPosition())) {
            if (cfg.naturalSandstorms.get()) {
                spawnSandstormNear(target);
            }
            return;
        }
        if (!suitableClimate(target.blockPosition())) {
            return;
        }
        // Most supercells move from the south-west toward the north-east. Place the storm upstream
        // of the player so it passes nearby.
        double heading = -Math.PI / 4.0 + random.nextGaussian() * 0.45;
        double dist = 380.0 + random.nextDouble() * 220.0;
        double offset = (random.nextDouble() - 0.5) * 320.0;
        double fx = Math.cos(heading);
        double fz = Math.sin(heading);
        double x = target.getX() - fx * dist + fz * offset;
        double z = target.getZ() - fz * dist - fx * offset;
        StormState s = createStorm(x, z, heading);
        Storms.LOGGER.debug("Supercell {} forming at {}, {} in {}", s.id, (int) x, (int) z, level.dimension().identifier());
    }

    /**
     * A blizzard sweeps in from upstream of a player, mostly from the west and north-west as
     * winter storms do, and is big enough to bury the player in snow for a while as it passes.
     */
    private void spawnBlizzardNear(ServerPlayer target) {
        var random = level.getRandom();
        double heading = Math.PI / 8.0 + random.nextGaussian() * 0.5;
        double dist = 520.0 + random.nextDouble() * 160.0;
        double offset = (random.nextDouble() - 0.5) * 240.0;
        double fx = Math.cos(heading);
        double fz = Math.sin(heading);
        double x = target.getX() - fx * dist + fz * offset;
        double z = target.getZ() - fz * dist - fx * offset;
        StormState s = createBlizzard(x, z, heading);
        Storms.LOGGER.debug("Blizzard {} forming at {}, {} in {}", s.id, (int) x, (int) z, level.dimension().identifier());
    }

    /**
     * A rain storm drifts in from upstream of a player, from the south-west or west like most
     * weather, and passes over or near them.
     */
    private void spawnRainstormNear(ServerPlayer target) {
        var random = level.getRandom();
        double heading = -Math.PI / 6.0 + random.nextGaussian() * 0.5;
        double dist = 380.0 + random.nextDouble() * 200.0;
        double offset = (random.nextDouble() - 0.5) * 260.0;
        double fx = Math.cos(heading);
        double fz = Math.sin(heading);
        double x = target.getX() - fx * dist + fz * offset;
        double z = target.getZ() - fz * dist - fx * offset;
        StormState s = createRainstorm(x, z, heading);
        Storms.LOGGER.debug("Rain storm {} forming at {}, {} in {}", s.id, (int) x, (int) z, level.dimension().identifier());
    }

    /**
     * A sand storm rolls in from any direction, far enough off that its wall can be seen coming
     * across the desert before it arrives.
     */
    private void spawnSandstormNear(ServerPlayer target) {
        var random = level.getRandom();
        double heading = random.nextDouble() * Math.PI * 2.0;
        double dist = 480.0 + random.nextDouble() * 160.0;
        double offset = (random.nextDouble() - 0.5) * 240.0;
        double fx = Math.cos(heading);
        double fz = Math.sin(heading);
        double x = target.getX() - fx * dist + fz * offset;
        double z = target.getZ() - fz * dist - fx * offset;
        StormState s = createSandstorm(x, z, heading);
        Storms.LOGGER.debug("Sand storm {} forming at {}, {} in {}", s.id, (int) x, (int) z, level.dimension().identifier());
    }

    /** Deserts and badlands. */
    private boolean desertClimate(BlockPos pos) {
        var biome = level.getBiome(pos);
        return biome.is(Tags.Biomes.IS_DESERT) || biome.is(BiomeTags.IS_BADLANDS);
    }

    /** Wherever the biome's weather falls as rain, at any temperature. */
    private boolean rainyClimate(BlockPos pos) {
        Biome biome = level.getBiome(pos).value();
        return biome.getPrecipitationAt(pos, level.getSeaLevel()) == Biome.Precipitation.RAIN;
    }

    /** Where it snows rather than rains: snowy plains, taigas and peaks, frozen oceans. */
    private boolean snowyClimate(BlockPos pos) {
        Biome biome = level.getBiome(pos).value();
        return biome.getPrecipitationAt(pos, level.getSeaLevel()) == Biome.Precipitation.SNOW;
    }

    private boolean suitableClimate(BlockPos pos) {
        Biome biome = level.getBiome(pos).value();
        if (biome.getPrecipitationAt(pos, level.getSeaLevel()) != Biome.Precipitation.RAIN) {
            return false;
        }
        float temp = biome.getBaseTemperature();
        return temp >= 0.3F && temp <= 1.6F;
    }

    // ------------------------------------------------------------------------------------------
    // Warnings

    private void announce(StormState storm, TornadoState t) {
        if (!StormsConfig.SERVER.tornadoWarnings.get()) {
            return;
        }
        for (ServerPlayer p : level.players()) {
            double dx = t.x - p.getX();
            double dz = t.z - p.getZ();
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist > 900.0) {
                continue;
            }
            String from = compass(dx, dz);
            String toward = compass(storm.vx, storm.vz);
            int kmh = (int) Math.round(storm.speed() * 3.6);
            Component msg = Component.translatable("storms.warning.tornado",
                    Component.translatable("storms.warning.title").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                    (int) dist, Component.translatable("storms.compass." + from), Component.translatable("storms.compass." + toward), kmh)
                .withStyle(ChatFormatting.GOLD);
            p.sendSystemMessage(msg);
        }
    }

    /** Eight-point compass direction of a vector in Minecraft axes (north = −z). */
    public static String compass(double dx, double dz) {
        double angle = Math.toDegrees(Math.atan2(dx, -dz));
        if (angle < 0) {
            angle += 360.0;
        }
        String[] names = {"n", "ne", "e", "se", "s", "sw", "w", "nw"};
        return names[(int) Math.round(angle / 45.0) % 8];
    }

    /** Ground-relative wind (m/s) at a point; used by commands and the anemometer readout. */
    public double windSpeedAt(double x, double y, double z) {
        double[] w = new double[3];
        new dev.storms.sim.WindField().sample(data.storms, x, y, z, w);
        return Math.sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2]);
    }

    public static double clampY(double y) {
        return Noise.clamp(y, -64, 320);
    }
}
