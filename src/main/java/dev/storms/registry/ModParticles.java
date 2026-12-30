package dev.storms.registry;

import dev.storms.Storms;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Particle types. Storm visuals are spawned directly by client code (they need to follow live
 * tornado state); the types exist so their sprites are loaded into the particle atlas and so they
 * can be tried with /particle.
 */
public final class ModParticles {
    public static final DeferredRegister<ParticleType<?>> PARTICLES = DeferredRegister.create(Registries.PARTICLE_TYPE, Storms.MODID);

    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> CLOUD = PARTICLES.register("storm_cloud", () -> new SimpleParticleType(true));
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> DUST = PARTICLES.register("storm_dust", () -> new SimpleParticleType(true));
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> RAIN_SHAFT = PARTICLES.register("rain_shaft", () -> new SimpleParticleType(true));
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> HAIL = PARTICLES.register("hailstone", () -> new SimpleParticleType(false));
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> SNOW = PARTICLES.register("snow", () -> new SimpleParticleType(false));
    /** A glowing spark rising from a fire, flickering out as it cools. */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> EMBER = PARTICLES.register("ember", () -> new SimpleParticleType(false));
    /** A flake of ash, tumbling down on the wind. */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> ASH = PARTICLES.register("ash", () -> new SimpleParticleType(false));

    private ModParticles() {
    }
}
