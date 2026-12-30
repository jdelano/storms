package dev.storms.client.particle;

import dev.storms.sim.Volcano;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * A lava bomb, or a blob of spatter from the fountain: a gobbet of glowing magma flying on its
 * arc, cooling from yellow-orange to red as it goes and trailing smoke, that bursts in a shower of
 * sparks where it lands.
 */
public final class LavaBombParticle extends SingleQuadParticle {
    private static final int FULL_BRIGHT = 15728880;
    private final boolean bomb;

    public LavaBombParticle(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, boolean bomb,
                            TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
        this.bomb = bomb;
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.gravity = 0.0F;
        this.friction = 1.0F;
        this.hasPhysics = false;
        this.lifetime = 600;
        this.quadSize = bomb ? 0.9F + random.nextFloat() * 1.4F : 0.25F + random.nextFloat() * 0.45F;
        setSize(0.1F, 0.1F);
        setColor(1.0F, 0.75F, 0.3F);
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
        yd -= Volcano.GRAVITY;
        double nx = x + xd;
        double ny = y + yd;
        double nz = z + zd;
        if (yd < 0) {
            int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(nx), (int) Math.floor(nz));
            if (ny <= ground) {
                land(nx, ground, nz);
                return;
            }
        }
        setPos(nx, ny, nz);
        // Cooling as it flies: yellow-orange to a deep red skin.
        float cool = Math.min(1.0F, age / (bomb ? 120.0F : 40.0F));
        rCol = 1.0F;
        gCol = 0.75F - 0.55F * cool;
        bCol = 0.3F - 0.28F * cool;
        alpha = 1.0F;
        if (bomb && age % 2 == 0) {
            level.addParticle(random.nextInt(3) == 0 ? ParticleTypes.LARGE_SMOKE : ParticleTypes.SMOKE, x, y, z, xd * 0.1, 0.02, zd * 0.1);
        }
    }

    private void land(double x, double y, double z) {
        remove();
        int sparks = bomb ? 10 : 2;
        for (int i = 0; i < sparks; i++) {
            level.addParticle(ParticleTypes.LAVA, x, y + 0.2, z, 0, 0, 0);
        }
        if (bomb) {
            for (int i = 0; i < 4; i++) {
                level.addParticle(ParticleTypes.LARGE_SMOKE, x + random.nextGaussian() * 0.5, y + 0.5, z + random.nextGaussian() * 0.5, 0, 0.06, 0);
            }
            level.playLocalSound(BlockPos.containing(x, y, z), random.nextBoolean() ? SoundEvents.LAVA_POP : SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.BLOCKS, random.nextBoolean() ? 2.0F : 0.6F, 0.5F + random.nextFloat() * 0.4F, false);
        }
    }
}
