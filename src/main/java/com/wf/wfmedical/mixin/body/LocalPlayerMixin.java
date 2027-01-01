package com.wf.wfmedical.mixin.body;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.player.LocalPlayer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {

    /** Blood loss lowers health every sync => constant hurt tilt. Hits announce themselves: damage event packet. */
    @WrapWithCondition(method = "hurtTo", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/player/LocalPlayer;hurtTime:I", opcode = Opcodes.PUTFIELD))
    private boolean wfmedical$healthSyncIsNoHit(LocalPlayer self, int hurtTime) {
        return false;
    }
}
