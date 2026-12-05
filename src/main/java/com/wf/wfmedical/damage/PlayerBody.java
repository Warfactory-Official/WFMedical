package com.wf.wfmedical.damage;

import com.wf.wfmedical.body.BodyEvents;
import com.wf.wfmedical.body.BodyHooks;
import com.wf.wfmedical.body.MedicalEngine;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.damage.api.Hit;
import com.wf.wflib.armor.api.ArmorOutcome;
import net.minecraft.server.level.ServerPlayer;

final class PlayerBody extends LiveBody {

    private final ServerPlayer player;

    PlayerBody(ServerPlayer player) {
        super(player);
        this.player = player;
    }

    @Override
    public void die() {
        BodyEvents.markDead(player, data(), data().getProfile());
    }

    @Override
    public void cancelTreatment(String reason) {
        BodyHooks.ACTIVE_TREATMENT.get().cancel(player, reason);
    }

    @Override
    public void react(Hit hit, LimbType primary, ArmorOutcome armor, float through) {
        HitReactions.onHit(player, hit.source(), primary, armor, through, hit.amount());
    }

    @Override
    public void resync() {
        MedicalEngine.resync(player, true);
    }
}
