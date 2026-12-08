package dev.storms.client.particle;

import dev.storms.physics.Noise;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * A flake of snow driven by a blizzard's wind, or a grain of sand driven by a sand storm's.
 * Blizzard snow falls slowly (about 1 m/s) but is blown sideways many times faster, so near the
 * ground it streams past almost level, swirling in the gusts. It vanishes where it lands or meets
 * a wall.
 */
public final class BlowingSnowParticle extends SingleQuadParticle {
    /** Fall speed in still air, blocks per tick. */
    private static final double FALL = 0.06;

    private final double windX;
    private final double windZ;
    private final long seed;

    /**
     * @param windX wind toward +x at spawn, blocks per tick
     * @param windZ wind toward +z at spawn, blocks per tick
     */
    public BlowingSnowParticle(ClientLevel level, double x, double y, double z, double windX, double windZ, TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
        this.windX = windX;
        this.windZ = windZ;
        this.seed = random.nextLong();
        this.xd = windX;
        this.yd = -FALL;
        this.zd = windZ;
        this.gravity = 0.0F;
        this.friction = 1.0F;
        this.hasPhysics = false;
        this.lifetime = 50 + random.nextInt(50);
        this.quadSize = 0.035F + random.nextFloat() * 0.045F;
        setSize(0.05F, 0.05F);
        float s = 0.93F + random.nextFloat() * 0.07F;
        setColor(s, s, Math.min(1.0F, s * 1.03F));
    }

    /** Makes this a grain of sand: smaller, and the colour of the desert. */
    public BlowingSnowParticle sand() {
        this.quadSize = 0.02F + random.nextFloat() * 0.03F;
        float s = 0.75F + random.nextFloat() * 0.2F;
        setColor(s, s * 0.8F, s * 0.56F);
        return this;
    }

    @Override
    protected Layer getLayer() {
        return Layer.bySprite(sprite);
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
        // Gusts and eddies: the wind's speed and direction wander, and flakes bob up and down.
        double t = age * 0.08;
        double gust = 1.0 + 0.35 * Noise.fractal(seed, t);
        double swirl = 0.25 * Noise.fractal(seed + 1, t * 1.3);
        double tx = (windX - windZ * swirl) * gust;
        double tz = (windZ + windX * swirl) * gust;
        double ty = -FALL + 0.05 * Noise.fractal(seed + 2, t * 1.7);
        xd += (tx - xd) * 0.25;
        yd += (ty - yd) * 0.25;
        zd += (tz - zd) * 0.25;
        double nx = x + xd;
        double ny = y + yd;
        double nz = z + zd;
        BlockPos next = BlockPos.containing(nx, ny, nz);
        if (ny <= level.getHeight(Heightmap.Types.MOTION_BLOCKING, next.getX(), next.getZ())
            || !level.getBlockState(next).getCollisionShape(level, next).isEmpty()) {
            remove();
            return;
        }
        setPos(nx, ny, nz);
    }
}
