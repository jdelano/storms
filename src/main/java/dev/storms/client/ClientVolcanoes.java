package dev.storms.client;

import dev.storms.client.particle.AshParticle;
import dev.storms.client.particle.LavaBombParticle;
import dev.storms.client.particle.StormSprites;
import dev.storms.client.render.LightningFlashes;
import dev.storms.network.VolcanoSyncPayload;
import dev.storms.sim.Volcano;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The volcanoes the server has sent, run on between its updates, and what they do around the
 * player: the ground shaking, dust thrown up as the mountain heaves, lava bombs and spatter flying
 * from the vent, lightning in the ash column, the rumble and roar, and under the ash cloud a dim,
 * grey-brown gloom with ash falling thick.
 */
public final class ClientVolcanoes {
    private static final List<Volcano> VOLCANOES = new ArrayList<>();
    private static final List<double[]> WIND = new ArrayList<>();
    /** How fast each flow's front was creeping at the last update, points a tick. */
    private static final Map<Long, Double> FRONT_SPEED = new HashMap<>();
    private static final RandomSource RANDOM = RandomSource.create();
    private static double tremor;
    private static double haze;
    private static double ash;
    private static double gloom;
    private static double clouds;
    private static int lastSync;

    private ClientVolcanoes() {
    }

    public static void apply(VolcanoSyncPayload payload) {
        int now = (int) ClientStormManager.clientTicks();
        Map<Long, Double> fronts = new HashMap<>();
        for (Volcano v : VOLCANOES) {
            for (Volcano.LavaFlow f : v.flows) {
                fronts.put(key(v, f), f.front);
            }
        }
        int elapsed = Math.max(1, now - lastSync);
        lastSync = now;
        VOLCANOES.clear();
        WIND.clear();
        VOLCANOES.addAll(payload.volcanoes());
        for (int i = 0; i < payload.volcanoes().size(); i++) {
            WIND.add(new double[]{payload.windX().get(i), payload.windZ().get(i)});
        }
        FRONT_SPEED.clear();
        for (Volcano v : VOLCANOES) {
            for (Volcano.LavaFlow f : v.flows) {
                Double before = fronts.get(key(v, f));
                if (before != null && f.front > before) {
                    FRONT_SPEED.put(key(v, f), Math.min(0.5, (f.front - before) / elapsed));
                }
            }
        }
    }

    private static long key(Volcano v, Volcano.LavaFlow f) {
        return (long) v.id << 8 | f.index;
    }

    public static void clear() {
        VOLCANOES.clear();
        WIND.clear();
        FRONT_SPEED.clear();
        tremor = 0.0;
        haze = 0.0;
        ash = 0.0;
        gloom = 0.0;
        clouds = 0.0;
    }

    public static List<Volcano> volcanoes() {
        return VOLCANOES;
    }

    /** The wind carrying a volcano's ash, m/s. */
    public static double[] wind(int i) {
        return i < WIND.size() ? WIND.get(i) : new double[]{0.0, 0.0};
    }

    /** 0..1 how hard the ground shakes at the camera. */
    public static double tremor() {
        return tremor;
    }

    /** 0..1 how thick the ash in the air is at the camera. */
    public static double haze() {
        return haze;
    }

    /** 0..1 how much the ash cloud overhead darkens the day. */
    public static double gloom() {
        return gloom;
    }

    public static double ashfall() {
        return ash;
    }

    /** 0..1 how far Minecraft's own clouds give way to an eruption's ash near the camera. */
    public static double cloudFade() {
        return clouds;
    }

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        Player player = mc.player;
        if (level == null || player == null || mc.isPaused()) {
            return;
        }
        if (VOLCANOES.isEmpty()) {
            clouds *= 0.98;
            tremor *= 0.9;
            haze *= 0.97;
            ash *= 0.97;
            gloom *= 0.97;
            return;
        }
        double shake = 0.0;
        double air = 0.0;
        double dark = 0.0;
        double fall = 0.0;
        double sky = 0.0;
        for (int i = 0; i < VOLCANOES.size(); i++) {
            Volcano v = VOLCANOES.get(i);
            runOn(v);
            double dx = player.getX() - v.x;
            double dz = player.getZ() - v.z;
            double d = Math.hypot(dx, dz);
            shake = Math.max(shake, v.tremor() * Math.exp(-Math.max(0.0, d - v.baseRadius) / 220.0));
            // Under the ash cloud, which drifts off downwind.
            double[] w = wind(i);
            double ws = Math.max(0.1, Math.hypot(w[0], w[1]));
            double radius = v.ashCloudRadius();
            double cx = v.x + w[0] / ws * radius * 0.35;
            double cz = v.z + w[1] / ws * radius * 0.35;
            double under = radius <= 1.0 ? 0.0 : 1.0 - smooth(radius * 0.7, radius, Math.hypot(player.getX() - cx, player.getZ() - cz));
            double density = v.ashCloudDensity();
            dark = Math.max(dark, under * density);
            double near = Math.exp(-Math.max(0.0, d - v.baseRadius) / 150.0);
            air = Math.max(air, under * density * (0.45 + 0.4 * near) + v.eruption() * near * 0.2);
            fall = Math.max(fall, under * density * (0.5 + 0.5 * near));
            sky = Math.max(sky, Math.min(1.0, v.eruption() * 3.0 + density) * (1.0 - smooth(radius + 300.0, radius + 700.0, d)));
            effects(mc, level, v, i, d);
        }
        tremor += (shake - tremor) * 0.2;
        haze += (Math.min(0.72, air) - haze) * 0.03;
        gloom += (Math.min(0.9, dark) - gloom) * 0.03;
        ash += (Math.min(1.0, fall) - ash) * 0.05;
        clouds += (sky - clouds) * 0.02;
        spawnAsh(mc, level, player);
    }

    private static double smooth(double a, double b, double x) {
        double t = Math.max(0.0, Math.min(1.0, (x - a) / (b - a)));
        return t * t * (3.0 - 2.0 * t);
    }

    /** Runs a volcano on by a tick between the server's updates. */
    private static void runOn(Volcano v) {
        v.age++;
        v.phaseTicks++;
        for (Volcano.LavaFlow f : v.flows) {
            Double speed = FRONT_SPEED.get(key(v, f));
            if (speed != null && f.stoppedFor == 0) {
                f.front = Math.min(f.count - 1, f.front + speed);
            } else if (f.stoppedFor > 0) {
                f.stoppedFor++;
            }
        }
    }

    /** Bombs, spatter, dust, steam, lightning and sound from one volcano. */
    private static void effects(Minecraft mc, ClientLevel level, Volcano v, int index, double dist) {
        if (dist > 700.0) {
            return;
        }
        double vent = v.lakeY() + 1.0;
        TextureAtlasSprite ember = StormSprites.ember(RANDOM);
        if (ember != null) {
            for (double[] b : v.bombsAt(v.age)) {
                mc.particleEngine.add(new LavaBombParticle(level, v.x, vent, v.z, b[0], b[1], b[2], true, ember));
            }
            double e = v.eruption();
            if (v.phase == Volcano.Phase.ERUPTING && dist < 400.0) {
                // The fountain's spatter: most of it falls back into the caldera.
                int n = RANDOM.nextDouble() < e * 2.5 % 1.0 ? (int) (e * 2.5) + 1 : (int) (e * 2.5);
                for (int k = 0; k < n; k++) {
                    double a = RANDOM.nextDouble() * Math.PI * 2.0;
                    double h = RANDOM.nextDouble() * 0.35 * e;
                    double up = 0.5 + RANDOM.nextDouble() * 0.9 * e;
                    mc.particleEngine.add(new LavaBombParticle(level, v.x + Math.cos(a) * 2.0, vent, v.z + Math.sin(a) * 2.0, Math.cos(a) * h, up,
                        Math.sin(a) * h, false, StormSprites.ember(RANDOM)));
                }
            }
        }
        if (v.phase == Volcano.Phase.BUILDING && dist < 300.0) {
            // Dust and rock thrown up as the ground heaves.
            for (int k = 0; k < 6; k++) {
                double a = RANDOM.nextDouble() * Math.PI * 2.0;
                double r = Math.sqrt(RANDOM.nextDouble()) * v.baseRadius * Math.min(1.0, v.growth() * 1.6 + 0.2);
                double x = v.x + Math.cos(a) * r;
                double z = v.z + Math.sin(a) * r;
                double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z)) + 0.5;
                level.addParticle(RANDOM.nextInt(3) == 0 ? ParticleTypes.LARGE_SMOKE : ParticleTypes.CAMPFIRE_COSY_SMOKE, x, y, z,
                    0.0, 0.03 + RANDOM.nextDouble() * 0.05, 0.0);
            }
        }
        if (v.phase == Volcano.Phase.AWAKENING && dist < 400.0 && RANDOM.nextInt(2) == 0) {
            // Steam and ash venting from the summit.
            double a = RANDOM.nextDouble() * Math.PI * 2.0;
            double r = RANDOM.nextDouble() * v.calderaRadius;
            level.addParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, v.x + Math.cos(a) * r, vent, v.z + Math.sin(a) * r, 0.0, 0.15, 0.0);
        }
        for (Volcano.LavaFlow f : v.flows) {
            int front = Math.min(f.count - 1, (int) f.front);
            if (front < 0) {
                continue;
            }
            if (f.reachedWater && f.stoppedFor < Volcano.COOL_TICKS && front >= f.count - 2 && dist < 300.0) {
                // Lava into the sea: billows of steam.
                for (int k = 0; k < 3; k++) {
                    level.addParticle(ParticleTypes.CLOUD, f.xs[front] + RANDOM.nextGaussian() * 2.0, f.ys[front] + 0.5,
                        f.zs[front] + RANDOM.nextGaussian() * 2.0, 0.0, 0.12, 0.0);
                }
            }
            if (f.advancing() && dist < 160.0 && RANDOM.nextInt(4) == 0) {
                // Smoke off the hot front, and its crackle.
                level.addParticle(ParticleTypes.SMOKE, f.xs[front] + RANDOM.nextGaussian(), f.ys[front] + 1.2, f.zs[front] + RANDOM.nextGaussian(),
                    0.0, 0.05, 0.0);
                if (RANDOM.nextInt(6) == 0) {
                    level.playLocalSound(BlockPos.containing(f.xs[front], f.ys[front], f.zs[front]), SoundEvents.LAVA_AMBIENT, SoundSource.BLOCKS,
                        1.5F, 0.7F + RANDOM.nextFloat() * 0.3F, false);
                }
            }
        }
        double e = v.eruption();
        if (e > 0.35 && RANDOM.nextDouble() < 0.06 * e) {
            // Lightning in the ash column.
            double y = v.summitY + 30.0 + RANDOM.nextDouble() * v.columnHeight() * 0.7;
            LightningFlashes.volcanic(v.x + RANDOM.nextGaussian() * 18.0, y, v.z + RANDOM.nextGaussian() * 18.0, 20.0 + RANDOM.nextDouble() * 50.0,
                RANDOM);
        }
        double rumble = Math.max(e, v.phase == Volcano.Phase.BUILDING ? 0.8 : 0.0);
        if (rumble > 0.05 && RANDOM.nextInt(40) == 0) {
            // The roar of the eruption, or the ground grinding up: deep booms.
            float volume = (float) Math.min(1.0, rumble * Math.max(0.15, 1.2 - dist / 500.0));
            mc.getSoundManager().play(new SimpleSoundInstance(SoundEvents.LIGHTNING_BOLT_THUNDER.location(), SoundSource.WEATHER, volume,
                0.3F + RANDOM.nextFloat() * 0.15F, RANDOM, false, 0, SoundInstance.Attenuation.NONE, v.x, v.summitY, v.z, false));
        }
    }

    /** Ash falling thick all around under the cloud. */
    private static void spawnAsh(Minecraft mc, ClientLevel level, Player player) {
        if (ash < 0.03) {
            return;
        }
        double[] w = wind(0);
        double wx = w[0] * 0.01;
        double wz = w[1] * 0.01;
        int n = (int) (ash * 14.0) + (RANDOM.nextDouble() < ash * 14.0 % 1.0 ? 1 : 0);
        for (int i = 0; i < n; i++) {
            TextureAtlasSprite sprite = StormSprites.ash(RANDOM);
            if (sprite == null) {
                return;
            }
            double x = player.getX() + (RANDOM.nextDouble() - 0.5) * 40.0 - wx * 60.0;
            double z = player.getZ() + (RANDOM.nextDouble() - 0.5) * 40.0 - wz * 60.0;
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
            double y = Math.max(player.getY(), top) + 2.0 + RANDOM.nextDouble() * 18.0;
            mc.particleEngine.add(new AshParticle(level, x, y, z, wx, wz, 0.0, sprite).volcanic());
        }
    }
}
