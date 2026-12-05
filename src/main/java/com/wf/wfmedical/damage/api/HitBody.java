package com.wf.wfmedical.damage.api;

import com.wf.wfmedical.body.MedicalProfile;
import com.wf.wfmedical.body.attachment.IMedicalData;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.trauma.TraumaTypes;
import com.wf.wflib.armor.api.ArmorOutcome;
import com.wf.wflib.armor.api.ArmorResult;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;

import java.util.List;

/**
 * Seam of {@link HitOutcomes}: a medical body as one hit sees it. Adapters: online player, persistent body;
 * they differ only where a live {@code ServerPlayer} is needed ({@link #cancelTreatment}, {@link #react}).
 */
public interface HitBody {

    IMedicalData data();

    long gameTime();

    RandomSource random();

    float health();

    TraumaTypes.Lookup traumaTypes();

    /** Limbs the hit passes through, first = struck. Non-empty. */
    List<LimbType> pickLimbs(Hit hit);

    /** Energy fraction kept per further limb of a penetrating hit. */
    double penetrationFalloff();

    /** @param applyWear false for limbs a round carries on into: one impact => one wear charge */
    ArmorResult armor(LimbType limb, DamageSource source, float amount, boolean applyWear);

    /** Dead transition of the medical state; the entity itself dies from the event amount. */
    void die();

    void cancelTreatment(String reason);

    /** A non-fatal hit on a conscious body. {@code through}: energy past armour into the wound. */
    void react(Hit hit, LimbType primary, ArmorOutcome armor, float through);

    /** Recompute derived state and publish it now, not next medical tick. */
    void resync();

    /** {@code [balance]} line; only called while {@code BalanceLog.on()}. */
    void balanceLog(Hit hit, boolean wasDowned, boolean finishedOff, boolean instakill);
}
