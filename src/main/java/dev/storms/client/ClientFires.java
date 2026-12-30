package dev.storms.client;

import dev.storms.client.particle.AshParticle;
import dev.storms.client.particle.EmberParticle;
import dev.storms.client.particle.StormSprites;
import dev.storms.network.FireSyncPayload;
import dev.storms.sim.Wildfire;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The wildfires the server has sent, and what they do near the player: sparks streaming off the
 * flames, ash drifting down for a long way downwind and over the burned land, a smoky orange-brown
 * haze that closes in near the fire, the crackle and roar of the flames.
 */
public final class ClientFires {
    private static List<FireSyncPayload.Fire> fires = List.of();
    /** Every burning or smoking cell, by its key, with the fire it belongs to. */
    private static final Map<Long, FireSyncPayload.Cell> CELLS = new HashMap<>();
    private static final Map<Long, FireSyncPayload.Fire> OWNER = new HashMap<>();
    /** When each cell was first seen, ticks, so new flames grow rather than pop in. */
    private static final Map<Long, Long> SEEN = new HashMap<>();
    private static final RandomSource RANDOM = RandomSource.create();
    private static double haze;
    private static double ash;
    private static double glow;
    /** How much of the sky a fire lights up around the camera, from near or far. */
    private static double skyGlow;

    private ClientFires() {
    }

    public static void apply(FireSyncPayload payload) {
        fires = payload.fires();
        CELLS.clear();
        OWNER.clear();
        long now = ClientStormManager.clientTicks();
        Map<Long, Long> seen = new HashMap<>();
        for (FireSyncPayload.Fire f : fires) {
            for (FireSyncPayload.Cell c : f.cells()) {
                long k = Wildfire.key(c.cx(), c.cz());
                CELLS.put(k, c);
                OWNER.put(k, f);
                seen.put(k, SEEN.getOrDefault(k, now));
            }
        }
        SEEN.clear();
        SEEN.putAll(seen);
    }

    public static void clear() {
        fires = List.of();
        CELLS.clear();
        OWNER.clear();
        SEEN.clear();
        haze = 0.0;
        ash = 0.0;
        glow = 0.0;
    }

    public static List<FireSyncPayload.Fire> fires() {
        return fires;
    }

    public static boolean any() {
        return !CELLS.isEmpty();
    }

    /** How far a cell has grown in since it caught, 0..1. */
    public static float grown(int cx, int cz, double partial) {
        Long t = SEEN.get(Wildfire.key(cx, cz));
        if (t == null) {
            return 1.0F;
        }
        return (float) Math.min(1.0, (ClientStormManager.clientTicks() + partial - t) / 30.0);
    }

    /** 0..1 how thick the smoke is at the camera: the fog closes in and turns brown. */
    public static double haze() {
        return haze;
    }

    /** 0..1 how brightly the fire lights the haze around the camera, from nearby flames. */
    public static double glow() {
        return glow;
    }

    /** 0..1 how brightly fires near and far light the smoky sky around the camera. */
    public static double skyGlow() {
        return skyGlow;
    }

    /** 0..1 how much ash falls at the camera. */
    public static double ashfall() {
        return ash;
    }

    /** Burning cells within {@code range} blocks of the camera, for the autotest. */
    public static int burningNear(double x, double z, double range) {
        int n = 0;
        for (FireSyncPayload.Cell c : CELLS.values()) {
            if (c.heat() > 0.0F && Math.hypot((c.cx() + 0.5) * Wildfire.CELL - x, (c.cz() + 0.5) * Wildfire.CELL - z) < range) {
                n++;
            }
        }
        return n;
    }

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        Player player = mc.player;
        if (level == null || player == null || mc.isPaused()) {
            return;
        }
        if (CELLS.isEmpty()) {
            haze *= 0.95;
            ash *= 0.95;
            glow *= 0.9;
            skyGlow *= 0.95;
            return;
        }
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();
        // How much smoke reaches here: from every burning or smoking cell, falling off with
        // distance, carried much further downwind than up.
        double smoke = 0.0;
        double fall = 0.0;
        double light = 0.0;
        double sky = 0.0;
        List<FireSyncPayload.Cell> near = new ArrayList<>();
        for (Map.Entry<Long, FireSyncPayload.Cell> e : CELLS.entrySet()) {
            FireSyncPayload.Cell c = e.getValue();
            FireSyncPayload.Fire f = OWNER.get(e.getKey());
            double cx = (c.cx() + 0.5) * Wildfire.CELL;
            double cz = (c.cz() + 0.5) * Wildfire.CELL;
            double dx = px - cx;
            double dz = pz - cz;
            double d = Math.hypot(dx, dz);
            double ws = Math.hypot(f.windX(), f.windZ());
            double downwind = ws > 0.1 ? (dx * f.windX() + dz * f.windZ()) / ws / Math.max(1.0, d) : 0.0;
            // Smoke streams off downwind: you're in it under the plume, or right by the flames.
            double reach = 1.0 + 4.0 * Math.max(0.0, downwind) * Math.min(1.0, ws / 4.0);
            double strength = Math.max(c.heat(), c.smoke() * 1.4);
            smoke += strength * Math.exp(-d / (16.0 * reach)) * 0.012;
            fall += strength * Math.exp(-d / (40.0 * reach)) * 0.02;
            if (c.heat() > 0.0F) {
                light += c.heat() * Math.exp(-d / 10.0);
                sky += c.heat() * Math.exp(-d / 110.0);
                if (d < 72.0) {
                    near.add(c);
                }
            }
        }
        // Heights matter too: up on a hill above the smoke, it thins.
        haze += (Math.min(0.8, smoke) - haze) * 0.05;
        ash += (Math.min(1.0, fall) - ash) * 0.05;
        glow += (Math.min(1.0, light * 0.5) - glow) * 0.1;
        skyGlow += (Math.min(1.0, sky / 90.0) - skyGlow) * 0.05;

        spawnEmbers(mc, level, near);
        spawnAsh(mc, level, px, py, pz);
        crackle(mc, near, px, py, pz);
    }

    /** Sparks streaming up off the flames close by, carried off downwind. */
    private static void spawnEmbers(Minecraft mc, ClientLevel level, List<FireSyncPayload.Cell> near) {
        Player player = mc.player;
        for (FireSyncPayload.Cell c : near) {
            FireSyncPayload.Fire f = OWNER.get(Wildfire.key(c.cx(), c.cz()));
            double d = Math.hypot((c.cx() + 0.5) * Wildfire.CELL - player.getX(), (c.cz() + 0.5) * Wildfire.CELL - player.getZ());
            float chance = c.heat() * (0.6F + 1.2F * c.crown()) * (float) Math.max(0.25, 1.0 - d / 80.0);
            int n = RANDOM.nextFloat() < chance ? 1 + RANDOM.nextInt(c.crown() > 0.3F ? 3 : 2) : 0;
            for (int i = 0; i < n; i++) {
                TextureAtlasSprite sprite = StormSprites.ember(RANDOM);
                if (sprite == null) {
                    return;
                }
                double x = (c.cx() + RANDOM.nextDouble()) * Wildfire.CELL;
                double z = (c.cz() + RANDOM.nextDouble()) * Wildfire.CELL;
                double y = c.top() + RANDOM.nextDouble() * (1.5 + 8.0 * c.crown());
                double lift = 0.08 + RANDOM.nextDouble() * 0.18 * (0.5 + c.heat());
                mc.particleEngine.add(new EmberParticle(level, x, y, z, f.windX() * 0.012, f.windZ() * 0.012, lift, sprite));
            }
        }
    }

    /** Ash drifting down all around, out of the smoke overhead. */
    private static void spawnAsh(Minecraft mc, ClientLevel level, double px, double py, double pz) {
        if (ash < 0.02) {
            return;
        }
        FireSyncPayload.Fire f = fires.isEmpty() ? null : fires.get(0);
        double wx = f == null ? 0.0 : f.windX() * 0.01;
        double wz = f == null ? 0.0 : f.windZ() * 0.01;
        int n = (int) (ash * 9.0) + (RANDOM.nextDouble() < ash * 9.0 % 1.0 ? 1 : 0);
        for (int i = 0; i < n; i++) {
            TextureAtlasSprite sprite = StormSprites.ash(RANDOM);
            if (sprite == null) {
                return;
            }
            double x = px + (RANDOM.nextDouble() - 0.5) * 36.0 - wx * 60.0;
            double z = pz + (RANDOM.nextDouble() - 0.5) * 36.0 - wz * 60.0;
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
            double y = Math.max(py, top) + 2.0 + RANDOM.nextDouble() * 16.0;
            mc.particleEngine.add(new AshParticle(level, x, y, z, wx, wz, 0.0, sprite));
        }
    }

    /** The crackle of the flames, and their roar when they're close and big. */
    private static void crackle(Minecraft mc, List<FireSyncPayload.Cell> near, double px, double py, double pz) {
        if (near.isEmpty() || RANDOM.nextInt(3) != 0) {
            return;
        }
        FireSyncPayload.Cell c = near.get(RANDOM.nextInt(near.size()));
        double x = (c.cx() + 0.5) * Wildfire.CELL;
        double z = (c.cz() + 0.5) * Wildfire.CELL;
        double d = Math.hypot(x - px, z - pz);
        float volume = (float) (c.heat() * (1.2 + 2.0 * c.crown()) * Math.max(0.2, 1.0 - d / 40.0));
        BlockPos at = BlockPos.containing(x, c.top() + 1, z);
        mc.getSoundManager().play(new SimpleSoundInstance(RANDOM.nextInt(3) == 0 ? SoundEvents.CAMPFIRE_CRACKLE : SoundEvents.FIRE_AMBIENT,
            SoundSource.BLOCKS, volume, 0.6F + RANDOM.nextFloat() * 0.4F, RANDOM, at));
    }
}
