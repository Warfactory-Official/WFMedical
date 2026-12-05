package com.wf.wfmedical.damage.api;

import com.wf.wfmedical.body.api.Eligibility;
import com.wf.wfmedical.body.attachment.MedicalAttachments;
import com.wf.wfmedical.damage.DamageClassifier;
import com.wf.wfmedical.damage.HitSequence;
import com.wf.wfmedical.damage.LiveBody;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/** Applies a hit to a medical body: wounds, downed finishing, death, treatment cancel, reactions, resync. */
public final class HitOutcomes {

    private HitOutcomes() {
    }

    /** Live entry: server-side player or persistent body. Ineligible => {@link HitOutcome#NOT_TAKEN}. */
    public static HitOutcome apply(LivingEntity victim, DamageSource source, float amount) {
        if (!Eligibility.hit(victim, MedicalAttachments.get(victim), source, amount)) {
            return HitOutcome.NOT_TAKEN;
        }
        Player attacker = source.getEntity() instanceof Player p && p != victim ? p : null;
        Hit hit = new Hit(source, amount, DamageClassifier.classify(source),
                attacker == null ? null : attacker.getUUID(), source.getEntity() != null);
        return apply(LiveBody.of(victim), hit);
    }

    /** Eligibility already decided. */
    public static HitOutcome apply(HitBody body, Hit hit) {
        return HitSequence.apply(body, hit);
    }
}
