package dev.storms.client.particle;

import dev.storms.client.render.StormRenderPipelines;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Base class for the large, soft sprites that make up clouds, funnels and dust. They live in
 * their own particle group, which sorts them back to front and draws them with the storm cloud
 * pipeline (see {@link StormRenderPipelines}).
 */
public abstract class StormParticle extends SingleQuadParticle {
    public static final ParticleRenderType GROUP = new ParticleRenderType("storms:storm_volume");
    private static final int FULL_BRIGHT_SKY = 15728640;

    protected float baseAlpha = 1.0F;
    protected int fadeIn = 10;
    protected int fadeOut = 20;
    /** Set to begin fading out early (e.g. when the storm that owns this has moved on). */
    protected int dyingTicks = -1;
    private int light = FULL_BRIGHT_SKY;
    private int lightAge = 1000;
    /**
     * Opacity is raised to make up for drawing fewer sprites (see {@code ShaderCompat.detailScale}):
     * with a share s of the sprites, each one's transparency is raised to the power 1/s, so a stack
     * of them lets through about as much light as the full number would.
     */
    static float opacityExponent = 1.0F;
    /** Population this particle is counted in, so emitters can keep a steady number alive. */
    Population population;

    protected StormParticle(ClientLevel level, double x, double y, double z, TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
        this.hasPhysics = false;
        this.gravity = 0.0F;
        this.friction = 1.0F;
        this.xd = 0;
        this.yd = 0;
        this.zd = 0;
    }

    /** Counts this particle in a population; it is uncounted when it dies. */
    public StormParticle countIn(Population population) {
        this.population = population;
        population.count++;
        return this;
    }

    @Override
    public ParticleRenderType getGroup() {
        return GROUP;
    }

    @Override
    protected Layer getLayer() {
        return StormRenderPipelines.CLOUD_LAYER;
    }

    public double px() {
        return x;
    }

    public double py() {
        return y;
    }

    public double pz() {
        return z;
    }

    public double interpX(float pt) {
        return Mth.lerp(pt, xo, x);
    }

    public double interpY(float pt) {
        return Mth.lerp(pt, yo, y);
    }

    public double interpZ(float pt) {
        return Mth.lerp(pt, zo, z);
    }

    public float size() {
        return quadSize;
    }

    /** Begins fading out over {@code ticks}, then dies. */
    public void fadeAway(int ticks) {
        if (dyingTicks < 0) {
            dyingTicks = Math.max(1, ticks);
            fadeOut = dyingTicks;
        }
    }

    @Override
    public void remove() {
        if (!removed && population != null) {
            population.count--;
        }
        super.remove();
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
        if (dyingTicks >= 0) {
            if (--dyingTicks <= 0) {
                remove();
                return;
            }
        }
        update();
        if (++lightAge >= 10) {
            lightAge = 0;
            light = sampleLight();
        }
    }

    /** Per-tick behaviour: move the particle (set x/y/z directly), update colour and size. */
    protected abstract void update();

    protected int sampleLight() {
        BlockPos pos = BlockPos.containing(x, y, z);
        if (!level.hasChunkAt(pos)) {
            return FULL_BRIGHT_SKY;
        }
        // A big sprite whose middle happens to be inside a hill or a tree is still mostly out in
        // the open: light it from the top of that column rather than black from inside the ground.
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ());
        if (pos.getY() < top) {
            pos = new BlockPos(pos.getX(), top, pos.getZ());
        }
        // Open sky is never dark to sky light (night dims it elsewhere). Zero there means the
        // chunk's light hasn't arrived yet, as at the edge of the view distance: don't draw black.
        if (level.getBrightness(LightLayer.SKY, pos) == 0) {
            return FULL_BRIGHT_SKY;
        }
        return LevelRenderer.getLightCoords(level, pos);
    }

    @Override
    protected int getLightCoords(float partialTick) {
        return light;
    }

    /** Opacity from the particle's age: fades in, holds, fades out. */
    protected float lifeAlpha(float partialTick) {
        float a = age + partialTick;
        float in = fadeIn <= 0 ? 1.0F : Mth.clamp(a / fadeIn, 0.0F, 1.0F);
        float remaining = dyingTicks >= 0 ? dyingTicks - partialTick : lifetime - a;
        float out = fadeOut <= 0 ? 1.0F : Mth.clamp(remaining / fadeOut, 0.0F, 1.0F);
        return in * out;
    }

    @Override
    public void extract(QuadParticleRenderState state, Camera camera, float partialTick) {
        float life = lifeAlpha(partialTick);
        if (life <= 0.003F) {
            return;
        }
        // Sprites very close to the eye would fill the screen with one flat texture: thin them out.
        Vec3 cam = camera.position();
        double dx = interpX(partialTick) - cam.x;
        double dy = interpY(partialTick) - cam.y;
        double dz = interpZ(partialTick) - cam.z;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        float near = (float) Mth.clamp((dist - quadSize * 0.35) / (quadSize * 0.9), 0.0, 1.0);
        float saved = alpha;
        alpha = baseAlpha * life * (0.15F + 0.85F * near);
        if (opacityExponent != 1.0F) {
            alpha = 1.0F - (float) Math.pow(1.0F - Math.min(alpha, 1.0F), opacityExponent);
        }
        // Lit up from inside by lightning: a cold blue-white light.
        float glow = dev.storms.client.render.LightningFlashes.glowAt(dx + cam.x, dy + cam.y, dz + cam.z);
        float r = rCol;
        float g = gCol;
        float b = bCol;
        if (glow > 0.0F) {
            rCol = Math.min(1.0F, r * (1.0F + 1.5F * glow) + 0.07F * glow);
            gCol = Math.min(1.0F, g * (1.0F + 1.6F * glow) + 0.08F * glow);
            bCol = Math.min(1.0F, b * (1.0F + 1.9F * glow) + 0.11F * glow);
        }
        super.extract(state, camera, partialTick);
        alpha = saved;
        rCol = r;
        gCol = g;
        bCol = b;
    }

    /** Live particle counter used by emitters. */
    public static final class Population {
        public int count;

        public void reset() {
            count = 0;
        }
    }
}
