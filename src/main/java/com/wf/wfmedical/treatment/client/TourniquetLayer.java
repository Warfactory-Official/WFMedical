package com.wf.wfmedical.treatment.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.wf.ahf.client.body.BodyRenderer;
import com.wf.gemrender.asset.GemRenderModels;
import com.wf.gemrender.asset.ModelCache;
import com.wf.gemrender.direct.DirectPass;
import com.wf.gemrender.direct.DirectRenderer;
import com.wf.gemrender.direct.DrawLook;
import com.wf.gemrender.direct.TextureSlots;
import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.texture.VariantUv;
import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wflib.platform.ids.Ids;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** Worn tourniquets ({@code tourniquet_worn}, tools/treatment/models.py). */
public final class TourniquetLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {

    private static final ModelCache.Handle<GemRenderGltfModel> MODEL =
            GemRenderModels.handle(Ids.of(WFMedical.MOD_ID, "models/treatment/tourniquet_worn.glb"));
    /** Blocks below the limb pivot. */
    private static final float ARM_DOWN = 0.125F, LEG_DOWN = 0.25F;
    private static final Matrix4f POSE = new Matrix4f();

    public TourniquetLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffer, int light, AbstractClientPlayer player,
                       float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                       float netHeadYaw, float headPitch) {
        int mask = ClientTourniquetTracker.mask(player.getId());
        if (mask == 0 || player.isInvisible()) {
            return;
        }
        PlayerModel<AbstractClientPlayer> model = getParentModel();
        boolean slim = ((BodyRenderer.SlimArms) model).ahf$slim();
        DirectPass pass = pass();
        int overlay = LivingEntityRenderer.getOverlayCoords(player, 0.0F);
        for (HumanoidArm side : HumanoidArm.values()) {
            boolean left = side == HumanoidArm.LEFT;
            ModelPart arm = left ? model.leftArm : model.rightArm;
            if (worn(mask, left ? LimbType.LEFT_ARM : LimbType.RIGHT_ARM) && arm.visible) {
                pose.pushPose();
                Matrix4fc solved = TreatmentBody.upperArm(player, side);
                if (solved != null) {
                    pose.last().pose().mul(solved);
                } else {
                    BodyRenderer.handPre(model, slim, pose);
                    arm.translateAndRotate(pose);
                }
                arm(pose, left, slim, ARM_DOWN, light, overlay, pass);
                pose.popPose();
            }
            ModelPart leg = left ? model.leftLeg : model.rightLeg;
            if (worn(mask, left ? LimbType.LEFT_LEG : LimbType.RIGHT_LEG) && leg.visible) {
                pose.pushPose();
                leg.translateAndRotate(pose);
                draw(pose, 0.0F, LEG_DOWN, 1.0F, light, overlay, pass);
                pose.popPose();
            }
        }
    }

    /** Of the entity draw in progress. */
    static DirectPass pass() {
        return RenderSystem.getVertexSorting() == VertexSorting.ORTHOGRAPHIC_Z ? DirectPass.GUI : DirectPass.LEVEL;
    }

    private static boolean worn(int mask, LimbType limb) {
        return (mask & 1 << limb.ordinal()) != 0;
    }

    /** {@code pose}: arm part frame. */
    static void arm(PoseStack pose, boolean left, boolean slim, float down, int light, int overlay, DirectPass pass) {
        float out = slim ? 0.03125F : 0.0625F;
        draw(pose, left ? out : -out, down, slim ? 0.79F : 1.0F, light, overlay, pass);
    }

    private static void draw(PoseStack pose, float x, float down, float width, int light, int overlay,
                             DirectPass pass) {
        GemRenderGltfModel model = MODEL.get();
        if (model == null) {
            return;
        }
        POSE.set(pose.last().pose()).translate(x, down, 0.0F).scale(width, -1.0F, -1.0F);
        DirectRenderer.submit(model, null, 0.0F, POSE, light, overlay, 0xFFFFFFFF, pass, VariantUv.NONE,
                TextureSlots.NONE, DrawLook.BODY);
    }
}
