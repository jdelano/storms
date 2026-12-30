package dev.storms.client;

import dev.storms.client.particle.EmberParticle;
import dev.storms.client.particle.LavaBombParticle;
import dev.storms.client.particle.StormSprites;
import dev.storms.network.HazardSyncPayload;
import dev.storms.sim.Meteor;
import dev.storms.sim.Sinkhole;
import dev.storms.sim.Slide;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The meteors, landslides, avalanches and sinkholes the server has sent, run on between its
 * updates, and what they do around the player: a meteor's roar as it streaks over, the blinding
 * flash and the shake of its impact, the boom arriving as long after as the sound takes to travel,
 * the dust over its crater; sparks off the fireball and glowing debris thrown out; the rumble and
 * tumbling rocks of a landslide, the roar of an avalanche; the cracking and crumbling of a sinkhole.
 */
public final class ClientHazards {
    /** Speed of sound, blocks a tick. */
    private static final double SOUND = 17.0;
    private static final List<Meteor> METEORS = new ArrayList<>();
    private static final List<Slide> SLIDES = new ArrayList<>();
    private static final List<Sinkhole> HOLES = new ArrayList<>();
    private static final List<Sound> SOUNDS = new ArrayList<>();
    private static final java.util.Set<Integer> HEARD = new java.util.HashSet<>();
    private static final RandomSource RANDOM = RandomSource.create();
    private static double flash;
    private static double shake;
    private static double dust;
    private static long ticks;

    private record Sound(long at, Identifier sound, float volume, float pitch, double x, double y, double z) {
    }

    private ClientHazards() {
    }

    public static void apply(HazardSyncPayload p) {
        METEORS.clear();
        METEORS.addAll(p.meteors());
        SLIDES.clear();
        SLIDES.addAll(p.slides());
        HOLES.clear();
        HOLES.addAll(p.sinkholes());
    }

    public static void clear() {
        METEORS.clear();
        SLIDES.clear();
        HOLES.clear();
        SOUNDS.clear();
        HEARD.clear();
        flash = 0.0;
        shake = 0.0;
        dust = 0.0;
    }

    public static List<Meteor> meteors() {
        return METEORS;
    }

    public static List<Slide> slides() {
        return SLIDES;
    }

    public static List<Sinkhole> sinkholes() {
        return HOLES;
    }

    /** 0..1 how blinding a meteor's flash is now. */
    public static double flash() {
        return flash;
    }

    /** 0..1 how hard the blast of an impact, or a slide close by, shakes the view. */
    public static double shake() {
        return shake;
    }

    /** 0..1 how thick the dust thrown up by an impact or a slide is at the camera. */
    public static double dust() {
        return dust;
    }

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        Player player = mc.player;
        if (level == null || player == null || mc.isPaused()) {
            return;
        }
        ticks++;
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();
        double newFlash = 0.0;
        double newShake = 0.0;
        double newDust = 0.0;
        for (Meteor m : METEORS) {
            m.age++;
            double d = Math.hypot(m.x - px, m.z - pz);
            if (m.age == 1 && HEARD.add(m.id)) {
                // The roar as it tears through the air, from wherever it is in the sky.
                double[] head = m.position(20);
                SOUNDS.add(new Sound(ticks + 15, SoundEvents.ELYTRA_FLYING.location(), (float) Math.min(1.0, 0.25 + m.size * 0.08), 0.5F,
                    head[0], head[1], head[2]));
            }
            if (m.age == Meteor.FALL_TICKS) {
                impactSounds(m, d);
            }
            if (m.age >= 0 && m.age < Meteor.FALL_TICKS) {
                trailSparks(mc, level, m, d);
            }
            int t = m.sinceImpact();
            if (t >= 0) {
                double reach = 300.0 + 80.0 * m.size;
                newFlash = Math.max(newFlash, m.flash(t) * Math.max(0.0, 1.0 - d / reach) * (m.fragment ? 0.4 : 1.0));
                // The blast wave arrives as fast as sound.
                double arrive = d / SOUND;
                if (t >= arrive && t < arrive + 30) {
                    double s = Math.max(0.0, 1.0 - d / (m.blastRadius() * 3.0)) * Math.min(1.0, m.size / 3.0);
                    newShake = Math.max(newShake, s * Math.exp(-(t - arrive) / 10.0));
                }
                if (t < 3) {
                    debris(mc, level, m, t);
                }
                double cloud = Math.max(0.0, 1.0 - d / (m.craterRadius() * 3.5)) * Math.max(0.0, 1.0 - t / (double) Meteor.AFTER_TICKS);
                newDust = Math.max(newDust, cloud * Math.min(1.0, m.size / 2.0) * 0.8);
            }
        }
        for (Slide s : SLIDES) {
            s.step(1);
            int f = Math.min(s.count - 1, (int) s.front);
            double d = Math.hypot(s.xs[f] - px, s.zs[f] - pz);
            if (s.moving()) {
                slideEffects(mc, level, s, f, d);
                newShake = Math.max(newShake, 0.25 * Math.max(0.0, 1.0 - d / 60.0));
            }
            double cloud = Math.max(0.0, 1.0 - d / (s.width * 2.5)) * Math.max(0.0, 1.0 - s.stoppedFor / 400.0);
            newDust = Math.max(newDust, cloud * (s.kind == Slide.Kind.AVALANCHE ? 0.9 : 0.6));
        }
        for (Sinkhole h : HOLES) {
            h.age++;
            holeEffects(mc, level, h, Math.hypot(h.x - px, h.z - pz));
        }
        flash = Math.max(newFlash, flash * 0.85);
        shake += (newShake - shake) * 0.4;
        dust += (newDust - dust) * (newDust > dust ? 0.1 : 0.02);
        Iterator<Sound> it = SOUNDS.iterator();
        while (it.hasNext()) {
            Sound s = it.next();
            if (s.at <= ticks) {
                mc.getSoundManager().play(new SimpleSoundInstance(s.sound, SoundSource.WEATHER, s.volume, s.pitch, RANDOM, false, 0,
                    SoundInstance.Attenuation.NONE, s.x, s.y, s.z, false));
                it.remove();
            }
        }
        if (HEARD.size() > 200) {
            HEARD.clear();
        }
    }

    /** The boom, as long after the flash as sound takes to arrive: louder and deeper the bigger it was. */
    private static void impactSounds(Meteor m, double d) {
        if (d > m.soundRange()) {
            return;
        }
        long at = ticks + (long) (d / SOUND);
        float near = (float) Math.max(0.08, Math.min(1.0, 1.25 - d / m.soundRange()));
        float pitch = (float) Math.max(0.3, 0.85 - 0.035 * m.size);
        SOUNDS.add(new Sound(at, SoundEvents.GENERIC_EXPLODE.value().location(), Math.min(1.0F, near * (0.6F + 0.05F * (float) m.size)), pitch,
            m.x, m.y + 5, m.z));
        if (m.size >= 1.5) {
            SOUNDS.add(new Sound(at + 2, SoundEvents.LIGHTNING_BOLT_THUNDER.location(), near, (float) Math.max(0.3, 0.6 - 0.02 * m.size),
                m.x, m.y + 5, m.z));
        }
        if (m.size >= 6.0) {
            // The biggest roll on and on.
            SOUNDS.add(new Sound(at + 12, SoundEvents.LIGHTNING_BOLT_THUNDER.location(), near * 0.8F, 0.35F, m.x, m.y + 5, m.z));
            SOUNDS.add(new Sound(at + 30, SoundEvents.GENERIC_EXPLODE.value().location(), near * 0.6F, 0.3F, m.x, m.y + 5, m.z));
        }
    }

    /** Sparks shed by the fireball as it comes in. */
    private static void trailSparks(Minecraft mc, ClientLevel level, Meteor m, double d) {
        TextureAtlasSprite sprite = StormSprites.ember(RANDOM);
        if (sprite == null) {
            return;
        }
        double[] head = m.position(m.age);
        double hd = Math.hypot(head[0] - mc.player.getX(), head[2] - mc.player.getZ());
        if (hd > 400.0) {
            return;
        }
        int n = 2 + (int) (m.size * 1.5);
        double[] dir = m.direction();
        for (int i = 0; i < n; i++) {
            double back = RANDOM.nextDouble() * Meteor.SPEED;
            double r = m.size * 0.6;
            mc.particleEngine.add(new EmberParticle(level, head[0] - dir[0] * back + RANDOM.nextGaussian() * r, head[1] - dir[1] * back
                + RANDOM.nextGaussian() * r, head[2] - dir[2] * back + RANDOM.nextGaussian() * r, dir[0] * 0.4, dir[2] * 0.4, -0.05, sprite));
        }
    }

    /** Glowing debris and rock thrown out of the crater, and spray from the sea. */
    private static void debris(Minecraft mc, ClientLevel level, Meteor m, int t) {
        TextureAtlasSprite sprite = StormSprites.ember(RANDOM);
        int n = (int) Math.min(80, 8 + m.size * 8);
        for (int i = 0; i < n; i++) {
            double a = RANDOM.nextDouble() * Math.PI * 2.0;
            double up = 0.4 + RANDOM.nextDouble() * (0.6 + 0.12 * m.size);
            double out = 0.3 + RANDOM.nextDouble() * (0.5 + 0.08 * m.size);
            if (m.ocean) {
                level.addParticle(ParticleTypes.CLOUD, m.x, m.y + 1.0, m.z, Math.cos(a) * out * 0.5, up, Math.sin(a) * out * 0.5);
                level.addParticle(ParticleTypes.SPLASH, m.x + Math.cos(a) * 3, m.y + 1.0, m.z + Math.sin(a) * 3, Math.cos(a) * out, up, Math.sin(a) * out);
            } else if (sprite != null && RANDOM.nextInt(2) == 0) {
                mc.particleEngine.add(new LavaBombParticle(level, m.x, m.y + 1.0, m.z, Math.cos(a) * out, up, Math.sin(a) * out, RANDOM.nextInt(4) == 0,
                    sprite));
            } else {
                BlockState st = RANDOM.nextBoolean() ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
                level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, st), m.x, m.y + 1.0, m.z, Math.cos(a) * out, up, Math.sin(a) * out);
            }
        }
    }

    /** Rocks tumbling and dust kicked up at a slide's front, and its roar. */
    private static void slideEffects(Minecraft mc, ClientLevel level, Slide s, int f, double d) {
        if (d > 220.0) {
            return;
        }
        boolean snow = s.kind == Slide.Kind.AVALANCHE;
        int n = d < 80.0 ? 6 : 2;
        for (int i = 0; i < n; i++) {
            int p = Math.max(0, f - RANDOM.nextInt(8));
            double half = s.widths[p] * 0.5;
            double x = s.xs[p] + RANDOM.nextGaussian() * half * 0.5;
            double z = s.zs[p] + RANDOM.nextGaussian() * half * 0.5;
            double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z)) + 0.5;
            BlockState st = snow ? Blocks.SNOW_BLOCK.defaultBlockState() : RANDOM.nextBoolean() ? Blocks.DIRT.defaultBlockState()
                : RANDOM.nextBoolean() ? Blocks.STONE.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
            double v = s.frontSpeed();
            int next = Math.min(s.count - 1, p + 1);
            double dx = s.xs[next] - s.xs[p];
            double dz = s.zs[next] - s.zs[p];
            level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, st), x, y, z, dx * v, 0.2 + RANDOM.nextDouble() * 0.3, dz * v);
            if (snow) {
                level.addParticle(ParticleTypes.SNOWFLAKE, x, y + RANDOM.nextDouble() * 4.0, z, dx * v, 0.05, dz * v);
            }
        }
        if (RANDOM.nextInt(12) == 0) {
            float volume = (float) Math.max(0.1, Math.min(1.0, 1.1 - d / 200.0));
            mc.getSoundManager().play(new SimpleSoundInstance(SoundEvents.LIGHTNING_BOLT_THUNDER.location(), SoundSource.BLOCKS, volume * 0.7F,
                snow ? 0.5F : 0.35F, RANDOM, false, 0, SoundInstance.Attenuation.NONE, s.xs[f], s.ys[f], s.zs[f], false));
        }
        if (d < 60.0 && RANDOM.nextInt(3) == 0) {
            level.playLocalSound(BlockPos.containing(s.xs[f], s.ys[f], s.zs[f]), snow ? SoundEvents.SNOW_BREAK : SoundEvents.GRAVEL_BREAK,
                SoundSource.BLOCKS, 1.5F, 0.5F + RANDOM.nextFloat() * 0.4F, false);
        }
    }

    /** The ground cracking and grinding over the hollow, then falling in, its edges crumbling. */
    private static void holeEffects(Minecraft mc, ClientLevel level, Sinkhole h, double d) {
        if (d > 200.0) {
            return;
        }
        Sinkhole.Phase phase = h.phase();
        if (phase == Sinkhole.Phase.CRACKING) {
            if (RANDOM.nextInt(10) == 0) {
                double a = RANDOM.nextDouble() * Math.PI * 2.0;
                double r = RANDOM.nextDouble() * h.crackReach();
                level.addParticle(ParticleTypes.POOF, h.x + Math.cos(a) * r, h.surfaceY + 0.2, h.z + Math.sin(a) * r, 0, 0.02, 0);
                level.playLocalSound(BlockPos.containing(h.x, h.surfaceY, h.z), SoundEvents.GRAVEL_BREAK, SoundSource.BLOCKS, 1.0F,
                    0.5F + RANDOM.nextFloat() * 0.3F, false);
            }
            if (RANDOM.nextInt(30) == 0) {
                mc.getSoundManager().play(new SimpleSoundInstance(SoundEvents.LIGHTNING_BOLT_THUNDER.location(), SoundSource.BLOCKS, 0.35F, 0.3F,
                    RANDOM, false, 0, SoundInstance.Attenuation.NONE, h.x, h.surfaceY, h.z, false));
            }
        } else if (phase == Sinkhole.Phase.COLLAPSING || phase == Sinkhole.Phase.CRUMBLING) {
            boolean collapsing = phase == Sinkhole.Phase.COLLAPSING;
            int n = collapsing ? 8 : (RANDOM.nextInt(4) == 0 ? 1 : 0);
            for (int i = 0; i < n; i++) {
                double a = RANDOM.nextDouble() * Math.PI * 2.0;
                double r = h.edge(a) * (0.9 + RANDOM.nextDouble() * 0.1);
                double x = h.x + Math.cos(a) * r;
                double z = h.z + Math.sin(a) * r;
                level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DIRT.defaultBlockState()), x, h.surfaceY - RANDOM.nextDouble() * 3.0, z,
                    -Math.cos(a) * 0.05, -0.2, -Math.sin(a) * 0.05);
                if (collapsing || RANDOM.nextInt(3) == 0) {
                    level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, h.x + Math.cos(a) * r * 0.5, h.surfaceY - h.depth * 0.5, h.z + Math.sin(a) * r * 0.5,
                        0, 0.08, 0);
                }
            }
            if (!collapsing && RANDOM.nextInt(25) == 0) {
                level.playLocalSound(BlockPos.containing(h.x, h.surfaceY, h.z), SoundEvents.GRAVEL_BREAK, SoundSource.BLOCKS, 1.2F,
                    0.6F + RANDOM.nextFloat() * 0.3F, false);
            }
        }
    }
}
