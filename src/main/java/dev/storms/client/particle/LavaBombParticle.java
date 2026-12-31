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
    /** The bombs and spatter in flight: drawn by the volcano's mesh as glowing streaks, not as sprites. */
    private static final java.util.List<LavaBombParticle> LIVE = new java.util.ArrayList<>();
    private final boolean bomb;
    private final float size;

    /** The bombs and spatter in flight now. */
    public static java.util.List<LavaBombParticle> live() {
        LIVE.removeIf(p -> !p.isAlive());
        return LIVE;
    }

    /** Whether this is a lava bomb rather than a blob of spatter. */
    public boolean bomb() {
        return bomb;
    }

    /** How big it is across, in blocks. */
    public float size() {
        return size;
    }

    /** How hot it still is: 1 just thrown, falling toward 0.3 as its skin cools in flight. */
    public float heat() {
        return 1.0F - 0.7F * Math.min(1.0F, age / (bomb ? 160.0F : 50.0F));
    }

    /** Where it is between ticks, and how fast it's going (blocks a tick). */
    public double[] at(float partial) {
        return new double[] {xo + (x - xo) * partial, yo + (y - yo) * partial, zo + (z - zo) * partial, xd, yd, zd};
    }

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
        this.size = bomb ? 0.5F + random.nextFloat() * 0.9F : 0.18F + random.nextFloat() * 0.35F;
        this.quadSize = size;
        setSize(0.1F, 0.1F);
        setColor(1.0F, 0.75F, 0.3F);
        if (LIVE.size() < 1500) {
            LIVE.add(this);
        }
    }

    /** Drawn as a streak by VolcanoMesh instead. */
    @Override
    public void extract(net.minecraft.client.renderer.state.level.QuadParticleRenderState state, net.minecraft.client.Camera camera, float partial) {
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
    }

    private void land(double x, double y, double z) {
        remove();
        // It splashes apart in a burst of sparks.
        int sparks = bomb ? 14 : 2;
        TextureAtlasSprite ember = dev.storms.client.particle.StormSprites.ember(random);
        for (int i = 0; ember != null && i < sparks; i++) {
            net.minecraft.client.Minecraft.getInstance().particleEngine.add(new EmberParticle(level, x + random.nextGaussian() * 0.3, y + 0.2,
                z + random.nextGaussian() * 0.3, random.nextGaussian() * 0.08, random.nextGaussian() * 0.08, 0.04 + random.nextDouble() * 0.12,
                ember));
        }
        if (bomb) {
            level.playLocalSound(BlockPos.containing(x, y, z), random.nextBoolean() ? SoundEvents.LAVA_POP : SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.BLOCKS, random.nextBoolean() ? 2.0F : 0.6F, 0.5F + random.nextFloat() * 0.4F, false);
        }
    }
}
