package com.wf.wfmedical.mixin.body;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@SuppressWarnings("UnresolvedMixinReference")
@Pseudo
@Mixin(targets = "snownee.jade.addon.vanilla.EntityHealthAndArmorProvider", remap = false)
public abstract class JadeHealthMixin {

    @ModifyExpressionValue(
            method = "appendTooltip(Lsnownee/jade/api/ITooltip;Lsnownee/jade/api/EntityAccessor;Lsnownee/jade/api/config/IPluginConfig;)V",
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lsnownee/jade/api/config/IPluginConfig;get(Lnet/minecraft/resources/ResourceLocation;)Z"))
    private boolean wfmedical$hidePlayerHealth(boolean shown, @Local LivingEntity entity) {
        return shown && !(entity instanceof Player);
    }
}
