package com.wf.wfmedical.substance;

import com.wf.wfmedical.body.MedicalConfig;
import com.wf.wfmedical.body.MedicalEngine;
import com.wf.wfmedical.body.MedicalProfile;
import net.minecraft.server.level.ServerPlayer;

/** Test-setup drug state; each ends in {@code markDirty} + resync. Commands and gametests only. */
public final class SubstanceSetup {

    public enum DrugMode { SET, ADD, CLEAR }

    static final int OVERDOSE_TICKS = 200;

    private SubstanceSetup() {
    }

    public static void drug(ServerPlayer player, MedicalProfile profile, float load, DrugMode mode) {
        drug(profile, load, mode, player.level().getGameTime(), MedicalConfig.overdoseLethalThreshold());
        profile.markDirty();
        MedicalEngine.resync(player);
    }

    /** CLEAR also drops every unconscious cause; SET/ADD at {@code lethal > 0 && load >= lethal} => timed overdose. */
    static void drug(MedicalProfile profile, float load, DrugMode mode, long now, double lethal) {
        profile.setDrugLoad(switch (mode) {
            case SET -> load;
            case ADD -> profile.getDrugLoad() + load;
            case CLEAR -> 0.0F;
        });
        if (mode == DrugMode.CLEAR) {
            profile.setOverdoseUnconscious(false);
            profile.setOverdoseUntilTick(0L);
            profile.setBlackoutGraceUntil(0L);
            profile.setUnconsciousLatched(false);
        } else if (lethal > 0.0D && profile.getDrugLoad() >= lethal) {
            profile.setOverdoseUntilTick(now + OVERDOSE_TICKS);
            profile.setOverdoseUnconscious(true);
        }
    }

    /** Real injection path, then resync. */
    public static boolean inject(ServerPlayer player, Substance substance) {
        boolean injected = SubstanceService.inject(player, substance);
        MedicalEngine.resync(player);
        return injected;
    }
}
