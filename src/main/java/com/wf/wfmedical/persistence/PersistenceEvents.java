package com.wf.wfmedical.persistence;

import com.wf.wfmedical.body.attachment.IMedicalData;
import com.wf.wfmedical.body.attachment.MedicalAttachments;
import com.wf.wfmedical.body.MedicalConfig;
import com.wf.wfmedical.body.DerivedStats;
import com.wf.wfmedical.body.MedicalEffects;
import com.wf.wfmedical.body.MedicalEngine;
import com.wf.wfmedical.damage.api.HitOutcome;
import com.wf.wfmedical.damage.api.HitOutcomes;
import com.wf.wflib.armor.api.ArmorResolution;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class PersistenceEvents {

    private PersistenceEvents() {
    }

    @SubscribeEvent
    public static void onPersistentBodyHurt(LivingIncomingDamageEvent event) {
        if (!MedicalConfig.openPersistenceCompat()) {
            return;
        }
        Entity entity = event.getEntity();
        if (entity instanceof Player || entity.level().isClientSide) {
            return;
        }
        if (!(entity instanceof LivingEntity victim) || !OpenPersistenceCompat.isPersistentBody(victim)) {
            return;
        }
        HitOutcome outcome = HitOutcomes.apply(victim, event.getSource(), event.getAmount());
        if (!outcome.taken()) {
            ArmorResolution.applyToEvent(event);
        } else if (outcome.dead()) {
            event.setAmount(outcome.residualDamage(event.getAmount(), victim.getHealth()));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLogoutCopyProfileToBody(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!MedicalConfig.openPersistenceCompat() || !OpenPersistenceCompat.isLoaded()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        IMedicalData playerData = MedicalAttachments.get(player);
        if (playerData == null) {
            return;
        }
        findPersistentBody(player).ifPresent(body -> {
            IMedicalData bodyData = MedicalAttachments.get(body);
            if (bodyData != null) {
                bodyData.load(playerData.save());
                bodyData.bumpRevision();
                if (body instanceof LivingEntity living) {
                    DerivedStats stats = bodyData.getProfile().recompute(MedicalConfig.toPhysiologyParams());
                    MedicalEffects.applyToBody(living, stats);
                }
            }
        });
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLoginCopyProfileFromBody(PlayerEvent.PlayerLoggedInEvent event) {
        if (!MedicalConfig.openPersistenceCompat() || !OpenPersistenceCompat.isLoaded()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        IMedicalData playerData = MedicalAttachments.get(player);
        if (playerData == null) {
            return;
        }
        findPersistentBody(player).ifPresent(body -> {
            IMedicalData bodyData = MedicalAttachments.get(body);
            if (bodyData != null) {
                playerData.load(bodyData.save());
                playerData.bumpRevision();
                MedicalEngine.resync(player, true);
            }
        });
    }

    private static Optional<Entity> findPersistentBody(ServerPlayer player) {
        UUID id = player.getUUID();
        AABB box = player.getBoundingBox().inflate(4.0);
        List<Entity> found = player.level().getEntities((Entity) null, box,
                e -> OpenPersistenceCompat.isPersistentBody(e)
                        && OpenPersistenceCompat.bodyOwner(e).map(id::equals).orElse(false));
        return found.isEmpty() ? Optional.empty() : Optional.of(found.get(0));
    }
}
