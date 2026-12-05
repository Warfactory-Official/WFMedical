package com.wf.wfmedical.body;

import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.trauma.Trauma;
import com.wf.wfmedical.body.trauma.TraumaTypes;
import com.wf.wfmedical.support.Fixtures;
import com.wf.wfmedical.support.TestConfig;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MedicalSetupTest {

    private MedicalProfile profile;

    @BeforeAll
    static void config() {
        TestConfig.load();
    }

    @BeforeEach
    void setUp() {
        profile = Fixtures.profile();
    }

    @Test
    void stateUnconsciousForcesAndStartsBleedoutClock() {
        MedicalSetup.state(profile, HealthState.UNCONSCIOUS, 500L);
        assertEquals(HealthState.UNCONSCIOUS, profile.getState());
        assertEquals(HealthState.UNCONSCIOUS, profile.getForcedState());
        assertEquals(500L, profile.getBleedoutSinceTick());
    }

    @Test
    void stateHealthyClearsForcedAndCauses() {
        profile.setOverdoseUnconscious(true);
        profile.setOverdoseUntilTick(9L);
        MedicalSetup.state(profile, HealthState.UNCONSCIOUS, 5L);
        MedicalSetup.state(profile, HealthState.HEALTHY, 6L);
        assertNull(profile.getForcedState());
        assertEquals(-1L, profile.getBleedoutSinceTick());
        assertFalse(profile.isOverdoseUnconscious());
        assertEquals(0L, profile.getOverdoseUntilTick());
    }

    @Test
    void stateCriticalKeepsCausesAndForces() {
        profile.setOverdoseUnconscious(true);
        MedicalSetup.state(profile, HealthState.CRITICAL, 7L);
        assertEquals(HealthState.CRITICAL, profile.getForcedState());
        assertEquals(-1L, profile.getBleedoutSinceTick());
        assertTrue(profile.isOverdoseUnconscious());
    }

    @Test
    void clearMajorTraumaKeepsMinor() {
        TraumaTypes.Table registry = Fixtures.registry();
        var major = registry.all().stream().filter(t -> !new Trauma(t, LimbType.TORSO, 1.0F, 0L).isMinor())
                .findFirst().orElseThrow();
        var minor = registry.all().stream().filter(t -> new Trauma(t, LimbType.TORSO, 1.0F, 0L).isMinor())
                .findFirst().orElseThrow();
        profile.limb(LimbType.TORSO).getTraumas().add(new Trauma(major, LimbType.TORSO, 1.0F, 0L));
        profile.limb(LimbType.TORSO).getTraumas().add(new Trauma(minor, LimbType.TORSO, 1.0F, 0L));
        MedicalSetup.clearMajorTrauma(profile);
        var left = profile.limb(LimbType.TORSO).getTraumas();
        assertEquals(1, left.size());
        assertTrue(left.get(0).isMinor());
    }

    @Test
    void clearAllTraumaWipesEveryLimb() {
        var type = Fixtures.registry().all().iterator().next();
        profile.limb(LimbType.HEAD).getTraumas().add(new Trauma(type, LimbType.HEAD, 1.0F, 0L));
        profile.limb(LimbType.HEAD).setMinorDamage(2.0F);
        MedicalSetup.clearAllTrauma(profile);
        assertTrue(profile.limb(LimbType.HEAD).getTraumas().isEmpty());
        assertEquals(0.0F, profile.limb(LimbType.HEAD).getMinorDamage());
    }
}
