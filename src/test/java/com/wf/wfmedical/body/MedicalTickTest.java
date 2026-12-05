package com.wf.wfmedical.body;

import com.wf.wfmedical.body.attachment.MedicalData;
import com.wf.wfmedical.support.Fixtures;
import com.wf.wfmedical.support.TestConfig;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whole Medical tick through its {@link MedicalTick.Result}; no entity, level or network. */
class MedicalTickTest {

    private static final int INTERVAL = 10;
    private static final float FULL_HEALTH = 20.0F;
    private static final PhysiologyParams PARAMS = Fixtures.params();

    private MedicalData data;
    private MedicalProfile profile;
    private final AtomicInteger rolls = new AtomicInteger();

    @BeforeAll
    static void config() {
        TestConfig.load();
    }

    @BeforeEach
    void setUp() {
        data = new MedicalData();
        data.setProfile(Fixtures.profile());
        profile = data.getProfile();
        profile.recompute(PARAMS);
        data.markSynced();
    }

    private MedicalTick.Result run(float health, float roll) {
        return MedicalTick.run(data, PARAMS, new MedicalTick.Input(1000L, INTERVAL, 15, 1.0F, health, () -> {
            rolls.incrementAndGet();
            return roll;
        }));
    }

    private MedicalTick.Result run() {
        return run(FULL_HEALTH, 0.0F);
    }

    @Test
    void idleProfileNeitherBumpsNorSyncsNorDraws() {
        int revision = data.getRevision();
        MedicalTick.Result r = run();
        assertFalse(r.wasDirty());
        assertFalse(r.sync());
        assertEquals(revision, data.getRevision());
        assertTrue(r.effects().isEmpty());
        assertTrue(r.kills().isEmpty());
        assertNull(r.downedBroadcast());
        assertEquals(0, rolls.get());
    }

    @Test
    void dirtyAtEntryBumpsRevisionOnceAndRequestsSync() {
        profile.markDirty();
        int revision = data.getRevision();
        MedicalTick.Result r = run();
        assertTrue(r.wasDirty());
        assertEquals(revision + 1, data.getRevision());
        assertTrue(r.sync());
        assertFalse(profile.isDirty(), "settle recomputes");
        data.markSynced();
        assertFalse(run().sync());
    }

    @Test
    void dirtyRaisedBySettleIsNotCountedAndWaitsForTheNextTick() {
        profile.setPainKoSince(5L);
        int revision = data.getRevision();
        MedicalTick.Result r = run();
        assertFalse(r.wasDirty());
        assertEquals(revision, data.getRevision());
        assertFalse(r.sync());
        assertTrue(profile.isDirty(), "adrenaline reset marked it during settle");
        MedicalTick.Result next = run();
        assertTrue(next.wasDirty());
        assertEquals(revision + 1, data.getRevision());
        assertTrue(next.sync());
    }

    @Test
    void unsyncedRevisionSyncsEvenWhenClean() {
        data.bumpRevision();
        MedicalTick.Result r = run();
        assertFalse(r.wasDirty());
        assertTrue(r.sync());
    }

    @Test
    void downedBroadcastFiresOncePerChangeAndRecordsIt() {
        profile.setForcedState(HealthState.UNCONSCIOUS);
        profile.setUnconsciousLatched(true);
        profile.markDirty();
        assertEquals(Boolean.TRUE, run(FULL_HEALTH, 1.0F).downedBroadcast());
        assertTrue(profile.isLastBroadcastDowned());
        assertNull(run(FULL_HEALTH, 1.0F).downedBroadcast());
        profile.setForcedState(null);
        profile.setUnconsciousLatched(false);
        profile.markDirty();
        assertEquals(Boolean.FALSE, run(FULL_HEALTH, 1.0F).downedBroadcast());
        assertFalse(profile.isLastBroadcastDowned());
    }

    @Test
    void bloodGoneQueuesOneBleedOutKillAndLeavesTheProfileDead() {
        profile.setBloodMl(0.0D);
        profile.markDirty();
        MedicalTick.Result r = run();
        assertEquals(HealthState.DEAD, r.after());
        assertEquals(List.of(MedicalTick.Kill.BLEEDING_OUT), r.kills());
        assertEquals(HealthState.DEAD, profile.getForcedState());
        assertTrue(r.wasDirty(), "kill state dirtied the profile before settle read it");
    }

    @Test
    void noBleedOutKillOnAnAlreadyDeadBody() {
        profile.setBloodMl(0.0D);
        profile.markDirty();
        assertTrue(run(0.0F, 0.0F).kills().isEmpty());
    }

    @Test
    void severeOverdoseDrainsHealthAsAnOrderedEffect() {
        severeOverdose();
        float drain = (float) (MedicalConfig.overdoseLethalDrainPerTick() * INTERVAL);
        MedicalTick.Result r = run(FULL_HEALTH, 0.0F);
        assertEquals(List.of(new MedicalTick.SetHealth(FULL_HEALTH - drain)), r.effects());
        assertTrue(r.kills().isEmpty());
    }

    @Test
    void severeOverdoseOnTheLastHealthKillsOnceAndSuppressesBleedOut() {
        severeOverdose();
        profile.setBloodMl(0.0D);
        MedicalTick.Result r = run(1.0F, 0.0F);
        assertEquals(List.of(MedicalTick.Kill.OVERDOSE), r.kills());
        assertTrue(r.effects().stream().noneMatch(e -> e instanceof MedicalTick.SetHealth));
        assertEquals(HealthState.DEAD, r.after());
    }

    @Test
    void blackoutGraceRequestsNauseaThenSlowness() {
        profile.setBlackoutGraceUntil(5000L);
        profile.markDirty();
        MedicalTick.Result r = run();
        assertEquals(List.of(new MedicalTick.Potion(MedicalTick.PotionKind.NAUSEA, 80, 0),
                new MedicalTick.Potion(MedicalTick.PotionKind.SLOWNESS, 30, 1)), r.effects());
    }

    @Test
    void graceEndingThisTickDownsTheBodyAndLatchesBeforeSettle() {
        profile.setBlackoutGraceUntil(1000L);
        profile.markDirty();
        MedicalTick.Result r = run();
        assertTrue(r.effects().isEmpty());
        assertTrue(profile.isOverdoseUnconscious());
        assertTrue(profile.isUnconsciousLatched());
        assertEquals(Boolean.TRUE, r.downedBroadcast());
    }

    @Test
    void reviveGraceExpiresThroughTheTick() {
        profile.setReviveGraceUntilTick(900L);
        assertTrue(profile.isReviveGraceActive());
        MedicalTick.Result r = run();
        assertEquals(0L, profile.getReviveGraceUntilTick());
        assertTrue(r.wasDirty(), "expiry dirtied the profile before settle read it");
    }

    @Test
    void wakeRollIsDrawnOnceForALatchedUnconsciousBodyAndWakesOnALowRoll() {
        profile.setForcedState(HealthState.UNCONSCIOUS);
        profile.setUnconsciousLatched(true);
        profile.markDirty();
        profile.recompute(PARAMS);
        assertEquals(HealthState.UNCONSCIOUS, profile.cached().state());
        MedicalTick.Result r = run(FULL_HEALTH, 0.0F);
        assertEquals(1, rolls.get());
        assertFalse(profile.isUnconsciousLatched());
        assertTrue(r.wasDirty(), "wake dirtied the profile before settle read it");
    }

    @Test
    void aHighRollLeavesTheBodyLatched() {
        profile.setForcedState(HealthState.UNCONSCIOUS);
        profile.setUnconsciousLatched(true);
        profile.markDirty();
        profile.recompute(PARAMS);
        run(FULL_HEALTH, 1.0F);
        assertEquals(1, rolls.get());
        assertTrue(profile.isUnconsciousLatched());
    }

    private void severeOverdose() {
        profile.setDrugLoad((float) MedicalConfig.overdoseLethalThreshold() + 0.5F);
        profile.setOverdoseUnconscious(true);
        profile.markDirty();
    }
}
