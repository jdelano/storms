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
 * front, so each puff blends over the ones behind it. Every sprite faces the camera, so the quads
 * are parallel and never cut through one another; that lets them write depth safely, which keeps
 * vanilla clouds and rain that lie behind a storm from being drawn over it.
 */
public final class StormRenderPipelines {
    public static final RenderPipeline STORM_CLOUD = RenderPipeline.builder(RenderPipelines.PARTICLE_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath(Storms.MODID, "pipeline/storm_cloud"))
        .withFragmentShader(Identifier.fromNamespaceAndPath(Storms.MODID, "core/storm_cloud"))
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
        .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true))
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
