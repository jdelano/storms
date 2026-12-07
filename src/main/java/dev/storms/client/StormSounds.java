package dev.storms.client;

import dev.storms.physics.Noise;
import dev.storms.registry.ModSounds;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoState;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * Storm audio. Each tornado has a continuous roar placed on the nearest part of its funnel, so
 * it pans correctly as it moves; loudness follows our own distance law rather than the vanilla
 * 16-block falloff, since a strong tornado is audible kilometres away. Wind noise follows the
 * wind speed where the player stands, and hail clatters while it falls.
 */
public final class StormSounds {
    private static final Map<Integer, TornadoRoar> ROARS = new HashMap<>();
    private static LoopSound wind;
    private static LoopSound hail;
    private static double hailLevel;

    private StormSounds() {
    }

    public static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            stopAll();
            return;
        }
        Vec3 cam = mc.gameRenderer.getMainCamera().position();

        // Tornado roars.
        for (StormState s : ClientStormManager.storms()) {
            TornadoState t = s.tornado;
            if (t == null) {
                continue;
            }
            TornadoRoar roar = ROARS.get(t.id);
            if (roar == null || roar.isStopped()) {
                if (Math.hypot(t.x - cam.x, t.z - cam.z) < 900.0) {
                    roar = new TornadoRoar(s.id, t.id, mc.level.getRandom());
                    ROARS.put(t.id, roar);
                    mc.getSoundManager().play(roar);
                }
            }
        }
        ROARS.values().removeIf(AbstractTickableSoundInstance::isStopped);

        // Wind where the player stands.
        double windVolume = Noise.smoothstep(7.0, 50.0, LocalWeather.windSpeed());
        float windPitch = (float) (0.75 + Math.min(0.5, LocalWeather.windSpeed() / 120.0));
        wind = keepPlaying(mc, wind, ModSounds.STORM_WIND.get(), windVolume * 0.9, windPitch);

        double h = 0.0;
        for (StormState s : ClientStormManager.storms()) {
            h = Math.max(h, s.hailAt(cam.x, cam.z));
        }
        hailLevel += (h - hailLevel) * 0.1;
        hail = keepPlaying(mc, hail, ModSounds.HAIL.get(), Noise.smoothstep(0.04, 0.6, hailLevel) * 0.8, 1.0F);
    }

    private static LoopSound keepPlaying(Minecraft mc, LoopSound sound, SoundEvent event, double volume, float pitch) {
        if (volume > 0.01 && (sound == null || sound.isStopped())) {
            sound = new LoopSound(event, mc.level.getRandom());
            mc.getSoundManager().play(sound);
        }
        if (sound != null) {
            sound.target = (float) volume;
            sound.targetPitch = pitch;
        }
        return sound;
    }

    public static void stopAll() {
        ROARS.values().forEach(TornadoRoar::finish);
        ROARS.clear();
        if (wind != null) {
            wind.target = 0;
            wind = null;
        }
        if (hail != null) {
            hail.target = 0;
            hail = null;
        }
    }

    /** A looping, non-positional ambience whose volume and pitch glide toward targets. */
    static final class LoopSound extends AbstractTickableSoundInstance {
        float target;
        float targetPitch = 1.0F;
        private int silentTicks;

        LoopSound(SoundEvent event, RandomSource random) {
            super(event, SoundSource.WEATHER, random);
            this.looping = true;
            this.delay = 0;
            this.volume = 0.0F;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            volume += (target - volume) * 0.08F;
            pitch += (targetPitch - pitch) * 0.05F;
            if (target <= 0.01F && volume < 0.01F) {
                if (++silentTicks > 40) {
                    stop();
                }
            } else {
                silentTicks = 0;
            }
        }
    }

    /** The roar of one tornado. */
    static final class TornadoRoar extends AbstractTickableSoundInstance {
        private final int stormId;
        private final int tornadoId;
        private final double[] axis = new double[2];
        private boolean finishing;

        TornadoRoar(int stormId, int tornadoId, RandomSource random) {
            super(ModSounds.TORNADO_ROAR.get(), SoundSource.WEATHER, random);
            this.stormId = stormId;
            this.tornadoId = tornadoId;
            this.looping = true;
            this.delay = 0;
            this.volume = 0.0F;
            this.attenuation = SoundInstance.Attenuation.NONE;
        }

        void finish() {
            finishing = true;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            Minecraft mc = Minecraft.getInstance();
            TornadoState t = finishing ? null : ClientStormManager.tornado(stormId, tornadoId);
            if (t == null || mc.level == null) {
                volume *= 0.9F;
                if (volume < 0.01F) {
                    stop();
                }
                return;
            }
            Vec3 cam = mc.gameRenderer.getMainCamera().position();
            // Nearest point on the funnel: the axis at the listener's height (within the funnel).
            double y = Noise.clamp(cam.y, t.groundY, t.groundY + t.height() * 0.6);
            t.axisCenter(y, axis);
            x = axis[0];
            this.y = y;
            z = axis[1];
            double d = Math.sqrt((x - cam.x) * (x - cam.x) + (y - cam.y) * (y - cam.y) + (z - cam.z) * (z - cam.z));
            double strength = 0.25 + 0.75 * Noise.smoothstep(20.0, 85.0, t.vMax);
            double reach = 70.0 + 3.0 * t.coreRadius;
            double target = strength / (1.0 + Math.pow(d / reach, 1.6));
            volume += (float) ((Math.min(1.0, target) - volume) * 0.1);
            // Bigger vortices roar deeper.
            pitch = (float) Noise.clamp(1.15 - t.coreRadius / 120.0, 0.72, 1.1);
        }
    }
}
