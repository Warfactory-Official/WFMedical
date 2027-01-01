package com.wf.wfmedical.mixin.body;

import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(LivingEntityRenderer.class)
public abstract class HurtTintMixin {

    @ModifyArg(method = "getOverlayCoords", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/texture/OverlayTexture;v(Z)I"))
    private static boolean wfmedical$noRed(boolean hurt) {
        return false;
    }
}
