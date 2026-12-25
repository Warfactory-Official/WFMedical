package com.wf.wfmedical.treatment.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.ahf.client.body.BodyRenderer;
import com.wf.gemrender.direct.DirectPass;
import com.wf.wfmedical.body.limb.LimbType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderArmEvent;

public final class TourniquetArmRenderer {

    /** On the forearm: vanilla's bare first-person arm shows nothing above it. */
    private static final float DOWN = 0.375F;

    private TourniquetArmRenderer() {
    }

    @SubscribeEvent
    public static void onRenderArm(RenderArmEvent event) {
        AbstractClientPlayer player = event.getPlayer();
        boolean left = event.getArm() == HumanoidArm.LEFT;
        if (!ClientTourniquetTracker.has(player.getId(), (left ? LimbType.LEFT_ARM : LimbType.RIGHT_ARM).ordinal())) {
            return;
        }
        boolean slim = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof LivingEntityRenderer<?, ?> r
                && r.getModel() instanceof BodyRenderer.SlimArms m && m.ahf$slim();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(left ? 0.3125F : -0.3125F, slim ? 0.15625F : 0.125F, 0.0F);
        TourniquetLayer.arm(pose, left, slim, DOWN, event.getPackedLight(), OverlayTexture.NO_OVERLAY, DirectPass.HAND);
        pose.popPose();
    }
}
