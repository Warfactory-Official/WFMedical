package com.wf.wfmedical.body;

import com.wf.ahf.config.AhfConfig;
import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.body.api.Eligibility;
import com.wf.wfmedical.body.attachment.IMedicalData;
import com.wf.wfmedical.body.attachment.MedicalAttachments;
import com.wf.wfmedical.body.limb.Limb;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.trauma.Trauma;
import com.wf.wfmedical.body.network.BodyNetwork;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.damagesource.DamageSource;

import java.util.List;
import java.util.UUID;

public final class MedicalEngine {

    private MedicalEngine() {
    }

    /** Per-player tick: owner thread only; phase = {@code (tickCount + uuid.hashCode()) mod interval}. */
    public static void onPlayerTick(ServerPlayer player) {
        int interval = Math.max(1, MedicalConfig.updateIntervalTicks());
        if (!MedicalTick.due(player.tickCount, player.getUUID(), interval)) {
            return;
        }
        tickPlayer(player, MedicalConfig.toPhysiologyParams(), interval);
    }

    private static void tickPlayer(ServerPlayer player, PhysiologyParams params, int interval) {
        IMedicalData data = MedicalAttachments.get(player);
        switch (Eligibility.tick(player, data)) {
            case SKIP -> {
                return;
            }
            case IMMUNE -> {
                MedicalEffects.clear(player);
                return;
            }
            case RUN -> {
            }
        }
        MedicalProfile profile = data.getProfile();
        long nowTick = player.level().getGameTime();

        if (profile.hasActiveTreatment()) {
            BodyHooks.ACTIVE_TREATMENT.get().tick(player, profile, nowTick);
        }

        BlockPos head = BlockPos.containing(player.getEyePosition());
        MedicalTick.Result r = MedicalTick.run(data, params, new MedicalTick.Input(nowTick, interval,
                player.level().getMaxLocalRawBrightness(head), PsyProtection.pass(player), player.getHealth(),
                player.getRandom()::nextFloat));

        for (MedicalTick.Effect effect : r.effects()) {
            switch (effect) {
                case MedicalTick.Potion p -> player.addEffect(potion(p));
                case MedicalTick.SetHealth h -> player.setHealth(h.health());
            }
        }

        if (r.after() != r.before() && (BalanceLog.on() || r.after() == HealthState.UNCONSCIOUS)) {
            BalanceLog.transition(player, r.before(), r.after(), profile);
        }
        if (AhfConfig.logHitDetection() && r.after() != r.before()) {
            WFMedical.LOGGER.info("[{}] state transition: {} {} -> {} at tick {} (health={})", WFMedical.MOD_ID,
                    player.getName().getString(), r.before(), r.after(), nowTick,
                    String.format("%.1f", player.getHealth()));
        }
        for (MedicalTick.Kill kill : r.kills()) {
            strike(player, profile, switch (kill) {
                case BLEEDING_OUT -> DamageSources.bleedingOut(player.level());
                case OVERDOSE -> DamageSources.overdose(player.level());
            });
        }

        if (r.wasDirty()) {
            // When WFMedical owns regen it drives health UP to the medical value too (not just down), so it
            // no longer relies on vanilla natural regen for recovery. See BodyEvents#onLivingHeal.
            MedicalEffects.apply(player, r.stats(), MedicalConfig.manageNaturalRegen());
        }
        if (r.sync()) {
            BodyNetwork.syncTo(player, profile);
            data.markSynced();
        }
        broadcastDowned(player, r.downedBroadcast());
    }

    private static MobEffectInstance potion(MedicalTick.Potion p) {
        return switch (p.kind()) {
            case NAUSEA -> new MobEffectInstance(MobEffects.CONFUSION, p.ticks(), p.amplifier(), true, false, false);
            case SLOWNESS -> new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, p.ticks(), p.amplifier(), true, false, true);
            case WEAKNESS -> new MobEffectInstance(MobEffects.WEAKNESS, p.ticks(), p.amplifier(), true, false, true);
        };
    }

    private static void reconcileDownedBroadcast(ServerPlayer player, MedicalProfile profile) {
        broadcastDowned(player, MedicalTick.reconcileDownedBroadcast(profile));
    }

    private static void broadcastDowned(ServerPlayer player, @Nullable Boolean downed) {
        if (downed != null) {
            BodyNetwork.broadcastDowned(player, downed);
            MedicalStance.downed(player, downed);
        }
    }

    public static void tickBreathing(ServerPlayer player, MedicalProfile profile) {
        if (Eligibility.exempt(player)) {
            if (profile.isAsphyxiating() || profile.isAsphyxiaUnconscious()) {
                profile.clearAsphyxia();
                profile.markDirty();
                resync(player);
            }
            return;
        }
        if (player.getHealth() <= 0.0F) {
            return;
        }

        boolean drowning = MedicalConfig.drowningAsphyxiaEnabled()
                && player.isUnderWater() && player.getAirSupply() <= 0;

        if (!profile.isAsphyxiating() && !profile.isAsphyxiaUnconscious() && !drowning) {
            return;
        }

        long now = player.level().getGameTime();
        boolean drugCause = MedicalConfig.asphyxiaEnabled()
                && profile.getDrugLoad() >= (float) MedicalConfig.asphyxiaThreshold();
        boolean causeActive = drowning || drugCause;

        if (profile.isAsphyxiaUnconscious()) {
            player.setAirSupply(0);
            if (!causeActive) {
                profile.clearAsphyxia();
                profile.markDirty();
                resync(player);
                return;
            }
            if (now >= profile.getAsphyxiaDeadlineTick()) {
                killByAsphyxia(player, profile);
            }
            return;
        }

        if (profile.isAsphyxiating()) {
            if (!causeActive) {
                profile.clearAsphyxia();
                profile.markDirty();
                resync(player);
                return;
            }
            player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 40,
                    MedicalConfig.asphyxiaWeaknessAmplifier(), true, false, true));
            int air = player.getAirSupply();
            player.setAirSupply(air > 0 ? Math.max(0, air - MedicalConfig.asphyxiaAirLossPerTick()) : 0);
            if (now - profile.getAsphyxiaSince()
                    >= MedicalConfig.asphyxiaStruggleTicks() + MedicalConfig.blackoutGraceTicks()) {
                player.setAirSupply(0);
                profile.setAsphyxiating(false);
                profile.setAsphyxiaUnconscious(true);
                profile.setUnconsciousLatched(true);
                profile.setAsphyxiaDeadlineTick(now + MedicalConfig.asphyxiaUnconsciousTicks());
                profile.markDirty();
                resync(player);
            }
            return;
        }

        if (drowning) {
            profile.startAsphyxia(now);
            profile.markDirty();
            resync(player);
        }
    }

    public static void giveUp(ServerPlayer player) {
        if (player == null || !MedicalConfig.enableGiveUp()) {
            return;
        }
        IMedicalData data = MedicalAttachments.get(player);
        if (data == null) {
            return;
        }
        MedicalProfile profile = data.getProfile();
        if (!profile.isDowned() || player.getHealth() <= 0.0F) {
            return;
        }
        killByGivingUp(player, profile);
    }

    private static void killByGivingUp(ServerPlayer player, MedicalProfile profile) {
        kill(player, profile, DamageSources.givingUp(player.level()));
    }

    private static void killByAsphyxia(ServerPlayer player, MedicalProfile profile) {
        kill(player, profile, DamageSources.asphyxiation(player.level()));
    }

    private static void kill(ServerPlayer player, MedicalProfile profile, DamageSource source) {
        profile.enterDeadState(true);
        strike(player, profile, source);
    }

    /** Profile already dead. */
    private static void strike(ServerPlayer player, MedicalProfile profile, DamageSource source) {
        if (profile.hasActiveTreatment()) {
            BodyHooks.ACTIVE_TREATMENT.get().cancel(player, "dead");
        }
        creditLastDamagingPlayer(player, profile);
        player.hurt(source, Float.MAX_VALUE);
    }

    private static void creditLastDamagingPlayer(ServerPlayer player, MedicalProfile profile) {
        UUID uuid = profile.getLastDamagingPlayer();
        if (uuid == null) {
            return;
        }
        if (player.level().getGameTime() - profile.getLastDamageTick() > MedicalConfig.deathAttributionWindowTicks()) {
            return;
        }
        // same-level lookup only: PlayerList is main-thread state
        ServerPlayer killer = player.serverLevel().getEntity(uuid) instanceof ServerPlayer sp ? sp : null;
        if (killer != null && killer != player) {
            player.setLastHurtByPlayer(killer);
        }
    }

    /**
     * Outside healing (an artefact, a mod's regen): {@code hp} health points spent closing wounds that are healing
     * anyway -- minor traumas (a fall's blunt trauma, burns) first, then treated or stabilised majors. Untreated
     * majors (and so anything still bleeding untreated) are left for medicine. Returns the points used.
     */
    public static float restore(MedicalProfile profile, float hp) {
        float left = hp;
        for (int pass = 0; pass < 2 && left > 0.0F; pass++) {
            for (LimbType lt : LimbType.VALUES) {
                Limb limb = profile.limb(lt);
                List<Trauma> traumas = limb.getTraumas();
                boolean changed = false;
                for (int i = traumas.size() - 1; i >= 0 && left > 0.0F; i--) {
                    Trauma t = traumas.get(i);
                    boolean eligible = pass == 0 ? t.isMinor()
                            : !t.isMinor() && (t.isTreated() || t.isStabilized()) && !t.getType().isPermanent();
                    float perSeverity = t.getType().getHealthReductionPerSeverity();
                    if (!eligible || perSeverity <= 0.0F) {
                        continue;
                    }
                    float whole = t.getSeverity() * perSeverity;
                    if (left >= whole) {
                        traumas.remove(i);
                        left -= whole;
                    } else {
                        t.setSeverity(t.getSeverity() - left / perSeverity);
                        left = 0.0F;
                    }
                    changed = true;
                }
                if (changed) {
                    limb.markDirty();
                    profile.markDirty();
                }
            }
        }
        return hp - left;
    }

    public static void onPlayerJoin(ServerPlayer player) {
        resync(player);
        resendDowned(player);
    }


    private static void resendDowned(ServerPlayer player) {
        IMedicalData data = MedicalAttachments.get(player);
        if (data == null) {
            return;
        }
        MedicalProfile profile = data.getProfile();
        boolean downed = profile.isDowned();
        profile.setLastBroadcastDowned(downed);
        BodyNetwork.broadcastDowned(player, downed);
        MedicalStance.downed(player, downed);
    }

    public static void resync(ServerPlayer player) {
        if (player == null) {
            return;
        }
        resync(player, !Eligibility.exempt(player));
    }

    public static void resync(ServerPlayer player, boolean applyEffects) {
        if (player == null) {
            return;
        }
        IMedicalData data = MedicalAttachments.get(player);
        if (data == null) {
            return;
        }
        MedicalProfile profile = data.getProfile();
        HealthState beforeState = profile.getState();
        DerivedStats stats = profile.recompute(MedicalConfig.toPhysiologyParams());
        if (stats.state() != beforeState && stats.state() == HealthState.UNCONSCIOUS) {
            BalanceLog.transition(player, beforeState, stats.state(), profile);
        }
        if (applyEffects) {
            MedicalEffects.apply(player, stats, true);
        }
        data.bumpRevision();
        BodyNetwork.sendFull(player, profile);
        data.markSynced();
        reconcileDownedBroadcast(player, profile);
    }

    public static void onPlayerLeave(ServerPlayer player) {
        MedicalEffects.clear(player);
        IMedicalData data = MedicalAttachments.get(player);
        if (data != null && data.getProfile().isLastBroadcastDowned()) {
            BodyNetwork.broadcastDowned(player, false);
            data.getProfile().setLastBroadcastDowned(false);
            MedicalStance.downed(player, false);
        }
    }
}
