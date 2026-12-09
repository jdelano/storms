package dev.storms.client.particle;

import dev.storms.client.render.ShaderCompat;
import dev.storms.client.render.StormRenderPipelines;
import java.util.Arrays;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.ParticleGroupRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Renders storm particles sorted from farthest to nearest, which is what makes hundreds of
 * overlapping translucent sprites read as one solid, shaded cloud. Culling uses each sprite's full
 * extent, since many are tens of blocks across.
 *
 * <p>With Improved Transparency the sprites are drawn again after their colour, writing only
 * depth, so that they layer correctly with water (see {@link StormRenderPipelines}).
 */
public final class StormParticleGroup extends ParticleGroup<StormParticle> {
    private final QuadParticleRenderState renderState = new QuadParticleRenderState();
    private final DepthPass depthState = new DepthPass();
    private final ParticleGroupRenderState withDepth = new ParticleGroupRenderState() {
        @Override
        public void submit(SubmitNodeCollector collector, CameraRenderState camera) {
            // Groups are drawn in the order they are submitted: colour first, then depth.
            renderState.submit(collector, camera);
            depthState.submit(collector, camera);
        }

        @Override
        public void clear() {
            renderState.clear();
            depthState.clear();
        }
    };
    private StormParticle[] visible = new StormParticle[256];
    private long[] keys = new long[256];

    public StormParticleGroup(ParticleEngine engine) {
        super(engine);
    }

    @Override
    public ParticleGroupRenderState extractRenderState(Frustum frustum, Camera camera, float partialTick) {
        Vec3 cam = camera.position();
        int n = 0;
        for (StormParticle p : particles) {
            double x = p.interpX(partialTick);
            double y = p.interpY(partialTick);
            double z = p.interpZ(partialTick);
            double r = p.size();
            if (!frustum.isVisible(new AABB(x - r, y - r, z - r, x + r, y + r, z + r))) {
                continue;
            }
            if (n == visible.length) {
                visible = Arrays.copyOf(visible, n * 2);
                keys = Arrays.copyOf(keys, n * 2);
            }
            double dx = x - cam.x;
            double dy = y - cam.y;
            double dz = z - cam.z;
            float d2 = (float) (dx * dx + dy * dy + dz * dz);
            // Positive floats sort like their bit patterns; pack the index into the low half.
            keys[n] = ((long) Float.floatToIntBits(d2) << 32) | n;
            visible[n] = p;
            n++;
        }
        Arrays.sort(keys, 0, n);
        boolean depth = Minecraft.useShaderTransparency() && !ShaderCompat.shaderPackInUse();
        StormParticle.opacityExponent = (float) (1.0 / ShaderCompat.detailScale());
        for (int i = n - 1; i >= 0; i--) {
            StormParticle p = visible[(int) keys[i]];
            p.extract(renderState, camera, partialTick);
            if (depth) {
                p.extract(depthState, camera, partialTick);
            }
        }
        Arrays.fill(visible, 0, n, null);
        return depth ? withDepth : renderState;
    }

    /** Takes the sprites for the depth-only pass, leaving out those too faint to write any. */
    private static final class DepthPass extends QuadParticleRenderState {
        private static final int MIN_ALPHA = (int) Math.ceil(StormRenderPipelines.DEPTH_CUTOUT * 255.0F);

        @Override
        public void add(SingleQuadParticle.Layer layer, float x, float y, float z, float xRot, float yRot, float zRot, float wRot,
            float scale, float u0, float u1, float v0, float v1, int color, int lightCoords) {
            if (color >>> 24 >= MIN_ALPHA) {
                super.add(StormRenderPipelines.DEPTH_LAYER, x, y, z, xRot, yRot, zRot, wRot, scale, u0, u1, v0, v1, color, lightCoords);
            }
        }
    }
}
