package dev.storms.client.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import dev.storms.Storms;
import java.util.Optional;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;

/**
 * Rendering setup for volumetric storm particles.
 *
 * <p>Clouds, funnels and dust are drawn as many large, soft, overlapping sprites sorted back to
 * front, so each puff blends over the ones behind it. They test depth against the world but
 * don't write it: a sprite's faint outer edge would otherwise punch a hard-edged hole in anything
 * translucent drawn after it. The vanilla cloud layer, the main thing drawn later, is faded out
 * near storms instead (see {@code LocalWeather}).
 *
 * <p>With Improved Transparency, translucent particles go to their own render target, which is
 * then layered with the water and other translucent targets by comparing the depth each target
 * holds. Storm sprites write no depth, so that target would keep the depth of the solid world
 * behind them: the sea floor out at sea, which put the water in front of a tornado. So in that
 * mode the sprites are drawn a second time, after their colour, by {@link #STORM_DEPTH}, which
 * writes only depth wherever a sprite isn't almost transparent.
 */
public final class StormRenderPipelines {
    public static final RenderPipeline STORM_CLOUD = RenderPipeline.builder(RenderPipelines.PARTICLE_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath(Storms.MODID, "pipeline/storm_cloud"))
        .withFragmentShader(Identifier.fromNamespaceAndPath(Storms.MODID, "core/storm_cloud"))
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
        .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
        .withCull(false)
        .build();

    /** Sprites with less opacity than this write no depth in the depth pass. */
    public static final float DEPTH_CUTOUT = 0.08F;

    /** Depth-only pass over the storm sprites, for Improved Transparency (see above). */
    public static final RenderPipeline STORM_DEPTH = RenderPipeline.builder(RenderPipelines.PARTICLE_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath(Storms.MODID, "pipeline/storm_depth"))
        .withFragmentShader(Identifier.fromNamespaceAndPath(Storms.MODID, "core/storm_cloud"))
        .withShaderDefine("DEPTH_CUTOUT", DEPTH_CUTOUT)
        .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_NONE))
        .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true))
        .withCull(false)
        .build();

    /** Particle layer using the storm pipeline with sprites from the particle atlas. */
    public static final SingleQuadParticle.Layer CLOUD_LAYER = new SingleQuadParticle.Layer(true, TextureAtlas.LOCATION_PARTICLES, STORM_CLOUD);

    /** The same sprites in the depth-only pass. */
    public static final SingleQuadParticle.Layer DEPTH_LAYER = new SingleQuadParticle.Layer(true, TextureAtlas.LOCATION_PARTICLES, STORM_DEPTH);

    private StormRenderPipelines() {
    }

    public static void register(RegisterRenderPipelinesEvent event) {
        event.registerPipeline(STORM_CLOUD);
        event.registerPipeline(STORM_DEPTH);
    }
}
