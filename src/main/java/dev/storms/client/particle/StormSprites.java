package dev.storms.client.particle;

import dev.storms.registry.ModParticles;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.RandomSource;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

/**
 * Sprite sets for the storm particles, captured when the particle providers are (re)created on
 * resource reload so that effect code can build particles directly.
 */
public final class StormSprites {
    /** cloud_0..5, then funnel_0..3, then cloud_slab_0..3 (see particles/storm_cloud.json). */
    public static final int CLOUD_SPRITES = 6;
    public static final int FUNNEL_SPRITES = 4;
    public static final int SLAB_SPRITES = 4;
    private static final int LAST_CLOUD_SPRITE = CLOUD_SPRITES + FUNNEL_SPRITES + SLAB_SPRITES - 1;
    private static SpriteSet cloud;
    private static SpriteSet dust;
    private static SpriteSet rain;
    private static SpriteSet hail;
    /** snow_veil_0..1, then snowflake_0..2 (see particles/snow.json). */
    private static SpriteSet snow;
    private static final int SNOW_VEILS = 2;
    private static final int SNOWFLAKES = 3;
    private static SpriteSet ember;
    private static SpriteSet ash;

    private StormSprites() {
    }

    public static boolean ready() {
        return cloud != null && dust != null && rain != null && hail != null && snow != null;
    }

    public static TextureAtlasSprite cloud(RandomSource random) {
        return cloud.get(random.nextInt(CLOUD_SPRITES), LAST_CLOUD_SPRITE);
    }

    public static TextureAtlasSprite funnel(RandomSource random) {
        return cloud.get(CLOUD_SPRITES + random.nextInt(FUNNEL_SPRITES), LAST_CLOUD_SPRITE);
    }

    /**
     * A wide, flat stretch of cloud, three times wider than tall and flat underneath. A quad
     * reaches out its size each way from its centre; the slab's underside is 0.28 of that size
     * below the centre. Draw it without roll.
     */
    public static TextureAtlasSprite slab(RandomSource random) {
        return cloud.get(CLOUD_SPRITES + FUNNEL_SPRITES + random.nextInt(SLAB_SPRITES), LAST_CLOUD_SPRITE);
    }

    public static TextureAtlasSprite dust(RandomSource random) {
        return dust.get(random);
    }

    public static TextureAtlasSprite rain(RandomSource random) {
        return rain.get(random);
    }

    public static TextureAtlasSprite hail(RandomSource random) {
        return hail.get(random);
    }

    /** A soft, pale haze for a distant curtain of snow. */
    public static TextureAtlasSprite snowVeil(RandomSource random) {
        return snow.get(random.nextInt(SNOW_VEILS), SNOW_VEILS + SNOWFLAKES - 1);
    }

    /** A speck of driven snow. */
    public static TextureAtlasSprite snowflake(RandomSource random) {
        return snow.get(SNOW_VEILS + random.nextInt(SNOWFLAKES), SNOW_VEILS + SNOWFLAKES - 1);
    }

    /** A spark from a fire, or null before the sprites are loaded. */
    public static TextureAtlasSprite ember(RandomSource random) {
        return ember == null ? null : ember.get(random);
    }

    /** A flake of ash, or null before the sprites are loaded. */
    public static TextureAtlasSprite ash(RandomSource random) {
        return ash == null ? null : ash.get(random);
    }

    public static void registerProviders(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(ModParticles.EMBER.get(), sprites -> {
            ember = sprites;
            return (type, level, x, y, z, xa, ya, za, random) -> new EmberParticle(level, x, y, z, xa, za, Math.max(0.02, ya), sprites.get(random));
        });
        event.registerSpriteSet(ModParticles.ASH.get(), sprites -> {
            ash = sprites;
            return (type, level, x, y, z, xa, ya, za, random) -> new AshParticle(level, x, y, z, xa, za, ya, sprites.get(random));
        });
        event.registerSpriteSet(ModParticles.CLOUD.get(), sprites -> {
            cloud = sprites;
            return (type, level, x, y, z, xa, ya, za, random) ->
                new DriftParticle(level, x, y, z, xa, ya, za, 3.0F + random.nextFloat() * 3.0F, 0.6F, cloud(random));
        });
        event.registerSpriteSet(ModParticles.DUST.get(), sprites -> {
            dust = sprites;
            return (type, level, x, y, z, xa, ya, za, random) ->
                new DriftParticle(level, x, y, z, xa, ya, za, 1.0F + random.nextFloat() * 1.5F, 0.45F, sprites.get(random));
        });
        event.registerSpriteSet(ModParticles.RAIN_SHAFT.get(), sprites -> {
            rain = sprites;
            return (type, level, x, y, z, xa, ya, za, random) ->
                new DriftParticle(level, x, y, z, xa, ya, za, 4.0F, 0.35F, sprites.get(random));
        });
        event.registerSpriteSet(ModParticles.HAIL.get(), sprites -> {
            hail = sprites;
            return new HailParticle.Provider(sprites);
        });
        event.registerSpriteSet(ModParticles.SNOW.get(), sprites -> {
            snow = sprites;
            // By command, a flake blown along by the speed given (or a breeze from the west).
            return (type, level, x, y, z, xa, ya, za, random) -> new BlowingSnowParticle(level, x, y, z,
                xa == 0 && za == 0 ? 0.3 : xa, za, snowflake(random));
        });
    }

    /** A free-floating puff, used when storm particles are spawned by command. */
    static final class DriftParticle extends StormParticle {
        DriftParticle(ClientLevel level, double x, double y, double z, double xa, double ya, double za, float size, float shade,
                      TextureAtlasSprite sprite) {
            super(level, x, y, z, sprite);
            this.xd = xa;
            this.yd = ya;
            this.zd = za;
            this.quadSize = size;
            this.lifetime = 80 + random.nextInt(60);
            this.baseAlpha = 0.7F;
            this.fadeIn = 10;
            this.fadeOut = 40;
            setColor(shade, shade, shade);
        }

        @Override
        protected void update() {
            x += xd;
            y += yd;
            z += zd;
            xd *= 0.96;
            yd *= 0.96;
            zd *= 0.96;
        }
    }
}
