package com.wf.wfmedical.damage;

import com.wf.ahf.hit.HitboxApi;
import com.wf.wfmedical.body.BodyHooks;
import com.wf.wfmedical.body.DamageSources;
import com.wf.wfmedical.damage.api.DamageCategory;
import com.wf.wfmedical.damage.api.HitOutcome;
import com.wf.wfmedical.damage.api.HitOutcomes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

public final class DamageEvents {

    private DamageEvents() {
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLivingAttackGapReject(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide) {
            return;
        }
        boolean isPlayer = victim instanceof Player;
        boolean isBody = !isPlayer && BodyHooks.PERSISTENT_BODY.get().test(victim);
        if (!isPlayer && !isBody) {
            return;
        }
        DamageSource src = event.getSource();
        if (src == null || src.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return;
        }
        DamageCategory cat = DamageClassifier.classify(src);
        if (HitboxApi.shouldRejectGap(victim, src, cat.hitCategory())) {
            event.setCanceled(true);
        }
    }

    /** Players are claimed from WFLib armour: a declined hit still gets whole-body armour here. */
    @SubscribeEvent
    public static void onLivingHurt(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (player.level().isClientSide || DamageSources.isEngineKill(event.getSource())) {
            return;
        }
        HitOutcome outcome = HitOutcomes.apply(player, event.getSource(), event.getAmount());
        if (outcome.taken()) {
            event.setAmount(outcome.residualDamage(event.getAmount(), player.getHealth()));
        } else {
            com.wf.wflib.armor.api.ArmorResolution.applyToEvent(event);
        }
    }
}
