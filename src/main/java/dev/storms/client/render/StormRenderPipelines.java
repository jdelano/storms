package dev.storms.client.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.storms.Storms;
import java.util.Optional;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.OutputTarget;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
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

    /**
     * Where the storm meshes draw: with Improved Transparency the particles' own target, which is
     * layered with the water and the rest by depth; otherwise the main target.
     */
    public static final OutputTarget STORM_TARGET = new OutputTarget("storms_particles",
        () -> Minecraft.getInstance().levelRenderer.getParticlesTarget());

    /** Pieces of the meshes thinner than this write no depth in their depth pass. */
    public static final float MESH_DEPTH_CUTOUT = 0.85F;

    /** A tornado's funnel and debris cloud: nested translucent tubes, shaded in the fragment shader. */
    public static final RenderPipeline FUNNEL = mesh("funnel", false);
    public static final RenderPipeline FUNNEL_DEPTH = mesh("funnel", true);

    /**
     * The funnel's dense parts in depth only. Drawn first, so that the colour pass covers exactly
     * them and nothing behind them, and so that cloud sprites behind the funnel stay hidden.
     */
    public static final RenderType FUNNEL_DEPTH_TYPE = meshType("storms_funnel_depth", FUNNEL_DEPTH, false);
    public static final RenderType FUNNEL_TYPE = meshType("storms_funnel", FUNNEL, true);

    /**
     * Lightning: ribbons added onto what's behind, tested against depth but not writing it, in
     * the weather target as vanilla lightning is.
     */
    public static final RenderPipeline BOLT = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath(Storms.MODID, "pipeline/bolt"))
        .withVertexShader(Identifier.fromNamespaceAndPath(Storms.MODID, "core/bolt"))
        .withFragmentShader(Identifier.fromNamespaceAndPath(Storms.MODID, "core/bolt"))
        .withVertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS)
        .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
        .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
        .withCull(false)
        .build();
    public static final RenderType BOLT_TYPE = RenderType.create("storms_bolt",
        RenderSetup.builder(BOLT).setOutputTarget(OutputTarget.WEATHER_TARGET).bufferSize(1 << 16).createRenderSetup());

    /** Where the storm-tossed sea draws: with the water (the translucent target with Improved Transparency). */
    public static final OutputTarget WATER_TARGET = new OutputTarget("storms_water",
        () -> Minecraft.getInstance().levelRenderer.getTranslucentTarget());

    /** The storm-tossed sea: one translucent pass over the open water, after Minecraft's own. */
    public static final RenderPipeline SEA = mesh("sea", false);
    public static final RenderType SEA_TYPE = RenderType.create("storms_sea",
        RenderSetup.builder(SEA).useLightmap().setOutputTarget(WATER_TARGET).bufferSize(1 << 20).createRenderSetup());

    /** A tsunami's wave, with its spray and foam. */
    public static final RenderPipeline WAVE = mesh("wave", false);
    public static final RenderPipeline WAVE_DEPTH = mesh("wave", true);
    public static final RenderType WAVE_DEPTH_TYPE = meshType("storms_wave_depth", WAVE_DEPTH, false);
    public static final RenderType WAVE_TYPE = meshType("storms_wave", WAVE, true);

    /** A tsunami's water as worked out moving over the coast (see CoastMesh). */
    public static final RenderPipeline COAST = mesh("coast", false);
    public static final RenderType COAST_TYPE = meshType("storms_coast", COAST, true);

    /**
     * A wildfire's flames, smoke and steam. Premultiplied alpha: flames mostly add light, while
     * smoke hides what's behind it.
     */
    public static final RenderPipeline FIRE = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath(Storms.MODID, "pipeline/fire"))
        .withVertexShader(Identifier.fromNamespaceAndPath(Storms.MODID, "core/fire"))
        .withFragmentShader(Identifier.fromNamespaceAndPath(Storms.MODID, "core/fire"))
        .withSampler("Sampler2")
        .withVertexFormat(DefaultVertexFormat.ENTITY, VertexFormat.Mode.QUADS)
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
        .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
        .withCull(false)
        .build();
    public static final RenderType FIRE_TYPE = meshType("storms_fire", FIRE, true);

    /**
     * A volcano's lava: mostly opaque, glowing by itself, writing depth so the smoke and steam
     * drawn after it sit properly in front or behind.
     */
    public static final RenderPipeline LAVA = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath(Storms.MODID, "pipeline/lava"))
        .withVertexShader(Identifier.fromNamespaceAndPath(Storms.MODID, "core/lava"))
        .withFragmentShader(Identifier.fromNamespaceAndPath(Storms.MODID, "core/lava"))
        .withSampler("Sampler2")
        .withVertexFormat(DefaultVertexFormat.ENTITY, VertexFormat.Mode.QUADS)
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
        .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true))
        .withCull(false)
        .build();
    public static final RenderType LAVA_TYPE = RenderType.create("storms_lava",
        RenderSetup.builder(LAVA).useLightmap().bufferSize(1 << 18).createRenderSetup());

    private StormRenderPipelines() {
    }

    /**
     * A mesh pipeline with its own shaders, in the entity vertex format (position, colour, the
     * shader's coordinates in UV0, a shell number in UV1, the lightmap in UV2, a normal). The
     * depth version writes only depth, where the mesh is dense enough.
     */
    private static RenderPipeline mesh(String shader, boolean depth) {
        Identifier id = Identifier.fromNamespaceAndPath(Storms.MODID, "core/" + shader);
        RenderPipeline.Builder b = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(Storms.MODID, "pipeline/" + shader + (depth ? "_depth" : "")))
            .withVertexShader(id)
            .withFragmentShader(id)
            .withSampler("Sampler2")
            .withVertexFormat(DefaultVertexFormat.ENTITY, VertexFormat.Mode.QUADS)
            .withCull(false);
        if (depth) {
            b.withShaderDefine("DEPTH_CUTOUT", MESH_DEPTH_CUTOUT)
                .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_NONE))
                .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true));
        } else {
            b.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false));
        }
        return b.build();
    }

    private static RenderType meshType(String name, RenderPipeline pipeline, boolean sorted) {
        RenderSetup.RenderSetupBuilder b = RenderSetup.builder(pipeline).useLightmap().setOutputTarget(STORM_TARGET).bufferSize(1 << 18);
        if (sorted) {
            b.sortOnUpload();
        }
        return RenderType.create(name, b.createRenderSetup());
    }

    public static void register(RegisterRenderPipelinesEvent event) {
        event.registerPipeline(STORM_CLOUD);
        event.registerPipeline(STORM_DEPTH);
        event.registerPipeline(FUNNEL);
        event.registerPipeline(FUNNEL_DEPTH);
        event.registerPipeline(WAVE);
        event.registerPipeline(BOLT);
        event.registerPipeline(SEA);
        event.registerPipeline(WAVE_DEPTH);
        event.registerPipeline(COAST);
        event.registerPipeline(FIRE);
        event.registerPipeline(LAVA);
    }
}
