package com.wf.wfmedical.body;

import com.wf.ahf.config.AhfConfig;
import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.body.attachment.IMedicalData;
import com.wf.wfmedical.body.attachment.MedicalAttachments;
import com.wf.wfmedical.body.limb.Limb;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.trauma.Trauma;
import com.wf.wfmedical.body.network.BodyNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.damagesource.DamageSource;

import java.util.List;
import java.util.UUID;

public final class MedicalEngine {

    private static final float DEFAULT_MINOR_REGEN_PER_TICK = 0.0006F;
    private static final float MAJOR_WORSEN_PER_TICK = 0.00015F;
    // Systemic pain suppression wears off linearly: morphine (1.0) over 10 min, painkillers (0.5) over 5 min (20 ticks/s).
    private static final float PAIN_SUPPRESSION_DECAY_PER_TICK = 1.0F / (10 * 60 * 20);
    // Local anesthetic (0.9) limb numbing wears off over ~8 min.
    private static final float LOCAL_NUMB_DECAY_PER_TICK = 0.9F / (8 * 60 * 20);

    private static final float STIMULANT_CRASH_LOAD = 0.6F;
    /** Undecayed load keeps anyone who lost ~300 ml of blood down for many minutes. */
    private static final float STIMULANT_CRASH_RESIDUE = 0.4F;

    private MedicalEngine() {
    }

    /** Per-player tick: owner thread only; phase = {@code (tickCount + uuid.hashCode()) mod interval}. */
    public static void onPlayerTick(ServerPlayer player) {
        int interval = Math.max(1, MedicalConfig.updateIntervalTicks());
        if (!due(player.tickCount, player.getUUID(), interval)) {
            return;
        }
        tickPlayer(player, MedicalConfig.toPhysiologyParams(), interval);
    }

    static boolean due(int tickCount, UUID id, int interval) {
        return Math.floorMod(tickCount + id.hashCode(), interval) == 0;
    }

    private static void tickPlayer(ServerPlayer player, PhysiologyParams params, int interval) {
        IMedicalData data = MedicalAttachments.get(player);
        if (data == null) {
            return;
        }
        MedicalProfile profile = data.getProfile();

        if ((player.isCreative() || player.isSpectator()) && MedicalConfig.effectImmuneInCreative()) {
            MedicalEffects.clear(player);
            return;
        }

        if (player.getHealth() <= 0.0F) {
            return;
        }

        if (!isActive(profile)) {
            return;
        }

        long nowTick = player.level().getGameTime();

        if (profile.hasActiveTreatment()) {
            BodyHooks.ACTIVE_TREATMENT.get().tick(player, profile, nowTick);
        }

        bleedAndRegen(profile, params, interval);

        advanceStress(player, profile, interval, nowTick);

        if (profile.isReviveGraceActive() && nowTick >= profile.getReviveGraceUntilTick()) {
            profile.setReviveGraceUntilTick(0L);
            profile.markDirty();
        }

        advanceTrauma(profile, interval);

        advanceSubstances(player, profile, nowTick, interval);

        attemptWake(player, profile);

        boolean wasDirty = profile.isDirty();
        HealthState beforeState = profile.getState();
        DerivedStats stats = settle(profile, params, nowTick);
        if (stats.state() != beforeState && (BalanceLog.on() || stats.state() == HealthState.UNCONSCIOUS)) {
            BalanceLog.transition(player, beforeState, stats.state(), profile);
        }
        if (AhfConfig.logHitDetection() && stats.state() != beforeState) {
            WFMedical.LOGGER.info("[{}] state transition: {} {} -> {} at tick {} (health={})", WFMedical.MOD_ID,
                    player.getName().getString(), beforeState, stats.state(), nowTick,
                    String.format("%.1f", player.getHealth()));
        }
        if (stats.state() == HealthState.DEAD && player.getHealth() > 0.0F) {
            killByBleedingOut(player, profile);
        }

        if (wasDirty) {
            // When WFMedical owns regen it drives health UP to the medical value too (not just down), so it
            // no longer relies on vanilla natural regen for recovery. See BodyEvents#onLivingHeal.
            MedicalEffects.apply(player, stats, MedicalConfig.manageNaturalRegen());
        }

        int armWeakness = MedicalConfig.brokenArmMeleeWeaknessLevel();
        if (armWeakness > 0 && stats.anyArmFracture()) {
            player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 60, armWeakness - 1, true, false, true));
        }

        if (wasDirty) {
            data.bumpRevision();
        }
        if (data.needsSync()) {
            BodyNetwork.syncTo(player, profile);
            data.markSynced();
        }

        reconcileDownedBroadcast(player, profile);
    }

    /** Blood loss, regeneration and heart rate over {@code interval} ticks: the entity-free head of a player tick. */
    public static void bleedAndRegen(MedicalProfile profile, PhysiologyParams params, int interval) {
        double bleeding = MedicalConfig.enableBleeding() ? profile.cached().totalBleeding() : 0.0D;
        if (bleeding > 0.0D) {
            profile.setBloodMl(profile.getBloodMl() - bleeding * interval);
        }

        double bloodRegenPerSecond = MedicalConfig.bloodRegenMlPerSecond();
        // Only regenerate once bleeding is fully under control: any active haemorrhage (even one merely
        // slowed by a tourniquet, which never drops to zero) pauses regen entirely. Stop the bleed first,
        // then the body rebuilds volume. setBloodMl clamps at max, so this stops cleanly once topped up.
        if (bloodRegenPerSecond > 0.0D && bleeding <= 0.0D && profile.getBloodMl() < profile.getMaxBloodMl()) {
            // interval is ticks since the last update; 20 ticks = 1s.
            profile.setBloodMl(profile.getBloodMl() + bloodRegenPerSecond / 20.0D * interval);
        }

        advanceHeartRate(profile, params, interval);
    }

    /** Recompute when dirty, then latch, adrenaline and bleed-out progress: the entity-free tail of a player tick. */
    public static DerivedStats settle(MedicalProfile profile, PhysiologyParams params, long nowTick) {
        DerivedStats stats = profile.isDirty() ? profile.recompute(params) : profile.cached();

        if (stats.state() == HealthState.UNCONSCIOUS && profile.getForcedState() == null
                && !profile.isUnconsciousLatched()) {
            profile.setUnconsciousLatched(true);
        }

        if (params.adrenalineEnabled()) {
            if (stats.painKoPending()) {
                if (profile.getPainKoSince() <= 0L) {
                    profile.setPainKoSince(nowTick);
                } else if (!profile.isAdrenalineExhausted()
                        && nowTick - profile.getPainKoSince() >= MedicalConfig.adrenalinePainKoDelayTicks()) {
                    profile.setAdrenalineExhausted(true);
                    profile.markDirty();
                }
            } else if (profile.getPainKoSince() > 0L || profile.isAdrenalineExhausted()) {
                profile.setPainKoSince(0L);
                profile.setAdrenalineExhausted(false);
                profile.markDirty();
            }
        }

        updateDeathProgress(profile, params);
        return stats;
    }

    /**
     * The one stateful step of the circulatory model: everything else about circulation is derived, but the
     * heart rate carries over from the last interval and chases its target. It runs after blood loss and
     * regen so it reacts to the volume the patient actually has now. {@code package-private} rather than
     * {@code private} only so the unit suite can drive it, as with {@link #advanceTrauma}.
     */
    static void advanceHeartRate(MedicalProfile profile, PhysiologyParams params, int interval) {
        if (!params.heartRateEnabled()) {
            return;
        }
        double maxBlood = profile.getMaxBloodMl();
        double ratio = maxBlood <= 0.0D ? 1.0D : profile.getBloodMl() / maxBlood;
        DerivedStats stats = profile.cached();
        float next = Cardio.advanceHeartRate(profile.getHeartRate(), ratio, stats.totalPain(),
                profile.getStimulant(), profile.getPainSuppression(), interval / 20.0D, params);
        profile.setHeartRate(next);
    }

    private static void advanceStress(ServerPlayer player, MedicalProfile profile, int interval, long nowTick) {
        BlockPos head = BlockPos.containing(player.getEyePosition());
        stepStress(profile, player.level().getMaxLocalRawBrightness(head), interval, nowTick,
                MedicalConfig.stressParams(), PsyProtection.pass(player));
    }

    /** {@code package-private} for the unit suite. */
    static void stepStress(MedicalProfile profile, int light, int interval, long nowTick, Stress.Params params) {
        stepStress(profile, light, interval, nowTick, params, 1.0F);
    }

    /** @param psyPass share of a rise that gets through (psy protection, {@code PsyProtection#pass}) */
    static void stepStress(MedicalProfile profile, int light, int interval, long nowTick, Stress.Params params,
                           float psyPass) {
        if (!params.enabled()) {
            profile.setStress(0.0F);
            return;
        }
        float before = profile.getStress();
        boolean calm = light > params.darkLightLevel()
                && nowTick - profile.getStressRoseTick() >= params.regenDelayTicks();
        float next = Stress.advance(before, profile.cached().totalPain(), calm, interval / 20.0D, params);
        if (next > before) {
            profile.addStress((next - before) * psyPass, nowTick);
        } else {
            profile.setStress(next);
        }
    }

    private static void reconcileDownedBroadcast(ServerPlayer player, MedicalProfile profile) {
        boolean nowDowned = profile.isDowned();
        if (nowDowned != profile.isLastBroadcastDowned()) {
            BodyNetwork.broadcastDowned(player, nowDowned);
            profile.setLastBroadcastDowned(nowDowned);
            MedicalStance.downed(player, nowDowned);
        }
    }

    private static void advanceSubstances(ServerPlayer player, MedicalProfile profile, long nowTick, int interval) {
        if (profile.getStimulant() > 0.0F && nowTick >= profile.getStimulantEndTick()) {
            profile.setStimulant(0.0F);
            stimulantCrash(profile, nowTick);
            profile.markDirty();
        }
        if (profile.getClottingBoost() > 0.0F && nowTick >= profile.getClottingBoostEndTick()) {
            profile.setClottingBoost(0.0F);
            profile.markDirty();
        }
        if (profile.getThinning() > 0.0F && nowTick >= profile.getThinningEndTick()) {
            profile.setThinning(0.0F);
        }

        boolean severeOverdose = MedicalConfig.overdoseLethalEnabled()
                && MedicalConfig.overdoseLethalThreshold() > 0.0D
                && profile.getDrugLoad() >= MedicalConfig.overdoseLethalThreshold();

        long grace = profile.getBlackoutGraceUntil();
        if (grace > 0L) {
            if (nowTick >= grace) {
                profile.setBlackoutGraceUntil(0L);
                profile.setOverdoseUnconscious(true);
                profile.setUnconsciousLatched(true);
                profile.markDirty();
            } else {
                player.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 80, 0, true, false, false));
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 1, true, false, true));
            }
        }

        float load = profile.getDrugLoad();
        if (load > 0.0F) {
            float decayed = (float) Math.max(0.0D, load - MedicalConfig.drugDecayPerTick() * interval);
            profile.setDrugLoad(decayed);
        }

        if (severeOverdose && profile.isOverdoseUnconscious() && profile.getState() != HealthState.DEAD) {
            float drain = (float) (MedicalConfig.overdoseLethalDrainPerTick() * interval);
            if (drain > 0.0F) {
                float current = player.getHealth();
                float next = current - drain;
                if (next > 1.0F) {
                    player.setHealth(next);
                } else {
                    killByOverdose(player, profile);
                }
            }
        }
    }

    /** The overdose a stimulant masked while it ran; naloxone before the end avoids it. */
    static void stimulantCrash(MedicalProfile profile, long nowTick) {
        if (profile.getDrugLoad() < STIMULANT_CRASH_LOAD || profile.isOverdoseUnconscious()
                || profile.getBlackoutGraceUntil() > 0L || profile.isAsphyxiating()
                || profile.isAsphyxiaUnconscious()) {
            return;
        }
        profile.setDrugLoad(STIMULANT_CRASH_RESIDUE);
        profile.setBlackoutGraceUntil(nowTick + Math.max(1, MedicalConfig.blackoutGraceTicks()));
    }

    private static void attemptWake(ServerPlayer player, MedicalProfile profile) {
        if (!profile.isUnconsciousLatched()) {
            return;
        }
        if (profile.cached().state() != HealthState.UNCONSCIOUS) {
            return;
        }
        boolean severeOverdose = MedicalConfig.overdoseLethalEnabled()
                && MedicalConfig.overdoseLethalThreshold() > 0.0D
                && profile.getDrugLoad() >= MedicalConfig.overdoseLethalThreshold();
        if (severeOverdose || profile.isAsphyxiaUnconscious()) {
            return;
        }
        DerivedStats stats = profile.cached();
        if (stats.effectiveMaxHealth() <= 0.0F) {
            return;
        }
        if (wakeupScore(profile, stats) > MedicalConfig.wakeupScoreThreshold()) {
            return;
        }
        if (player.getRandom().nextFloat() < (float) MedicalConfig.wakeChance()) {
            wakeUp(profile);
        }
    }

    private static void wakeUp(MedicalProfile profile) {
        profile.setUnconsciousLatched(false);
        profile.setOverdoseUnconscious(false);
        profile.setOverdoseUntilTick(0L);
        profile.setBlackoutGraceUntil(0L);
        profile.clearAsphyxia();
        profile.setPainKoSince(0L);
        profile.setAdrenalineExhausted(false);
        profile.markDirty();
    }

    public static double wakeupScore(MedicalProfile profile, DerivedStats stats) {
        double maxBlood = profile.getMaxBloodMl();
        double lossFraction = maxBlood <= 0.0D ? 0.0D : 1.0D - (profile.getBloodMl() / maxBlood);
        if (lossFraction < 0.0D) {
            lossFraction = 0.0D;
        }
        double bloodUnc = MedicalConfig.bloodUnconsciousLossFraction();
        double bloodScore = bloodUnc <= 0.0D ? 0.0D : clamp01(lossFraction / bloodUnc);

        float painShock = MedicalConfig.painShockThreshold();
        float painUnc = MedicalConfig.painUnconsciousThreshold();
        double painScore = 0.0D;
        float painSpan = painUnc - painShock;
        if (painSpan > 0.0F && stats.systemicPain() > painShock) {
            painScore = clamp01((stats.systemicPain() - painShock) / painSpan);
        }

        double lethal = MedicalConfig.overdoseLethalThreshold();
        double drugScore = lethal <= 0.0D ? 0.0D : clamp01(profile.getDrugLoad() / lethal);

        double bleedRef = MedicalConfig.wakeupBleedReference();
        double bleedScore = bleedRef <= 0.0D ? 0.0D : clamp01(stats.totalBleeding() / bleedRef);

        return MedicalConfig.wakeupBloodWeight() * bloodScore
                + MedicalConfig.wakeupPainWeight() * painScore
                + MedicalConfig.wakeupDrugWeight() * drugScore
                + MedicalConfig.wakeupBleedWeight() * bleedScore;
    }

    private static double clamp01(double v) {
        return v < 0.0D ? 0.0D : (v > 1.0D ? 1.0D : v);
    }

    public static void tickBreathing(ServerPlayer player, MedicalProfile profile) {
        if ((player.isCreative() || player.isSpectator()) && MedicalConfig.effectImmuneInCreative()) {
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

    private static void killByBleedingOut(ServerPlayer player, MedicalProfile profile) {
        kill(player, profile, DamageSources.bleedingOut(player.level()));
    }

    private static void killByGivingUp(ServerPlayer player, MedicalProfile profile) {
        kill(player, profile, DamageSources.givingUp(player.level()));
    }

    private static void killByAsphyxia(ServerPlayer player, MedicalProfile profile) {
        kill(player, profile, DamageSources.asphyxiation(player.level()));
    }

    private static void killByOverdose(ServerPlayer player, MedicalProfile profile) {
        kill(player, profile, DamageSources.overdose(player.level()));
    }

    private static void kill(ServerPlayer player, MedicalProfile profile, DamageSource source) {
        profile.enterDeadState(true);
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

    private static boolean isActive(MedicalProfile profile) {
        if (profile.isDirty() || profile.getPainSuppression() > 0.0F || profile.hasActiveTreatment()
                || profile.getStress() > 0.0F) {
            return true;
        }
        if (profile.getDrugLoad() > 0.0F || profile.isOverdoseUnconscious() || profile.getOverdoseUntilTick() > 0L
                || profile.isUnconsciousLatched() || profile.getBlackoutGraceUntil() > 0L
                || profile.anyLocalNumbing() || profile.getPainKoSince() > 0L || profile.isAdrenalineExhausted()
                || profile.isAsphyxiating() || profile.isAsphyxiaUnconscious()
                || profile.getStimulant() > 0.0F || profile.getClottingBoost() > 0.0F) {
            return true;
        }
        DerivedStats c = profile.cached();
        if (c.totalBleeding() > 0.0D || c.totalPain() > 0.0F || c.healthModifier() > 0.0F) {
            return true;
        }
        if (profile.getBloodMl() < MedicalConfig.bloodLowFraction() * profile.getMaxBloodMl()) {
            return true;
        }
        // A heart that has not settled back to resting still has to be brought down, and it drives the
        // bleed rate while it is up.
        if (Math.abs(profile.getHeartRate() - (float) MedicalConfig.heartRateResting()) > 0.5F) {
            return true;
        }
        // Keep ticking a not-yet-full player so natural blood regen can top them back up to max (the
        // blood-low check above only covers the deep-loss band; regen also needs to run in 60%..100%).
        if (MedicalConfig.bloodRegenMlPerSecond() > 0.0D && profile.getBloodMl() < profile.getMaxBloodMl()) {
            return true;
        }
        return c.state() != HealthState.HEALTHY;
    }

    /**
     * The per-tick wound step: self-heal, worsening, drug/numbing decay. Pure over the profile plus config,
     * with no entity or level involved -- {@code package-private} rather than {@code private} only so the
     * unit suite can drive it directly; nothing outside {@link MedicalEngine} calls it.
     */
    public static void advanceTrauma(MedicalProfile profile, int interval) {
        if (profile.getPainSuppression() > 0.0F) {
            profile.setPainSuppression(profile.getPainSuppression() - PAIN_SUPPRESSION_DECAY_PER_TICK * interval);
        }
        float clot = profile.getClottingBoost();
        double selfHealThreshold = MedicalConfig.bleedingSelfHealThreshold();
        double selfHealRate = MedicalConfig.bleedingSelfHealRate();
        if (clot > 0.0F) {
            selfHealThreshold = Math.min(1.0, selfHealThreshold + clot * MedicalConfig.clottingBoostThresholdBonus());
            selfHealRate *= (1.0 + clot * MedicalConfig.clottingBoostRateMultiplier());
        }
        for (LimbType lt : LimbType.VALUES) {
            Limb limb = profile.limb(lt);
            if (limb.getLocalNumbing() > 0.0F) {
                limb.setLocalNumbing(limb.getLocalNumbing() - LOCAL_NUMB_DECAY_PER_TICK * interval);
                profile.markDirty();
            }
            List<Trauma> traumas = limb.getTraumas();
            if (traumas.isEmpty()) {
                if (limb.getMinorDamage() > 0.0F) {
                    limb.setMinorDamage(limb.getMinorDamage() - DEFAULT_MINOR_REGEN_PER_TICK * interval * limb.getMaxHealth());
                    limb.markDirty();
                    profile.markDirty();
                }
                continue;
            }
            boolean changed = false;
            for (int i = traumas.size() - 1; i >= 0; i--) {
                Trauma t = traumas.get(i);
                float typeHeal = t.getType().getHealSpeedPerTick() * interval;
                if (t.isMinor()) {
                    float rate = typeHeal > 0.0F ? typeHeal : DEFAULT_MINOR_REGEN_PER_TICK * interval;
                    t.setSeverity(t.getSeverity() - rate);
                    if (t.getSeverity() <= 0.0F) {
                        traumas.remove(i);
                    }
                    changed = true;
                } else {
                    boolean handled = t.isTreated() || t.isStabilized();
                    if (handled) {
                        if (typeHeal > 0.0F) {
                            t.setSeverity(t.getSeverity() - typeHeal);
                            if (t.getSeverity() <= 0.0F && !t.getType().isPermanent()) {
                                traumas.remove(i);
                            }
                            changed = true;
                        }
                    } else if (t.isBleedControlledOnly()) {
                        // Bleeding is dressed but the wound itself is untreated (e.g. a crush): it is
                        // frozen -- no self-clot, no worsening, no regeneration -- and keeps contributing
                        // pain and health reduction until a suture or medkit actually treats it.
                        continue;
                    } else {
                        boolean bleeds = t.getType().getBleedingPerSeverity() > 0.0F;
                        double fractureMinutes = MedicalConfig.fractureSelfHealMinutes();
                        if (bleeds && t.getSeverity() <= (float) selfHealThreshold) {
                            t.setSeverity(t.getSeverity() - (float) selfHealRate * interval);
                            if (t.getSeverity() <= 0.0F && !t.getType().isPermanent()) {
                                traumas.remove(i);
                            }
                            changed = true;
                        } else if (t.isFracture() && fractureMinutes > 0.0) {
                            float rate = (float) (1.0 / (fractureMinutes * 1200.0));
                            t.setSeverity(t.getSeverity() - rate * interval);
                            if (t.getSeverity() <= 0.0F && !t.getType().isPermanent()) {
                                traumas.remove(i);
                            }
                            changed = true;
                        } else if (t.getSeverity() < t.getType().getMaxSeverity()) {
                            t.setSeverity(t.getSeverity() + MAJOR_WORSEN_PER_TICK * interval);
                            changed = true;
                        }
                    }
                }
            }
            if (limb.getMinorDamage() > 0.0F) {
                limb.setMinorDamage(limb.getMinorDamage() - DEFAULT_MINOR_REGEN_PER_TICK * interval * limb.getMaxHealth());
                changed = true;
            }
            if (changed) {
                limb.markDirty();
                profile.markDirty();
            }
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

    /** Bleed-out progress, 0..1 across the unconscious..death blood-loss band. See {@link #advanceTrauma}. */
    static void updateDeathProgress(MedicalProfile profile, PhysiologyParams params) {
        double maxBlood = profile.getMaxBloodMl();
        double lossFraction = maxBlood <= 0.0D ? 0.0D : 1.0D - (profile.getBloodMl() / maxBlood);
        double start = params.bloodUnconsciousLossFraction();
        double span = params.bloodDeathLossFraction() - start;
        float progress;
        if (span <= 0.0D) {
            progress = lossFraction >= params.bloodDeathLossFraction() ? 1.0F : 0.0F;
        } else {
            progress = (float) ((lossFraction - start) / span);
        }
        profile.setDeathProgress(progress);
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
        boolean applyEffects = !((player.isCreative() || player.isSpectator())
                && MedicalConfig.effectImmuneInCreative());
        resync(player, applyEffects);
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

    static boolean bypassHurt(ServerPlayer player) {
        IMedicalData data = MedicalAttachments.get(player);
        return data != null && player.level().getGameTime() < data.getProfile().getBypassHurtUntil();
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
