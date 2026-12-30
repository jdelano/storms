package dev.storms.client.particle;

import dev.storms.physics.Noise;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/**
 * A spark thrown up by a fire: white-hot at first, cooling through orange to a dull red as it
 * rises on the fire's heat and drifts off on the wind, flickering, until it winks out.
 */
public final class EmberParticle extends SingleQuadParticle {
    private static final int FULL_BRIGHT = 15728880;
    private final double windX;
    private final double windZ;
    private final double lift;
    private final long seed;

    /**
     * @param windX the wind it drifts on, blocks per tick
     * @param lift how fast the fire's heat carries it up at first, blocks per tick
     */
    public EmberParticle(ClientLevel level, double x, double y, double z, double windX, double windZ, double lift, TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
        this.windX = windX;
        this.windZ = windZ;
        this.lift = lift;
        this.seed = random.nextLong();
        this.xd = windX * 0.5;
        this.yd = lift;
        this.zd = windZ * 0.5;
        this.gravity = 0.0F;
        this.friction = 1.0F;
        this.hasPhysics = false;
        this.lifetime = 25 + random.nextInt(50);
        this.quadSize = 0.035F + random.nextFloat() * 0.06F;
        setSize(0.02F, 0.02F);
    }

    @Override
    protected Layer getLayer() {
        return Layer.TRANSLUCENT;
    }

    @Override
    protected int getLightCoords(float partialTick) {
        return FULL_BRIGHT;
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        double life = (double) age / lifetime;
        double t = age * 0.15;
        // The heat lifts it less as it rises away from the fire; the wind takes it, swirling.
        double ty = lift * (1.0 - life) + 0.01 * Noise.fractal(seed, t * 1.7);
        double tx = windX + 0.04 * Noise.fractal(seed + 1, t);
        double tz = windZ + 0.04 * Noise.fractal(seed + 2, t);
        xd += (tx - xd) * 0.12;
        yd += (ty - yd) * 0.12;
        zd += (tz - zd) * 0.12;
        setPos(x + xd, y + yd, z + zd);
        // Cooling from white-hot through orange to dull red, flickering.
        float heat = (float) (1.0 - life);
        float flicker = 0.75F + 0.25F * (float) Noise.smooth(seed + 3, t * 3.0);
        rCol = Math.min(1.0F, 0.6F + 0.4F * heat + 0.1F);
        gCol = Math.min(1.0F, 0.12F + 0.75F * heat * heat);
        bCol = Math.min(1.0F, 0.02F + 0.45F * heat * heat * heat);
        alpha = Math.min(1.0F, (0.4F + 0.6F * heat) * flicker * Math.min(1.0F, (lifetime - age) / 6.0F));
    }
}
