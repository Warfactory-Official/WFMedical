package com.wf.wfmedical.mixin.body;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Hits are heard from what they strike ({@code wflib:hit.*}); drowning, burning and freezing keep their own sounds. */
@Mixin(Player.class)
public abstract class PlayerMixin {

    @ModifyReturnValue(method = "getHurtSound", at = @At("RETURN"))
    private SoundEvent wfmedical$noGrunt(SoundEvent sound) {
        return sound == SoundEvents.PLAYER_HURT ? null : sound;
    }

    @ModifyReturnValue(method = "getDeathSound", at = @At("RETURN"))
    private SoundEvent wfmedical$noDeathGrunt(SoundEvent sound) {
        return null;
    }

    @WrapOperation(method = "attack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I"))
    private int wfmedical$noHearts(ServerLevel level, ParticleOptions type, double x, double y, double z, int count,
                                   double dx, double dy, double dz, double speed, Operation<Integer> original) {
        return 0;
    }
}
