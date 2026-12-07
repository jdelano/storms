package dev.storms.client.render;

import dev.storms.Storms;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.model.monster.enderman.EndermanModel;
import net.minecraft.client.renderer.entity.EndermanRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.EnergySwirlLayer;
import net.minecraft.client.renderer.entity.state.EndermanRenderState;
import net.minecraft.resources.Identifier;

/** An enderman wrapped in a crackling storm-coloured aura, like a charged creeper's. */
public class ChargedEndermanRenderer extends EndermanRenderer {
    public static final ModelLayerLocation AURA = new ModelLayerLocation(Identifier.fromNamespaceAndPath(Storms.MODID, "charged_enderman"), "aura");
    private static final Identifier AURA_TEXTURE = Identifier.fromNamespaceAndPath(Storms.MODID, "textures/entity/charged_enderman_aura.png");

    public ChargedEndermanRenderer(EntityRendererProvider.Context context) {
        super(context);
        addLayer(new Aura(this, context.getModelSet()));
    }

    /** The enderman's shape, puffed out a little so the aura floats just off its body. */
    public static LayerDefinition createAuraLayer() {
        CubeDeformation puff = new CubeDeformation(0.6F);
        MeshDefinition mesh = HumanoidModel.createMesh(puff, -14.0F);
        PartDefinition root = mesh.getRoot();
        PartDefinition head = root.addOrReplaceChild("head",
            CubeListBuilder.create().texOffs(0, 0).addBox(-4.0F, -8.0F, -4.0F, 8.0F, 8.0F, 8.0F, puff), PartPose.offset(0.0F, -13.0F, 0.0F));
        head.addOrReplaceChild("hat",
            CubeListBuilder.create().texOffs(0, 16).addBox(-4.0F, -8.0F, -4.0F, 8.0F, 8.0F, 8.0F, new CubeDeformation(0.1F)), PartPose.ZERO);
        root.addOrReplaceChild("body",
            CubeListBuilder.create().texOffs(32, 16).addBox(-4.0F, 0.0F, -2.0F, 8.0F, 12.0F, 4.0F, puff), PartPose.offset(0.0F, -14.0F, 0.0F));
        root.addOrReplaceChild("right_arm",
            CubeListBuilder.create().texOffs(56, 0).addBox(-1.0F, -2.0F, -1.0F, 2.0F, 30.0F, 2.0F, puff), PartPose.offset(-5.0F, -12.0F, 0.0F));
        root.addOrReplaceChild("left_arm",
            CubeListBuilder.create().texOffs(56, 0).mirror().addBox(-1.0F, -2.0F, -1.0F, 2.0F, 30.0F, 2.0F, puff), PartPose.offset(5.0F, -12.0F, 0.0F));
        root.addOrReplaceChild("right_leg",
            CubeListBuilder.create().texOffs(56, 0).addBox(-1.0F, 0.0F, -1.0F, 2.0F, 30.0F, 2.0F, puff), PartPose.offset(-2.0F, -5.0F, 0.0F));
        root.addOrReplaceChild("left_leg",
            CubeListBuilder.create().texOffs(56, 0).mirror().addBox(-1.0F, 0.0F, -1.0F, 2.0F, 30.0F, 2.0F, puff), PartPose.offset(2.0F, -5.0F, 0.0F));
        return LayerDefinition.create(mesh, 64, 32);
    }

    private static final class Aura extends EnergySwirlLayer<EndermanRenderState, EndermanModel<EndermanRenderState>> {
        private final EndermanModel<EndermanRenderState> model;

        Aura(RenderLayerParent<EndermanRenderState, EndermanModel<EndermanRenderState>> renderer, EntityModelSet models) {
            super(renderer);
            this.model = new EndermanModel<>(models.bakeLayer(AURA));
        }

        @Override
        protected boolean isPowered(EndermanRenderState state) {
            return true;
        }

        @Override
        protected float xOffset(float t) {
            return t * 0.013F;
        }

        @Override
        protected Identifier getTextureLocation() {
            return AURA_TEXTURE;
        }

        @Override
        protected EndermanModel<EndermanRenderState> model() {
            return model;
        }
    }
}
