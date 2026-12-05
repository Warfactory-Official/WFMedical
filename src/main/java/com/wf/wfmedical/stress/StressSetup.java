package com.wf.wfmedical.stress;

import com.wf.wfmedical.body.MedicalEngine;
import com.wf.wfmedical.body.MedicalProfile;
import net.minecraft.server.level.ServerPlayer;

/** Test-setup stress/suppression values; each ends in {@code markDirty} + resync. Commands and gametests only. */
public final class StressSetup {

    private StressSetup() {
    }

    public static void suppression(ServerPlayer player, MedicalProfile profile, float value) {
        profile.setPainSuppression(value);
        profile.markDirty();
        MedicalEngine.resync(player);
    }

    public static void stress(ServerPlayer player, MedicalProfile profile, float value, boolean add) {
        if (add) {
            profile.addStress(value, player.level().getGameTime());
        } else {
            profile.setStress(value);
        }
        MedicalEngine.resync(player);
    }
}
