package dev.storms.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.storms.entity.DebrisBlockEntity;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.FallingBlockRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;

/** Draws a tumbling block torn loose by a tornado. */
public final class DebrisBlockRenderer extends EntityRenderer<DebrisBlockEntity, DebrisBlockRenderer.State> {
    public DebrisBlockRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.4F;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(DebrisBlockEntity entity, State state, float partialTicks) {
        super.extractRenderState(entity, state, partialTicks);
        BlockPos pos = BlockPos.containing(entity.getX(), entity.getBoundingBox().maxY, entity.getZ());
        state.movingBlockRenderState.randomSeedPos = BlockPos.ZERO;
        state.movingBlockRenderState.blockPos = pos;
        state.movingBlockRenderState.blockState = entity.getBlockState();
        if (entity.level() instanceof ClientLevel clientLevel) {
            state.movingBlockRenderState.biome = clientLevel.getBiome(pos);
            state.movingBlockRenderState.cardinalLighting = clientLevel.cardinalLighting();
            state.movingBlockRenderState.lightEngine = clientLevel.getLightEngine();
        }
        state.spinX = Mth.lerp(partialTicks, entity.oSpinX, entity.spinX);
        state.spinZ = Mth.lerp(partialTicks, entity.oSpinZ, entity.spinZ);
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        BlockState blockState = state.movingBlockRenderState.blockState;
        if (blockState.getRenderShape() != RenderShape.MODEL) {
            return;
        }
        poseStack.pushPose();
        // Tumble about the block's centre.
        poseStack.translate(0.0, 0.4, 0.0);
        poseStack.mulPose(Axis.XP.rotationDegrees(state.spinX));
        poseStack.mulPose(Axis.ZP.rotationDegrees(state.spinZ));
        poseStack.scale(0.8F, 0.8F, 0.8F);
        poseStack.translate(-0.5, -0.5, -0.5);
        collector.submitMovingBlock(poseStack, state.movingBlockRenderState);
        poseStack.popPose();
        super.submit(state, poseStack, collector, camera);
    }

    public static final class State extends FallingBlockRenderState {
        float spinX;
        float spinZ;
    }
}
