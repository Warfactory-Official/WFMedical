package com.wf.wfmedical.body.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wf.wfmedical.body.MedicalProfile;
import com.wf.wfmedical.body.api.Eligibility.Tick;
import com.wf.wfmedical.support.TestConfig;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class EligibilityTest {

    @BeforeAll
    static void config() {
        TestConfig.load();
    }

    @Test
    void exemptNeedsModeAndConfig() {
        assertTrue(Eligibility.exempt(true, false, true));
        assertTrue(Eligibility.exempt(false, true, true));
        assertFalse(Eligibility.exempt(true, true, false));
        assertFalse(Eligibility.exempt(false, false, true));
    }

    @Test
    void hitRequiresEveryCondition() {
        assertTrue(Eligibility.hit(false, false, true, 1.0F));
        assertFalse(Eligibility.hit(true, false, true, 1.0F));
        assertFalse(Eligibility.hit(false, true, true, 1.0F));
        assertFalse(Eligibility.hit(false, false, false, 1.0F));
        assertFalse(Eligibility.hit(false, false, true, 0.0F));
    }

    @Test
    void tickOrder() {
        assertEquals(Tick.SKIP, Eligibility.tick(false, true, true, true));
        assertEquals(Tick.IMMUNE, Eligibility.tick(true, true, false, false));
        assertEquals(Tick.SKIP, Eligibility.tick(true, false, false, true));
        assertEquals(Tick.SKIP, Eligibility.tick(true, false, true, false));
        assertEquals(Tick.RUN, Eligibility.tick(true, false, true, true));
    }

    @Test
    void stressExemptsCreativeOnly() {
        assertTrue(Eligibility.stress(true, false, true, true));
        assertFalse(Eligibility.stress(false, false, true, true));
        assertFalse(Eligibility.stress(true, true, true, true));
        assertTrue(Eligibility.stress(true, true, false, true));
        assertFalse(Eligibility.stress(true, false, true, false));
    }

    @Test
    void freshProfileIsIdle() {
        MedicalProfile profile = new MedicalProfile();
        profile.recompute(com.wf.wfmedical.body.MedicalConfig.toPhysiologyParams());
        assertFalse(Eligibility.active(profile));
        profile.setPainSuppression(0.5F);
        assertTrue(Eligibility.active(profile));
    }
}
