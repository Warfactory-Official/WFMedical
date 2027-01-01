package com.wf.wfmedical.mixin.body;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @Shadow
    @Final
    Minecraft minecraft;

    /** The hit reaction kicks the camera; the death tilt stays. */
    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
    private void wfmedical$noHurtTilt(CallbackInfo ci) {
        if (minecraft.getCameraEntity() instanceof LivingEntity viewer && !viewer.isDeadOrDying()) {
            ci.cancel();
        }
    }
}
