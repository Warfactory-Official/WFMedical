package com.wf.wfmedical.damage;

import com.wf.wfmedical.body.attachment.IMedicalData;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.damage.api.Hit;
import com.wf.wflib.armor.api.ArmorOutcome;
import net.minecraft.world.entity.LivingEntity;

/** No live player: no screen effects, hit reaction or active treatment; no engine, so no recompute (hp stays vanilla). */
final class PersistentBody extends LiveBody {

    PersistentBody(LivingEntity body) {
        super(body);
    }

    @Override
    public void die() {
        IMedicalData data = data();
        data.getProfile().enterDeadState(false);
        data.bumpRevision();
    }

    @Override
    public void cancelTreatment(String reason) {
    }

    @Override
    public void react(Hit hit, LimbType primary, ArmorOutcome armor, float through) {
    }

    @Override
    public void resync() {
        data().bumpRevision();
    }
}
