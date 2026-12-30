package dev.storms.client.particle;

import dev.storms.physics.Noise;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * A flake of ash from a fire: pale grey or charred dark, it drifts down slowly on the wind,
 * fluttering and tumbling as it goes, and settles where it lands.
 */
public final class AshParticle extends SingleQuadParticle {
    private final double windX;
    private final double windZ;
    private final double fall;
    private final long seed;
    private final float spin;

    /**
     * @param windX the wind it drifts on, blocks per tick
     * @param rise to start rising first (on a fire's heat), blocks per tick; 0 to start falling
     */
    public AshParticle(ClientLevel level, double x, double y, double z, double windX, double windZ, double rise, TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
        this.windX = windX;
        this.windZ = windZ;
        this.seed = random.nextLong();
        this.fall = 0.012 + random.nextDouble() * 0.028;
        this.xd = windX;
        this.yd = rise > 0 ? rise : -fall;
        this.zd = windZ;
        this.gravity = 0.0F;
        this.friction = 1.0F;
        this.hasPhysics = false;
        this.lifetime = 120 + random.nextInt(160);
        this.quadSize = 0.035F + random.nextFloat() * 0.075F;
        this.spin = (random.nextFloat() - 0.5F) * 0.3F;
        this.roll = random.nextFloat() * 6.28F;
        this.oRoll = roll;
        setSize(0.02F, 0.02F);
        // Most is pale grey; some is charred near black.
        float s = random.nextFloat() < 0.25F ? 0.18F + random.nextFloat() * 0.15F : 0.55F + random.nextFloat() * 0.4F;
        setColor(s, s * 0.98F, s * 0.95F);
    }

    /** Makes this volcanic ash: grey grit, falling a little faster. */
    public AshParticle volcanic() {
        float s = 0.3F + random.nextFloat() * 0.3F;
        setColor(s, s * 0.97F, s * 0.94F);
        this.quadSize *= 0.8F;
        return this;
    }

    @Override
    protected Layer getLayer() {
        return Layer.TRANSLUCENT;
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        oRoll = roll;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        double t = age * 0.06;
        // Fluttering: the flake rocks and slides sideways as it falls, and the wind gusts.
        double gust = 1.0 + 0.4 * Noise.fractal(seed, t);
        double tx = windX * gust + 0.015 * Noise.fractal(seed + 1, t * 2.3);
        double tz = windZ * gust + 0.015 * Noise.fractal(seed + 2, t * 2.3);
        double ty = -fall + 0.012 * Noise.fractal(seed + 3, t * 3.1);
        xd += (tx - xd) * 0.08;
        yd += (ty - yd) * 0.05;
        zd += (tz - zd) * 0.08;
        roll += spin * (1.0F + (float) Noise.fractal(seed + 4, t));
        double nx = x + xd;
        double ny = y + yd;
        double nz = z + zd;
        BlockPos next = BlockPos.containing(nx, ny, nz);
        if (ny <= level.getHeight(Heightmap.Types.MOTION_BLOCKING, next.getX(), next.getZ()) + 0.02) {
            // Settled: it lies a moment, then is gone.
            if (lifetime - age > 30) {
                lifetime = age + 30;
            }
            xd = 0;
            yd = 0;
            zd = 0;
            return;
        }
        setPos(nx, ny, nz);
        alpha = Math.min(1.0F, Math.min(age / 10.0F, (lifetime - age) / 20.0F));
    }
}
