package com.wf.wfmedical.damage;

import com.wf.wfmedical.body.BalanceLog;
import com.wf.wfmedical.body.MedicalConfig;
import com.wf.wfmedical.body.MedicalProfile;
import com.wf.wfmedical.body.limb.Limb;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.trauma.Trauma;
import com.wf.wfmedical.body.trauma.TraumaCategory;
import com.wf.wfmedical.body.trauma.TraumaType;
import com.wf.wfmedical.body.trauma.TraumaTypes;
import com.wf.wfmedical.damage.api.DamageCategory;
import com.wf.wfmedical.damage.api.Hit;
import com.wf.wfmedical.damage.api.HitBody;
import com.wf.wflib.armor.api.ArmorOutcome;
import com.wf.wflib.armor.api.ArmorResult;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

import java.util.List;
import java.util.Locale;

/** Wound model of one hit: armour per limb, lethal gate, trauma per limb. Mutates the profile only. */
public final class HitResolver {

    private static final float OVERFLOW_BLEED_FACTOR = 0.8F;
    private static final float OVERFLOW_BLEED_MAX = 1.0F;

    private HitResolver() {
    }

    public record HurtResolution(boolean majorTrauma, boolean traumaAdded, ArmorOutcome armor, float through,
                          LimbType primary) {
    }

    /** Wound model on a live victim without the surrounding outcome sequence (WFLabs). */
    public static HurtResolution resolveHit(LivingEntity victim, DamageSource source, float amount,
                                            MedicalProfile profile) {
        return resolve(LiveBody.of(victim),
                new Hit(source, amount, DamageClassifier.classify(source), null, source.getEntity() != null), profile);
    }

    static HurtResolution resolve(HitBody body, Hit hit, MedicalProfile profile) {
        RandomSource rand = body.random();
        long nowTick = body.gameTime();
        TraumaTypes.Lookup registry = body.traumaTypes();

        DamageCategory cat = hit.category();
        List<LimbType> limbs = body.pickLimbs(hit);

        LimbType primary = limbs.get(0);
        ArmorResult resolved = body.armor(primary, hit.source(), hit.amount(), true);
        ArmorOutcome primaryOutcome = resolved.outcome();
        // Wound energy = armour throughput, not incoming amount.
        float throughEnergy = (float) resolved.through();

        float lethal = MedicalConfig.maxHealthPoints() * (float) DamageConfig.majorTraumaFraction(cat);
        // Armour that was damaged but not stopped still passes some of what it ate on as spall.
        float woundEnergy = (float) resolved.through()
                + (primaryOutcome == ArmorOutcome.REDUCED
                ? (float) (resolved.absorbed() * MedicalConfig.armorSpallFraction()) : 0.0F);
        boolean majorTrauma = primaryOutcome != ArmorOutcome.STOPPED
                && DamageConfig.canInstakillOnImpact(cat)
                && throughEnergy >= lethal;
        // Resolve (STALKER GAMMA): a healthy casualty is downed by a hit that would kill, not killed by it.
        boolean resolve = majorTrauma && cat == DamageCategory.BALLISTIC && MedicalConfig.enableBleedout()
                && MedicalConfig.resolveHealthFraction() > 0.0D
                && profile.cached().effectiveCurrentHealth()
                >= MedicalConfig.maxHealthPoints() * (float) MedicalConfig.resolveHealthFraction();
        boolean limbDowned = resolve || (majorTrauma && cat == DamageCategory.BALLISTIC && !primary.isVital()
                && MedicalConfig.enableBleedout()
                && throughEnergy < lethal * (float) MedicalConfig.majorTraumaLimbMultiplier());
        if (BalanceLog.on()) {
            StringBuilder names = new StringBuilder();
            for (LimbType lt : limbs) {
                names.append(lt.name().toLowerCase(Locale.ROOT)).append(',');
            }
            BalanceLog.resolved(names.toString(), primaryOutcome, throughEnergy, lethal, limbDowned);
        }
        if (majorTrauma && !limbDowned) {
            return new HurtResolution(true, false, primaryOutcome, woundEnergy, primary);
        }
        if (limbDowned) {
            profile.setUnconsciousLatched(true);
            profile.markDirty();
        }

        boolean addedAny = false;
        double falloff = body.penetrationFalloff();
        float energy = throughEnergy;
        for (int i = 0; i < limbs.size(); i++) {
            LimbType limb = limbs.get(i);
            ArmorOutcome outcome;
            float absorbed;
            if (i == 0) {
                outcome = primaryOutcome;
                absorbed = (float) resolved.absorbed();
            } else {
                ArmorResult onward = body.armor(limb, hit.source(), energy, false);
                outcome = onward.outcome();
                absorbed = (float) onward.absorbed();
                energy = (float) onward.through();
            }
            addedAny |= applyLimbTrauma(cat, outcome, limb, energy, absorbed, profile, registry, nowTick, rand);
            energy = (float) (energy * falloff);
        }
        return new HurtResolution(false, addedAny || limbDowned, primaryOutcome, woundEnergy, primary);
    }

    static boolean applyLimbTrauma(DamageCategory cat, ArmorOutcome outcome, LimbType limbType,
                                   float energy, float absorbed, MedicalProfile profile, TraumaTypes.Lookup registry,
                                   long nowTick, RandomSource rand) {
        List<Trauma> generated = TraumaGenerator.generate(cat, outcome, limbType, energy, absorbed, registry,
                nowTick, rand);
        Limb targetLimb = profile.limb(limbType);
        targetLimb.rebuildCache();
        float beforeReduction = targetLimb.getCachedHealthReduction();
        boolean added = mergeTrauma(profile, limbType, generated);
        if (added) {
            TraumaEscalation.escalate(targetLimb, limbType, registry, MedicalConfig.maxTraumaPerLimb(), nowTick);
            applyDepletionEffects(targetLimb, limbType, beforeReduction, registry, nowTick, rand);
        }
        return added;
    }

    private static void applyDepletionEffects(Limb limb, LimbType limbType, float beforeReduction,
                                              TraumaTypes.Lookup registry, long nowTick, RandomSource rand) {
        float cap = MedicalConfig.healthShare(limbType) * MedicalConfig.maxHealthPoints();
        if (cap <= 0.0F) {
            return;
        }
        limb.rebuildCache();
        float afterReduction = limb.getCachedHealthReduction();
        if (afterReduction < cap) {
            return;
        }
        int maxPerLimb = MedicalConfig.maxTraumaPerLimb();
        if (MedicalConfig.enableFractures() && !limb.hasCachedFracture()
                && (limbType.isArm() || limbType.isLeg())) {
            TraumaType fracture = resolveTrauma(registry, "fracture", TraumaCategory.FRACTURE);
            if (fracture != null) {
                limb.tryMerge(new Trauma(fracture, limbType, 1.0F, nowTick), maxPerLimb, MedicalConfig::maxTraumaPerCategory);
            }
        }
        float overflow = afterReduction - Math.max(cap, beforeReduction);
        if (overflow > 0.0F && MedicalConfig.enableBleeding()) {
            TraumaType bleed = resolveTrauma(registry, "laceration_large", TraumaCategory.LACERATION);
            if (bleed != null) {
                float sev = Math.min(overflow * OVERFLOW_BLEED_FACTOR, OVERFLOW_BLEED_MAX);
                if (sev > 0.0F) {
                    limb.tryMerge(new Trauma(bleed, limbType, sev, nowTick), maxPerLimb, MedicalConfig::maxTraumaPerCategory);
                }
            }
        }
        limb.rebuildCache();
    }

    private static TraumaType resolveTrauma(TraumaTypes.Lookup registry, String id, TraumaCategory category) {
        TraumaType type = registry.get(id);
        if (type == null) {
            type = registry.firstOfCategory(category);
        }
        return type;
    }

    private static boolean mergeTrauma(MedicalProfile profile, LimbType limb, List<Trauma> generated) {
        boolean added = false;
        int maxPerLimb = MedicalConfig.maxTraumaPerLimb();
        Limb targetLimb = profile.limb(limb);
        for (int i = 0; i < generated.size(); i++) {
            Trauma t = generated.get(i);
            if (t.isFracture() && !MedicalConfig.enableFractures()) {
                continue;
            }
            targetLimb.tryMerge(t, maxPerLimb, MedicalConfig::maxTraumaPerCategory);
            added = true;
        }
        return added;
    }
}
