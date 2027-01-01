package dev.storms.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.storms.StormsConfig;
import dev.storms.client.ClientFires;
import dev.storms.client.ClientQuakes;
import dev.storms.client.ClientStormManager;
import dev.storms.client.StormEffects;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoState;
import dev.storms.sim.Tsunami;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Draws the storm meshes each frame, after the water and before the particles: tornado funnels
 * and their debris clouds, and tsunamis' waves. Each is drawn twice, first its dense parts in depth only and then in
 * colour, so that it hides what's behind it (cloud sprites, water) and layers correctly with
 * Improved Transparency (see {@link StormRenderPipelines}).
 */
public final class StormMeshes {
    private static final double DT = 0.05;
    private static final MeshBuffer FUNNELS = new MeshBuffer();
    private static final FunnelMesh FUNNEL = new FunnelMesh();
    private static final MeshBuffer WAVES = new MeshBuffer();
    private static final TsunamiMesh WAVE = new TsunamiMesh();
    private static final List<Integer> TSUNAMI_IDS = new ArrayList<>();
    private static final MeshBuffer SEA_MESH = new MeshBuffer();
    private static final StormSea SEA = new StormSea();
    private static final MeshBuffer FIRES = new MeshBuffer();
    private static final FireMesh FIRE = new FireMesh();
    private static int lastFireQuads;
    private static final MeshBuffer LAVA = new MeshBuffer();
    private static final MeshBuffer COASTS = new MeshBuffer();
    private static final CoastMesh COAST = new CoastMesh();
    private static final SurgeMesh SURGE = new SurgeMesh();
    private static final LeakMesh LEAKS = new LeakMesh();

    /** How many jets of water through cracked walls were drawn in the last frame. */
    public static int coastSprays() {
        return COAST.sprays();
    }

    public static int leakQuads() {
        return LEAKS.quads();
    }

    /** Whether a hurricane is near enough that its storm surge may be flooding the land round here. */
    private static boolean hurricaneNear(double x, double z) {
        for (StormState s : ClientStormManager.storms()) {
            if (s.isHurricane() && Math.hypot(s.x - x, s.z - z) < s.radius * 1.5 + 100.0) {
                return true;
            }
        }
        return false;
    }
    private static int lastCoastQuads;

    /** For tests: real flood water the simulated tsunami's surface left uncovered last frame. */
    public static String coastUncovered() {
        return COAST.uncovered;
    }

    /** How many quads of simulated tsunami water were drawn in the last frame. */
    public static int coastQuads() {
        return lastCoastQuads;
    }
    private static final VolcanoMesh VOLCANO = new VolcanoMesh();
    private static int lastLavaQuads;
    private static final HazardMesh HAZARD = new HazardMesh();
    private static int lastHazardQuads;

    private StormMeshes() {
    }

    public static void onAfterTranslucentBlocks(RenderLevelStageEvent.AfterTranslucentBlocks event) {
        if (!ShaderCompat.shaderPackInUse()) {
            render();
        }
    }

    /**
     * With a shader pack on, Iris draws the world into its own buffers and only at the end puts its
     * finished picture on the screen, over anything drawn there before. It knows nothing of the
     * storm meshes' own shaders, so they're drawn once it's done, onto that picture, tested against
     * the depth it leaves.
     */
    public static void onAfterLevel(RenderLevelStageEvent.AfterLevel event) {
        if (ShaderCompat.shaderPackInUse()) {
            // By now the level has taken the camera's turn back off the model-view stack.
            org.joml.Matrix4fStack view = com.mojang.blaze3d.systems.RenderSystem.getModelViewStack();
            view.pushMatrix();
            view.mul(event.getModelViewMatrix());
            try {
                render();
                Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().position();
                StormLightningRenderer.drawLate(Minecraft.getInstance().renderBuffers().bufferSource(), cam.x, cam.y, cam.z);
                crawlers();
            } finally {
                view.popMatrix();
            }
        }
    }

    private static void render() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 cam = camera.position();
        Frustum frustum = camera.getCullFrustum();
        float partial = mc.isPaused() ? 0.0F : mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        double time = (ClientStormManager.clientTicks() + partial) / 20.0;
        LightningFlashes.frame(time);
        double range = StormsConfig.CLIENT.renderDistance.get();

        // The sea first: it's water, and the funnels and waves stand on it.
        SEA_MESH.clear();
        SEA.build(SEA_MESH, mc.level, cam.x, cam.y, cam.z, ClientStormManager.clientTicks(), time);
        lastSeaQuads = SEA_MESH.quads();
        if (!SEA_MESH.isEmpty()) {
            MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
            SEA_MESH.emit(buffers.getBuffer(StormRenderPipelines.SEA_TYPE), -1, 0.0F);
            buffers.endBatch(StormRenderPipelines.SEA_TYPE);
        }
        double detail = StormsConfig.CLIENT.funnelDetail.get();

        FUNNELS.clear();
        for (StormState s : ClientStormManager.storms()) {
            TornadoState t = s.tornado;
            if (t == null || Math.hypot(t.x - cam.x, t.z - cam.z) > range) {
                continue;
            }
            double reach = Math.max(t.maxFunnelRadius() * 1.4, t.coreRadius * 3.0 + 8.0) + Math.hypot(t.topX - t.x, t.topZ - t.z);
            AABB box = new AABB(t.x - reach, t.groundY - 2.0, t.z - reach, t.x + reach, t.cloudBaseY + 4.0, t.z + reach);
            if (frustum != null && !frustum.isVisible(box)) {
                continue;
            }
            FUNNEL.build(FUNNELS, t, cam.x, cam.y, cam.z, time, t.vx * DT * partial, t.vz * DT * partial,
                StormEffects.debrisColor(s.id), detail);
        }
        lastFunnelQuads = FUNNELS.quads();
        draw(mc, FUNNELS, StormRenderPipelines.FUNNEL_DEPTH_TYPE, StormRenderPipelines.FUNNEL_TYPE, FunnelMesh.CORE);

        COASTS.clear();
        dev.storms.sim.CoastWater coast = dev.storms.client.ClientCoast.coast();
        if (coast != null) {
            COAST.build(COASTS, mc.level, coast, partial, cam.x, cam.y, cam.z);
        } else if (hurricaneNear(cam.x, cam.z)) {
            SURGE.build(COASTS, mc.level, cam.x, cam.y, cam.z);
        }
        lastCoastQuads = COASTS.quads();
        if (!COASTS.isEmpty()) {
            MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
            COASTS.emit(buffers.getBuffer(StormRenderPipelines.COAST_TYPE), -1, 0.0F);
            buffers.endBatch(StormRenderPipelines.COAST_TYPE);
        }

        WAVES.clear();
        TSUNAMI_IDS.clear();
        for (Tsunami t : ClientQuakes.tsunamis()) {
            TSUNAMI_IDS.add(t.id);
            WAVE.build(WAVES, mc.level, t, cam.x, cam.y, cam.z, ClientStormManager.clientTicks(), Tsunami.SPEED * partial, time);
        }
        WAVE.retain(TSUNAMI_IDS);
        lastWaveQuads = WAVES.quads();
        draw(mc, WAVES, StormRenderPipelines.WAVE_DEPTH_TYPE, StormRenderPipelines.WAVE_TYPE, TsunamiMesh.BODY);

        LAVA.clear();
        if (!dev.storms.client.ClientHazards.sinkholes().isEmpty()) {
            HAZARD.buildCracks(LAVA, mc.level, cam.x, cam.y, cam.z);
        }
        if (!dev.storms.client.ClientHazards.slides().isEmpty()) {
            HAZARD.buildMasses(LAVA, mc.level, cam.x, cam.y, cam.z, partial);
        }
        if (!dev.storms.client.ClientVolcanoes.volcanoes().isEmpty()) {
            VOLCANO.buildLava(LAVA, mc.level, cam.x, cam.y, cam.z, partial, Math.max(200.0, range));
            MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
            VertexConsumer lava = buffers.getBuffer(StormRenderPipelines.LAVA_TYPE);
            VOLCANO.emitFlows(lava, mc.level, ClientStormManager.clientTicks(), cam.x, cam.y, cam.z, Math.max(200.0, range));
            LAVA.emit(lava, -1, 0.0F);
            buffers.endBatch(StormRenderPipelines.LAVA_TYPE);
            lastLavaQuads = LAVA.quads() + VOLCANO.flowQuads();
        } else if (!LAVA.isEmpty()) {
            MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
            LAVA.emit(buffers.getBuffer(StormRenderPipelines.LAVA_TYPE), -1, 0.0F);
            buffers.endBatch(StormRenderPipelines.LAVA_TYPE);
            lastLavaQuads = LAVA.quads();
        } else {
            lastLavaQuads = 0;
        }

        FIRES.clear();
        if (ClientFires.any()) {
            FIRE.build(FIRES, cam.x, cam.y, cam.z, partial, Math.max(160.0, range));
        }
        if (!dev.storms.client.ClientVolcanoes.volcanoes().isEmpty()) {
            VOLCANO.buildAsh(FIRES, mc.level, cam.x, cam.y, cam.z, partial);
        }
        int before = FIRES.quads();
        HAZARD.build(FIRES, mc.level, cam.x, cam.y, cam.z, partial);
        if (!dev.storms.client.ClientLeaks.leaks().isEmpty()) {
            LEAKS.build(FIRES, mc.level, time, cam.x, cam.y, cam.z);
        }
        if (coast != null) {
            COAST.spray(FIRES, time, cam.x, cam.y, cam.z);
        }
        lastHazardQuads = FIRES.quads() - before;
        lastFireQuads = FIRES.quads();
        if (!FIRES.isEmpty()) {
            MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
            FIRES.emit(buffers.getBuffer(StormRenderPipelines.FIRE_TYPE), -1, 0.003F);
            buffers.endBatch(StormRenderPipelines.FIRE_TYPE);
        }
    }

    /** How many quads of meteors, slides and sinkholes were drawn in the last frame. */
    public static int hazardQuads() {
        return lastHazardQuads;
    }

    /** How many quads of lava were drawn in the last frame. */
    public static int lavaQuads() {
        return lastLavaQuads;
    }

    /** How many quads of flame, smoke and steam were drawn in the last frame. */
    public static int fireQuads() {
        return lastFireQuads;
    }

    /** Crawlers: lightning running along the underside of the cloud, drawn over the cloud's sprites. */
    public static void onAfterWeather(RenderLevelStageEvent.AfterWeather event) {
        if (!ShaderCompat.shaderPackInUse()) {
            crawlers();
        }
    }

    private static void crawlers() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !LightningFlashes.any()) {
            return;
        }
        Vec3 cam = mc.gameRenderer.getMainCamera().position();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer out = null;
        org.joml.Matrix4f identity = new org.joml.Matrix4f();
        for (LightningFlashes.Flash f : LightningFlashes.flashes()) {
            if (f.crawler == null || f.current <= 0.02F) {
                continue;
            }
            if (out == null) {
                out = buffers.getBuffer(StormRenderPipelines.BOLT_TYPE);
            }
            BoltRibbons.emit(out, identity, f.crawler, f.x - cam.x, f.y - cam.y, f.z - cam.z, f.crawlerCos, f.crawlerSin, 0.0, 0.0, 0.0,
                Math.min(1.0F, f.current * 1.1F));
        }
        if (out != null) {
            buffers.endBatch(StormRenderPipelines.BOLT_TYPE);
        }
    }

    private static int lastWaveQuads;
    private static int lastSeaQuads;

    /** Once a tick: how rough the sea is near the camera. */
    public static void tick(Minecraft mc) {
        if (mc.level != null && !mc.isPaused()) {
            Vec3 cam = mc.gameRenderer.getMainCamera().position();
            SEA.tick(mc.level, cam.x, cam.z, ClientStormManager.clientTicks());
        }
    }

    /** How many quads of storm-tossed sea were drawn in the last frame. */
    public static int seaQuads() {
        return lastSeaQuads;
    }

    /** How rough the sea is drawn now, 0..1. */
    public static double seaRoughness() {
        return SEA.roughness();
    }

    /** How many quads of tsunami waves were drawn in the last frame. */
    public static int waveQuads() {
        return lastWaveQuads;
    }

    private static int lastFunnelQuads;

    /** How many quads of funnel and debris cloud were drawn in the last frame. */
    public static int funnelQuads() {
        return lastFunnelQuads;
    }

    /** The dense part in depth only, then everything in colour. */
    private static void draw(Minecraft mc, MeshBuffer mesh, RenderType depth, RenderType color, int densePart) {
        if (mesh.isEmpty()) {
            return;
        }
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer d = buffers.getBuffer(depth);
        mesh.emit(d, densePart, StormRenderPipelines.MESH_DEPTH_CUTOUT);
        buffers.endBatch(depth);
        VertexConsumer c = buffers.getBuffer(color);
        mesh.emit(c, -1, 0.003F);
        buffers.endBatch(color);
    }
}
