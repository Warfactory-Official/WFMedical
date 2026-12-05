package com.wf.wfmedical.substance;

import com.wf.wfmedical.body.MedicalProfile;
import com.wf.wfmedical.substance.SubstanceSetup.DrugMode;
import com.wf.wfmedical.support.Fixtures;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SubstanceSetupTest {

    private final MedicalProfile profile = Fixtures.profile();

    @Test
    void setAndAddBelowLethalLeaveNoOverdose() {
        SubstanceSetup.drug(profile, 1.0F, DrugMode.SET, 100L, 5.0D);
        SubstanceSetup.drug(profile, 1.5F, DrugMode.ADD, 100L, 5.0D);
        assertEquals(2.5F, profile.getDrugLoad());
        assertFalse(profile.isOverdoseUnconscious());
    }

    @Test
    void reachingLethalStartsTimedOverdose() {
        SubstanceSetup.drug(profile, 5.0F, DrugMode.SET, 100L, 5.0D);
        assertTrue(profile.isOverdoseUnconscious());
        assertEquals(100L + SubstanceSetup.OVERDOSE_TICKS, profile.getOverdoseUntilTick());
    }

    @Test
    void lethalDisabledNeverOverdoses() {
        SubstanceSetup.drug(profile, 99.0F, DrugMode.SET, 100L, 0.0D);
        assertFalse(profile.isOverdoseUnconscious());
    }

    @Test
    void clearDropsLoadAndEveryCause() {
        SubstanceSetup.drug(profile, 9.0F, DrugMode.SET, 100L, 5.0D);
        profile.setBlackoutGraceUntil(7L);
        profile.setUnconsciousLatched(true);
        SubstanceSetup.drug(profile, 0.0F, DrugMode.CLEAR, 100L, 5.0D);
        assertEquals(0.0F, profile.getDrugLoad());
        assertFalse(profile.isOverdoseUnconscious());
        assertEquals(0L, profile.getOverdoseUntilTick());
        assertEquals(0L, profile.getBlackoutGraceUntil());
        assertFalse(profile.isUnconsciousLatched());
    }
}
