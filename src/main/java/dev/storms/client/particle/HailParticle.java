package dev.storms.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;

/**
 * A falling hailstone. Hail falls at close to its terminal velocity (about 20–30 m/s for
 * golf-ball sized stones), bounces off the ground and comes to rest, and lies there a while
 * (heavy hail whitens the ground) before it melts away. Into water it plunges with a little
 * splash and sinks; into lava it hisses away.
 */
public final class HailParticle extends SingleQuadParticle {
    /** Ticks a hailstone lies on the ground, at least, and the last of them it spends melting. */
    private static final int REST = 300;
    private static final int MELT = 100;

    private int bounces;
    private boolean resting;
    private float size;

    public HailParticle(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.gravity = 0.0F;
        this.friction = 1.0F;
        this.hasPhysics = false;
        this.lifetime = 60 + random.nextInt(40);
        this.quadSize = 0.045F + random.nextFloat() * 0.06F;
        setSize(0.1F, 0.1F);
        float s = 0.9F + random.nextFloat() * 0.1F;
        setColor(s, s, s);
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
        if (resting) {
            int left = lifetime - age;
            if (left < MELT) {
                quadSize = size * (float) Math.sqrt(left / (double) MELT);
            }
            return;
        }
        yd = Math.max(yd - 0.04, -1.4);
        double nx = x + xd;
        double ny = y + yd;
        double nz = z + zd;
        int bx = (int) Math.floor(nx);
        int bz = (int) Math.floor(nz);
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
        if (ny <= ground + 0.05 && yd < 0) {
            // The heightmap counts water as solid: a stone landing on it goes in, not off.
            FluidState fluid = level.getFluidState(new BlockPos(bx, ground - 1, bz));
            if (!fluid.isEmpty()) {
                double surface = ground - 1 + fluid.getHeight(level, new BlockPos(bx, ground - 1, bz));
                if (fluid.is(FluidTags.WATER)) {
                    for (int i = 0; i < 3; i++) {
                        level.addParticle(ParticleTypes.SPLASH, nx, surface + 0.05, nz, (random.nextDouble() - 0.5) * 0.1, 0.12,
                            (random.nextDouble() - 0.5) * 0.1);
                    }
                } else {
                    level.addParticle(ParticleTypes.SMOKE, nx, surface + 0.1, nz, 0.0, 0.05, 0.0);
                }
                remove();
                return;
            }
            ny = ground + 0.05;
            if (yd < -0.15 && bounces < 2) {
                bounces++;
                yd = -yd * 0.32;
                xd = xd * 0.5 + (random.nextDouble() - 0.5) * 0.12;
                zd = zd * 0.5 + (random.nextDouble() - 0.5) * 0.12;
            } else {
                resting = true;
                xd = 0;
                yd = 0;
                zd = 0;
                lifetime = age + REST + random.nextInt(200);
                size = quadSize;
            }
        }
        setPos(nx, ny, nz);
    }

    /** Provider so hail can also be spawned with {@code /particle storms:hailstone}. */
    public static final class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public HailParticle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                           double xa, double ya, double za, RandomSource random) {
            return new HailParticle(level, x, y, z, xa, ya == 0 ? -1.2 : ya, za, sprites.get(random));
        }
    }
}
