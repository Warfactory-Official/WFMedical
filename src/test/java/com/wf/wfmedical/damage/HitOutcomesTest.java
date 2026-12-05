package com.wf.wfmedical.damage;

import com.wf.wfmedical.body.HealthState;
import com.wf.wfmedical.body.MedicalConfig;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.damage.api.DamageCategory;
import com.wf.wfmedical.damage.api.HitOutcome;
import com.wf.wfmedical.damage.api.HitOutcomes;
import com.wf.wfmedical.support.FakeHitBody;
import com.wf.wfmedical.support.TestConfig;
import com.wf.wflib.armor.api.ArmorOutcome;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HitOutcomesTest {

    @BeforeAll
    static void load() {
        TestConfig.load();
    }

    private static FakeHitBody limbHit(LimbType limb, float through) {
        FakeHitBody body = new FakeHitBody(1);
        body.limbs = new LimbType[]{limb};
        body.through = through;
        return body;
    }

    @Test
    void lightHitWoundsAndResyncsOnce() {
        FakeHitBody body = limbHit(LimbType.LEFT_ARM, 2.0F);
        HitOutcome out = HitOutcomes.apply(body, body.ballistic());
        assertTrue(out.taken() && out.wounded() && !out.dead());
        assertEquals(ArmorOutcome.THROUGH, out.armor());
        assertFalse(body.profile.limb(LimbType.LEFT_ARM).getTraumas().isEmpty());
        assertEquals(java.util.List.of("react:LEFT_ARM", "resync"), body.calls);
        assertEquals(0.0F, out.residualDamage(10.0F, 20.0F));
    }

    @Test
    void residualVanillaDamage() {
        assertEquals(0.75F, new HitOutcome(true, false, true, ArmorOutcome.STOPPED).residualDamage(5.0F, 20.0F));
        assertEquals(1.0F, new HitOutcome(true, false, true, ArmorOutcome.STOPPED).residualDamage(100.0F, 20.0F));
        assertEquals(0.0F, new HitOutcome(true, false, true, ArmorOutcome.REDUCED).residualDamage(5.0F, 20.0F));
        assertEquals(5.0F, new HitOutcome(true, false, false, ArmorOutcome.THROUGH).residualDamage(5.0F, 20.0F));
    }

    @Test
    void lethalThroughEnergyKillsAndSkipsReactionAndResync() {
        FakeHitBody body = limbHit(LimbType.TORSO, 1000.0F);
        body.health = 7.0F;
        HitOutcome out = HitOutcomes.apply(body, body.hit(DamageCategory.EXPLOSION, true, null));
        assertTrue(out.dead() && !out.wounded());
        assertEquals(HealthState.DEAD, body.profile.getState());
        assertEquals(java.util.List.of("die"), body.calls);
        assertEquals(8.0F, out.residualDamage(1.0F, 7.0F));
    }

    @Test
    void stoppedArmourNeverInstakills() {
        FakeHitBody body = limbHit(LimbType.TORSO, 1000.0F);
        body.outcome = ArmorOutcome.STOPPED;
        assertFalse(HitOutcomes.apply(body, body.ballistic()).dead());
    }

    @Test
    void attackingPlayerRecorded() {
        FakeHitBody body = limbHit(LimbType.LEFT_LEG, 2.0F);
        UUID attacker = UUID.randomUUID();
        HitOutcomes.apply(body, body.hit(DamageCategory.BALLISTIC, true, attacker));
        assertEquals(attacker, body.profile.getLastDamagingPlayer());
    }

    @Test
    void noAttackerLeavesRecordUntouched() {
        FakeHitBody body = limbHit(LimbType.LEFT_LEG, 2.0F);
        HitOutcomes.apply(body, body.hit(DamageCategory.FALL, false, null));
        assertNull(body.profile.getLastDamagingPlayer());
    }

    @Test
    void activeTreatmentCancelledByAHit() {
        FakeHitBody body = limbHit(LimbType.LEFT_ARM, 2.0F);
        body.profile.setActiveTreatment(null, LimbType.TORSO, "x", 100, 0L, 0, 0);
        HitOutcomes.apply(body, body.ballistic());
        assertTrue(body.calls.contains("cancel:damaged"));
        assertFalse(body.profile.hasActiveTreatment());
    }

    @Test
    void environmentalDamageDoesNotReact() {
        FakeHitBody body = limbHit(LimbType.TORSO, 1.0F);
        HitOutcomes.apply(body, body.hit(DamageCategory.FIRE, false, null));
        assertFalse(body.calls.stream().anyMatch(c -> c.startsWith("react")));
    }

    private static FakeHitBody downed() {
        FakeHitBody body = limbHit(LimbType.LEFT_ARM, 3.0F);
        body.profile.setUnconsciousLatched(true);
        body.profile.recompute(MedicalConfig.toPhysiologyParams());
        assertTrue(body.profile.isDowned());
        return body;
    }

    @Test
    void downedBodyNeverReacts() {
        FakeHitBody body = downed();
        HitOutcomes.apply(body, body.ballistic());
        assertFalse(body.calls.stream().anyMatch(c -> c.startsWith("react")));
    }

    @Test
    void attackersFinishDownedBodyEventually() {
        FakeHitBody body = downed();
        boolean dead = false;
        for (int i = 0; i < 200 && !dead; i++) {
            dead = HitOutcomes.apply(body, body.ballistic()).dead();
        }
        assertTrue(dead);
    }

    @Test
    void environmentNeverFinishesDownedBody() {
        FakeHitBody body = downed();
        for (int i = 0; i < 200; i++) {
            assertFalse(HitOutcomes.apply(body, body.hit(DamageCategory.FALL, false, null)).dead());
        }
    }

    @Test
    void balanceLogOnlyWhenEnabled() {
        FakeHitBody body = limbHit(LimbType.LEFT_ARM, 2.0F);
        HitOutcomes.apply(body, body.ballistic());
        assertFalse(body.calls.contains("log"));
    }
}
