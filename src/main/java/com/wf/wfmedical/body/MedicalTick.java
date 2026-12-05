package com.wf.wfmedical.body;

import com.wf.wfmedical.body.attachment.IMedicalData;
import com.wf.wfmedical.body.limb.Limb;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.trauma.Trauma;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The Medical tick as a function: mutates the profile and revision, returns what the entity edge must do.
 * No entity, level or network access; {@code MedicalEngine} applies the {@link Result}.
 */
public final class MedicalTick {

    private static final float DEFAULT_MINOR_REGEN_PER_TICK = 0.0006F;
    private static final float MAJOR_WORSEN_PER_TICK = 0.00015F;
    // Systemic pain suppression wears off linearly: morphine (1.0) over 10 min, painkillers (0.5) over 5 min (20 ticks/s).
    private static final float PAIN_SUPPRESSION_DECAY_PER_TICK = 1.0F / (10 * 60 * 20);
    // Local anesthetic (0.9) limb numbing wears off over ~8 min.
    private static final float LOCAL_NUMB_DECAY_PER_TICK = 0.9F / (8 * 60 * 20);

    private MedicalTick() {
    }

    /** Drawn only when a wake attempt is reached. */
    @FunctionalInterface
    public interface Roll {
        float next();
    }

    /** @param health entity health at tick start; {@code psyPass} = {@code PsyProtection#pass} */
    public record Input(long nowTick, int interval, int light, float psyPass, float health, Roll wakeRoll) {
    }

    public enum PotionKind { NAUSEA, SLOWNESS, WEAKNESS }

    public sealed interface Effect {
    }

    public record Potion(PotionKind kind, int ticks, int amplifier) implements Effect {
    }

    public record SetHealth(float health) implements Effect {
    }

    /** Profile already in dead state; edge cancels treatment, credits the killer, hurts. */
    public enum Kill { BLEEDING_OUT, OVERDOSE }

    /**
     * @param before state at tick start
     * @param wasDirty dirty before settle; => effects apply + revision bumped
     * @param sync revision != last synced after bump
     * @param downedBroadcast new downed flag when it differs from the last broadcast, else null
     * @param effects in order, applied before kills
     * @param kills in order; BLEEDING_OUT never follows OVERDOSE
     */
    public record Result(DerivedStats stats, HealthState before, boolean wasDirty, boolean sync,
                         @Nullable Boolean downedBroadcast, List<Effect> effects, List<Kill> kills) {
        public HealthState after() {
            return stats.state();
        }
    }

    /** Phase = {@code (tickCount + uuid.hashCode()) mod interval}. */
    static boolean due(int tickCount, UUID id, int interval) {
        return Math.floorMod(tickCount + id.hashCode(), interval) == 0;
    }

    /** Order: bleed/regen -> stress -> revive grace -> trauma -> substances -> wake -> settle -> kill -> revision -> downed. */
    public static Result run(IMedicalData data, PhysiologyParams params, Input in) {
        MedicalProfile profile = data.getProfile();
        int interval = in.interval();
        long nowTick = in.nowTick();
        List<Effect> effects = new ArrayList<>();
        List<Kill> kills = new ArrayList<>();
        float health = in.health();

        bleedAndRegen(profile, params, interval);

        stepStress(profile, in.light(), interval, nowTick, MedicalConfig.stressParams(), in.psyPass());

        if (profile.isReviveGraceActive() && nowTick >= profile.getReviveGraceUntilTick()) {
            profile.setReviveGraceUntilTick(0L);
            profile.markDirty();
        }

        advanceTrauma(profile, interval);

        health = advanceSubstances(profile, nowTick, interval, health, effects, kills);

        attemptWake(profile, in.wakeRoll());

        boolean wasDirty = profile.isDirty();
        HealthState before = profile.getState();
        DerivedStats stats = settle(profile, params, nowTick);
        if (stats.state() == HealthState.DEAD && health > 0.0F) {
            kill(profile, Kill.BLEEDING_OUT, kills);
        }

        int armWeakness = MedicalConfig.brokenArmMeleeWeaknessLevel();
        if (armWeakness > 0 && stats.anyArmFracture()) {
            effects.add(new Potion(PotionKind.WEAKNESS, 60, armWeakness - 1));
        }

        if (wasDirty) {
            data.bumpRevision();
        }
        return new Result(stats, before, wasDirty, data.needsSync(), reconcileDownedBroadcast(profile), effects, kills);
    }

    /** Sets {@code lastBroadcastDowned}; the caller broadcasts the returned value. */
    @Nullable
    public static Boolean reconcileDownedBroadcast(MedicalProfile profile) {
        boolean nowDowned = profile.isDowned();
        if (nowDowned == profile.isLastBroadcastDowned()) {
            return null;
        }
        profile.setLastBroadcastDowned(nowDowned);
        return nowDowned;
    }

    private static void kill(MedicalProfile profile, Kill cause, List<Kill> kills) {
        profile.enterDeadState(true);
        kills.add(cause);
    }

    private static boolean severeOverdose(MedicalProfile profile) {
        return MedicalConfig.overdoseLethalEnabled()
                && MedicalConfig.overdoseLethalThreshold() > 0.0D
                && profile.getDrugLoad() >= MedicalConfig.overdoseLethalThreshold();
    }

    /** @return entity health after the step; 0 once a kill is queued */
    private static float advanceSubstances(MedicalProfile profile, long nowTick, int interval, float health,
                                           List<Effect> effects, List<Kill> kills) {
        if (profile.getStimulant() > 0.0F && nowTick >= profile.getStimulantEndTick()) {
            profile.setStimulant(0.0F);
            profile.markDirty();
        }
        if (profile.getClottingBoost() > 0.0F && nowTick >= profile.getClottingBoostEndTick()) {
            profile.setClottingBoost(0.0F);
            profile.markDirty();
        }
        if (profile.getThinning() > 0.0F && nowTick >= profile.getThinningEndTick()) {
            profile.setThinning(0.0F);
        }

        boolean severeOverdose = severeOverdose(profile);

        long grace = profile.getBlackoutGraceUntil();
        if (grace > 0L) {
            if (nowTick >= grace) {
                profile.setBlackoutGraceUntil(0L);
                profile.setOverdoseUnconscious(true);
                profile.setUnconsciousLatched(true);
                profile.markDirty();
            } else {
                effects.add(new Potion(PotionKind.NAUSEA, 80, 0));
                effects.add(new Potion(PotionKind.SLOWNESS, 30, 1));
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
                float next = health - drain;
                if (next > 1.0F) {
                    effects.add(new SetHealth(next));
                    return next;
                }
                kill(profile, Kill.OVERDOSE, kills);
                return 0.0F;
            }
        }
        return health;
    }

    private static void attemptWake(MedicalProfile profile, Roll roll) {
        if (!profile.isUnconsciousLatched()) {
            return;
        }
        if (profile.cached().state() != HealthState.UNCONSCIOUS) {
            return;
        }
        if (severeOverdose(profile) || profile.isAsphyxiaUnconscious()) {
            return;
        }
        DerivedStats stats = profile.cached();
        if (stats.effectiveMaxHealth() <= 0.0F) {
            return;
        }
        if (wakeupScore(profile, stats) > MedicalConfig.wakeupScoreThreshold()) {
            return;
        }
        if (roll.next() < (float) MedicalConfig.wakeChance()) {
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

    /** Blood loss, regeneration, heart rate over {@code interval} ticks. */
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

    /** Recompute when dirty, then latch, adrenaline, bleed-out progress. */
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

    /** Only stateful circulation step: rate chases its target after blood loss/regen. */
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

    /** Self-heal, worsening, drug/numbing decay. */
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

    /** Bleed-out progress, 0..1 across the unconscious..death blood-loss band. */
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
}
