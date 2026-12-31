package dev.storms.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.storms.Storms;
import dev.storms.client.ClientStormManager;
import dev.storms.sim.StormState;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.LightningBoltRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.LightningBolt;

/**
 * Lightning as it looks: a thin, blinding, jagged channel from the cloud base to the ground,
 * branching on the way down, with a soft glow around it, lit only while a stroke is passing (a
 * bolt flickers through two to four return strokes) and lighting up the cloud above it. It
 * takes the place of the vanilla bolt for all lightning.
 */
public final class StormLightningRenderer extends EntityRenderer<LightningBolt, StormLightningRenderer.State> {
    private static final Map<Integer, BoltShape> SHAPES = new HashMap<>();
    /** When each bolt was last lit by a stroke, in seconds: the channel glows on briefly after. */
    private static final Map<Integer, Double> LAST_LIT = new HashMap<>();
    private static final double AFTERGLOW = 0.12;
    private static final Field LIFE = lifeField();
    private static int drawn;
    /** With a shader pack on, the bolts to draw once the pack has drawn the world (see StormMeshes). */
    private static final java.util.List<Late> LATE = new java.util.ArrayList<>();

    private record Late(double x, double y, double z, BoltShape shape, float brightness) {
    }
    private static int extracted;
    private static int lit;

    /** How many times bolts were looked at for drawing, and how many of those were lit (for tests). */
    public static String counts() {
        return "extracted " + extracted + ", lit " + lit + ", drawn " + drawn + ", life field " + (LIFE != null);
    }

    /** How many lit bolts this renderer has drawn (for tests). */
    public static int drawn() {
        return drawn;
    }

    public static final class State extends LightningBoltRenderState {
        int id;
        float brightness;
        BoltShape shape;
    }

    public StormLightningRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    private static Field lifeField() {
        try {
            Field f = LightningBolt.class.getDeclaredField("life");
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Storms.LOGGER.debug("Lightning strokes will flicker on a timer: {}", e.toString());
            return null;
        }
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(LightningBolt bolt, State state, float partialTicks) {
        super.extractRenderState(bolt, state, partialTicks);
        state.seed = bolt.seed;
        state.id = bolt.getId();
        double cloudBase = cloudBaseAbove(bolt.getX(), bolt.getY(), bolt.getZ());
        if (SHAPES.size() > 64) {
            SHAPES.clear();
            LAST_LIT.clear();
        }
        state.shape = SHAPES.computeIfAbsent(state.id, id -> BoltShape.strike(bolt.seed, Math.max(40.0, Math.min(260.0, cloudBase - bolt.getY()))));
        float stroke = brightness(bolt, state.ageInTicks);
        double now = (dev.storms.client.ClientStormManager.clientTicks() + partialTicks) / 20.0;
        if (stroke > 0.01F) {
            LAST_LIT.put(state.id, now);
            state.brightness = stroke;
        } else {
            // The channel's afterglow, as the eye sees it after a stroke has passed.
            Double last = LAST_LIT.get(state.id);
            state.brightness = last == null ? 0.0F : (float) (0.55 * Math.exp(-(now - last) / AFTERGLOW));
        }
        extracted++;
        if (state.brightness > 0.01F) {
            lit++;
        }
        LightningFlashes.bolt(state.id, bolt.getX(), bolt.getY(), bolt.getZ(), cloudBase, state.brightness);
    }

    /** A stroke is lit while it's passing; between strokes the channel is dark. */
    private static float brightness(LightningBolt bolt, float age) {
        if (LIFE != null) {
            try {
                int life = LIFE.getInt(bolt);
                return life >= 2 ? 1.0F : life >= 0 ? 0.9F : 0.0F;
            } catch (IllegalAccessException ignored) {
                // Fall through to the timer.
            }
        }
        return age < 2.0F ? 1.0F : (age > 6.0F && age < 7.5F) ? 0.8F : 0.0F;
    }

    /** The base of the storm cloud above a point, or a typical height above it with no storm there. */
    static double cloudBaseAbove(double x, double y, double z) {
        StormState best = null;
        double bestD = Double.MAX_VALUE;
        for (StormState s : ClientStormManager.storms()) {
            double d = Math.hypot(s.x - x, s.z - z);
            if (d < s.radius * 1.5 && d < bestD) {
                best = s;
                bestD = d;
            }
        }
        return best != null ? Math.max(best.cloudBaseY, y + 40.0) : y + 110.0;
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        BoltShape shape = state.shape;
        if (shape == null || state.brightness <= 0.01F) {
            return;
        }
        double eyeX = camera.pos.x - state.x;
        double eyeY = camera.pos.y - state.y;
        double eyeZ = camera.pos.z - state.z;
        float brightness = state.brightness;
        drawn++;
        if (ShaderCompat.shaderPackInUse()) {
            if (LATE.size() < 64) {
                LATE.add(new Late(state.x, state.y, state.z, shape, brightness));
            }
            return;
        }
        collector.submitCustomGeometry(poseStack, StormRenderPipelines.BOLT_TYPE,
            (pose, buffer) -> BoltRibbons.emit(buffer, pose.pose(), shape, 0.0, 0.0, 0.0, 1.0, 0.0, eyeX, eyeY, eyeZ, brightness));
    }

    /** Draws the bolts held back for a shader pack, relative to the camera, and forgets them. */
    static void drawLate(net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers, double camX, double camY, double camZ) {
        if (LATE.isEmpty()) {
            return;
        }
        com.mojang.blaze3d.vertex.VertexConsumer out = buffers.getBuffer(StormRenderPipelines.BOLT_TYPE);
        org.joml.Matrix4f identity = new org.joml.Matrix4f();
        for (Late b : LATE) {
            BoltRibbons.emit(out, identity, b.shape(), b.x() - camX, b.y() - camY, b.z() - camZ, 1.0, 0.0, 0.0, 0.0, 0.0, b.brightness());
        }
        buffers.endBatch(StormRenderPipelines.BOLT_TYPE);
        LATE.clear();
    }

    @Override
    protected boolean affectedByCulling(LightningBolt bolt) {
        return false;
    }

    /**
     * Lightning is seen from many kilometres off: drawn wherever the bolt has been sent to this
     * client, not only within the 64 blocks vanilla draws it.
     */
    @Override
    public boolean shouldRender(LightningBolt bolt, net.minecraft.client.renderer.culling.Frustum culler, double camX, double camY, double camZ) {
        double dx = bolt.getX() - camX;
        double dz = bolt.getZ() - camZ;
        return dx * dx + dz * dz < 1024.0 * 1024.0;
    }
}
