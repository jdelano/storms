package dev.storms.client.particle;

import java.util.Arrays;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.ParticleGroupRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Renders storm particles sorted from farthest to nearest, which is what makes hundreds of
 * overlapping translucent sprites read as one solid, shaded cloud. Culling uses each sprite's full
 * extent, since many are tens of blocks across.
 */
public final class StormParticleGroup extends ParticleGroup<StormParticle> {
    private final QuadParticleRenderState renderState = new QuadParticleRenderState();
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
        for (int i = n - 1; i >= 0; i--) {
            visible[(int) keys[i]].extract(renderState, camera, partialTick);
        }
        Arrays.fill(visible, 0, n, null);
        return renderState;
    }
}
