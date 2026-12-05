package com.wf.wfmedical.damage;

import com.wf.wfmedical.body.HealthState;
import com.wf.wfmedical.body.MedicalConfig;
import com.wf.wfmedical.body.MedicalProfile;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.BalanceLog;
import com.wf.wfmedical.damage.api.DamageCategory;
import com.wf.wfmedical.damage.api.Hit;
import com.wf.wfmedical.damage.api.HitBody;
import com.wf.wfmedical.damage.api.HitOutcome;
import com.wf.wfmedical.damage.HitResolver.HurtResolution;

/** Apply-outcome sequence of {@link com.wf.wfmedical.damage.api.HitOutcomes}. */
public final class HitSequence {

    private HitSequence() {
    }

    public static HitOutcome apply(HitBody body, Hit hit) {
        MedicalProfile profile = body.data().getProfile();

        if (hit.attackingPlayer() != null) {
            profile.setLastDamagingPlayer(hit.attackingPlayer(), body.gameTime());
        }

        boolean alreadyDowned = profile.isDowned() || profile.getState() == HealthState.UNCONSCIOUS;
        if (!alreadyDowned) {
            profile.setDownedHitEnergy(0.0F);
        }
        boolean finishDowned = alreadyDowned && MedicalConfig.finishDownedOnHit();

        HurtResolution res = finishDowned ? null : HitResolver.resolve(body, hit, profile);
        // Only an attacker finishes a downed casualty: crawling into a wall or a tick of environment must not.
        if (alreadyDowned && res != null && !res.majorTrauma() && hit.byEntity()) {
            finishDowned = finishesDowned(profile, res);
        }
        if (BalanceLog.on()) {
            profile.recompute(MedicalConfig.toPhysiologyParams());
            body.balanceLog(hit, alreadyDowned, finishDowned, res != null && res.majorTrauma());
        }
        if (finishDowned || (res != null && res.majorTrauma())) {
            body.die();
            return new HitOutcome(true, true, false, res == null ? null : res.armor());
        }

        if (profile.hasActiveTreatment()) {
            body.cancelTreatment("damaged");
        }
        if (!alreadyDowned && reacts(hit.category())) {
            body.react(hit, res.primary(), res.armor(), res.through());
        }
        if (!res.traumaAdded()) {
            return new HitOutcome(true, false, false, res.armor());
        }
        profile.markDirty();
        // Now, not next engine pass: else a downing hit leaves the victim upright for updateIntervalTicks.
        body.resync();
        return new HitOutcome(true, false, true, res.armor());
    }

    /** Impacts push a body around; fire, falls, poison and radiation do not. */
    private static boolean reacts(DamageCategory cat) {
        return switch (cat) {
            case BALLISTIC, EXPLOSION, SLASHING, BLUNT, UNARMED, PIERCING -> true;
            default -> false;
        };
    }

    /**
     * A downed casualty is helpless, not immune: what gets through armour is added up, a head hit counting for
     * more, and past downedFinishEnergy the next hit kills. A few more rounds end it; a graze does not.
     */
    private static boolean finishesDowned(MedicalProfile profile, HurtResolution res) {
        double limit = MedicalConfig.downedFinishEnergy();
        if (limit <= 0.0D) {
            return false;
        }
        float energy = res.through();
        if (res.primary() == LimbType.HEAD) {
            energy *= (float) MedicalConfig.downedHeadMultiplier();
        }
        profile.setDownedHitEnergy(profile.getDownedHitEnergy() + energy);
        return profile.getDownedHitEnergy() >= limit;
    }
}
