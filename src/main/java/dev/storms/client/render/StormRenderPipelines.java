package dev.storms.client.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import dev.storms.Storms;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;

/**
 * Rendering setup for volumetric storm particles.
 *
 * <p>Clouds, funnels and dust are drawn as many large, soft, overlapping sprites sorted back to
 * front. They are depth-tested against the world but do not write depth, so that overlapping
 * puffs blend into one another like a real cloud instead of clipping each other's edges.
 */
public final class StormRenderPipelines {
    public static final RenderPipeline STORM_CLOUD = RenderPipeline.builder(RenderPipelines.PARTICLE_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath(Storms.MODID, "pipeline/storm_cloud"))
        .withFragmentShader(Identifier.fromNamespaceAndPath(Storms.MODID, "core/storm_cloud"))
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
        .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
        .withCull(false)
        .build();

    /** Particle layer using the storm pipeline with sprites from the particle atlas. */
    public static final SingleQuadParticle.Layer CLOUD_LAYER = new SingleQuadParticle.Layer(true, TextureAtlas.LOCATION_PARTICLES, STORM_CLOUD);

    private StormRenderPipelines() {
    }

    public static void register(RegisterRenderPipelinesEvent event) {
        event.registerPipeline(STORM_CLOUD);
    }
}
