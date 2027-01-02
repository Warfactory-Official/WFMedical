package com.wf.wfmedical.treatment.gametest;

import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.body.attachment.MedicalAttachments;
import com.wf.wfmedical.body.MedicalConfig;
import com.wf.wfmedical.body.MedicalProfile;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.trauma.Trauma;
import com.wf.wfmedical.body.trauma.TraumaTypes;
import com.wf.wfmedical.body.trauma.TraumaType;
import com.wf.wfmedical.body.trauma.TreatmentAction;
import com.wf.wfmedical.treatment.TreatmentContent;
import com.wf.wfmedical.treatment.MedicalActionService;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import com.wf.wfmedical.body.gametest.TestBodies;
import com.wf.wfmedical.substance.SubstanceContent;
import net.minecraft.world.item.Items;

/**
 * The item-use flow: holding a bandage and using it, from the network packet down to the wound.
 *
 * <p>{@code TreatmentServiceTest} covers the rules -- which wound an item picks and what it does. This
 * covers the plumbing in front of them, which is where the failures are boring and total: an item that
 * is not in the hotbar, a treatment that never completes, an item consumed for a no-op, a lock that is
 * never released so the player can never treat anything again.
 */
@GameTestHolder(WFMedical.MOD_ID)
@PrefixGameTestTemplate(false)
public class MedicalActionServiceGameTest {

    private static final String TEMPLATE = "empty";

    private static ResourceLocation idOf(Item item) {
        return BuiltInRegistries.ITEM.getKey(item);
    }

    /** Give the actor {@code item} in the selected hotbar slot and return its registry id. */
    private static ResourceLocation hold(TestBodies.Victim actor, Item item) {
        actor.getInventory().selected = 0;
        actor.getInventory().setItem(0, new ItemStack(item, 2));
        return idOf(item);
    }

    private static Trauma wound(GameTestHelper helper, TestBodies.Victim v, LimbType limb, String id,
                                float severity) {
        TraumaType type = TraumaTypes.LIVE.get(id);
        if (type == null) {
            helper.fail("the active registry has no " + id);
            return null;
        }
        MedicalProfile p = TestBodies.profileOf(helper, v);
        Trauma t = new Trauma(type, limb, severity, 0L);
        p.addTrauma(limb, t);
        p.limb(limb).rebuildCache();
        return t;
    }

    /** Advance the treatment to completion by ticking it at a game time past its duration. */
    private static void complete(GameTestHelper helper, TestBodies.Victim actor) {
        MedicalProfile p = TestBodies.profileOf(helper, actor);
        long done = p.getActiveStartGameTime() + p.getActiveTotalTicks();
        MedicalActionService.tick(actor, p, done);
    }

    /** Drop the patient by bleeding them past the pass-out threshold, the way the engine would. */
    private static MedicalProfile downedPatient(GameTestHelper helper, TestBodies.Victim patient,
                                                double lossFraction) {
        MedicalProfile p = TestBodies.profileOf(helper, patient);
        p.setBloodMl(p.getMaxBloodMl() * (1.0D - lossFraction));
        p.markDirty();
        p.recompute(MedicalConfig.toPhysiologyParams());
        p.setUnconsciousLatched(true);
        p.recompute(MedicalConfig.toPhysiologyParams());
        return p;
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void resuscitationChannelsAndThenBringsAStabilisedCasualtyRound(GameTestHelper helper) {
        TestBodies.Victim patient = TestBodies.spawn(helper, TestBodies.victim(helper));
        TestBodies.Victim medic = TestBodies.spawn(helper, TestBodies.attacker(helper, patient, 1.0D));
        MedicalProfile patientProfile = downedPatient(helper, patient, 0.31D);
        MedicalProfile medicProfile = TestBodies.profileOf(helper, medic);

        if (!patientProfile.cached().unconscious()) {
            helper.fail("the patient was not down, so there is nothing to test");
            return;
        }
        if (!MedicalActionService.startResuscitation(medic, patient.getId())) {
            helper.fail("resuscitation was refused on a downed, reachable casualty");
            return;
        }
        if (medicProfile.getActiveAction() != TreatmentAction.RESUSCITATE) {
            helper.fail("wrong action recorded: " + medicProfile.getActiveAction());
        }

        // The roll can fail; that is the mechanic. Work at it the way a medic would.
        for (int attempt = 0; attempt < 40 && patientProfile.cached().unconscious(); attempt++) {
            complete(helper, medic);
            if (medicProfile.hasActiveTreatment()) {
                helper.fail("the resuscitation channel never cleared, locking the medic out");
                return;
            }
            patientProfile.recompute(MedicalConfig.toPhysiologyParams());
            if (!patientProfile.cached().unconscious()) {
                break;
            }
            MedicalActionService.startResuscitation(medic, patient.getId());
        }

        if (patientProfile.cached().unconscious()) {
            helper.fail("40 attempts on a stabilised casualty never once succeeded");
            return;
        }
        if (!patientProfile.isReviveGraceActive()) {
            helper.fail("no grace was set, so the patient folds again on the next recompute");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void resuscitationIsRefusedOnSomeoneWhoIsStillStanding(GameTestHelper helper) {
        TestBodies.Victim patient = TestBodies.spawn(helper, TestBodies.victim(helper));
        TestBodies.Victim medic = TestBodies.spawn(helper, TestBodies.attacker(helper, patient, 1.0D));

        if (MedicalActionService.startResuscitation(medic, patient.getId())) {
            helper.fail("a conscious player should not be a resuscitation target");
            return;
        }
        if (TestBodies.profileOf(helper, medic).hasActiveTreatment()) {
            helper.fail("a refused resuscitation still locked the medic into a channel");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void resuscitationNeedsNoItemAndConsumesNothing(GameTestHelper helper) {
        TestBodies.Victim patient = TestBodies.spawn(helper, TestBodies.victim(helper));
        TestBodies.Victim medic = TestBodies.spawn(helper, TestBodies.attacker(helper, patient, 1.0D));
        downedPatient(helper, patient, 0.31D);
        hold(medic, TreatmentContent.BANDAGE.get());

        if (!MedicalActionService.startResuscitation(medic, patient.getId())) {
            helper.fail("resuscitation was refused");
            return;
        }
        complete(helper, medic);

        if (medic.getInventory().getItem(0).getCount() != 2) {
            helper.fail("resuscitation ate an item it should never have touched: "
                    + medic.getInventory().getItem(0));
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void usingABandageOnYourselfLocksInATreatmentAndThenAppliesIt(GameTestHelper helper) {
        TestBodies.Victim v = TestBodies.victim(helper);
        MedicalProfile profile = TestBodies.profileOf(helper, v);
        Trauma cut = wound(helper, v, LimbType.LEFT_ARM, "laceration_large", 0.8F);
        if (cut == null) {
            return;
        }
        ResourceLocation id = hold(v, TreatmentContent.BANDAGE.get());

        if (!MedicalActionService.start(v, id, LimbType.LEFT_ARM, -1)) {
            helper.fail("the bandage was refused");
            return;
        }
        if (!profile.hasActiveTreatment()) {
            helper.fail("no treatment was locked in, so the progress bar would never appear");
        }
        if (profile.getActiveAction() != TreatmentAction.REDUCE_BLEEDING) {
            helper.fail("wrong action recorded: " + profile.getActiveAction());
        }
        if (profile.getActiveLimb() != LimbType.LEFT_ARM) {
            helper.fail("the limb choice was lost: " + profile.getActiveLimb());
        }

        complete(helper, v);

        if (profile.hasActiveTreatment()) {
            helper.fail("the treatment never finished, so the player is locked out of treating anything");
        }
        if (cut.getBleedFactor() != 0.0F) {
            helper.fail("the bandage completed without stopping the bleed");
        }
        if (v.getInventory().getItem(0).getCount() != 1) {
            helper.fail("the bandage was not consumed: " + v.getInventory().getItem(0));
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void aTreatmentDoesNotApplyBeforeItsDurationHasElapsed(GameTestHelper helper) {
        TestBodies.Victim v = TestBodies.victim(helper);
        MedicalProfile profile = TestBodies.profileOf(helper, v);
        Trauma cut = wound(helper, v, LimbType.TORSO, "laceration_large", 0.8F);
        if (cut == null) {
            return;
        }
        ResourceLocation id = hold(v, TreatmentContent.BANDAGE.get());
        MedicalActionService.start(v, id, LimbType.TORSO, -1);

        MedicalActionService.tick(v, profile, profile.getActiveStartGameTime() + 1L);

        if (!profile.hasActiveTreatment()) {
            helper.fail("the treatment completed after a single tick; the cast time means nothing");
        }
        if (cut.getBleedFactor() != 1.0F) {
            helper.fail("the wound was treated before the cast finished");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void onlyOneTreatmentCanBeInFlightAtATime(GameTestHelper helper) {
        TestBodies.Victim v = TestBodies.victim(helper);
        wound(helper, v, LimbType.TORSO, "laceration_large", 0.8F);
        ResourceLocation id = hold(v, TreatmentContent.BANDAGE.get());

        if (!MedicalActionService.start(v, id, LimbType.TORSO, -1)) {
            helper.fail("the first bandage was refused");
            return;
        }
        if (MedicalActionService.start(v, id, LimbType.TORSO, -1)) {
            helper.fail("a second treatment started on top of the first");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void cancellingReleasesTheLock(GameTestHelper helper) {
        TestBodies.Victim v = TestBodies.victim(helper);
        MedicalProfile profile = TestBodies.profileOf(helper, v);
        wound(helper, v, LimbType.TORSO, "laceration_large", 0.8F);
        ResourceLocation id = hold(v, TreatmentContent.BANDAGE.get());

        MedicalActionService.start(v, id, LimbType.TORSO, -1);
        MedicalActionService.cancel(v, "test");
        if (profile.hasActiveTreatment()) {
            helper.fail("cancel left the treatment active");
        }
        if (!MedicalActionService.start(v, id, LimbType.TORSO, -1)) {
            helper.fail("after a cancel the player could not start again -- they are locked out");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void swappingTheItemMidCastAbortsTheTreatment(GameTestHelper helper) {
        // The slot is recorded at the start; if the stack changes underneath, applying anyway would let a
        // player treat with an item they no longer have.
        TestBodies.Victim v = TestBodies.victim(helper);
        MedicalProfile profile = TestBodies.profileOf(helper, v);
        Trauma cut = wound(helper, v, LimbType.TORSO, "laceration_large", 0.8F);
        if (cut == null) {
            return;
        }
        ResourceLocation id = hold(v, TreatmentContent.BANDAGE.get());
        MedicalActionService.start(v, id, LimbType.TORSO, -1);

        v.getInventory().setItem(0, new ItemStack(Items.STONE));
        complete(helper, v);

        if (profile.hasActiveTreatment()) {
            helper.fail("the treatment was neither applied nor cancelled");
        }
        if (cut.getBleedFactor() != 1.0F) {
            helper.fail("the bandage was applied although it had been swapped away");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void anItemYouAreNotCarryingCannotBeUsed(GameTestHelper helper) {
        TestBodies.Victim v = TestBodies.victim(helper);
        wound(helper, v, LimbType.TORSO, "laceration_large", 0.8F);
        if (MedicalActionService.start(v, idOf(TreatmentContent.BANDAGE.get()), LimbType.TORSO, -1)) {
            helper.fail("a bandage was used out of an empty inventory");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void anOrdinaryItemIsNotATreatment(GameTestHelper helper) {
        TestBodies.Victim v = TestBodies.victim(helper);
        hold(v, Items.STONE);
        if (MedicalActionService.start(v, idOf(Items.STONE), null, -1)) {
            helper.fail("a stone block started a medical treatment");
        }
        if (MedicalActionService.start(v, null, null, -1)) {
            helper.fail("a null item id started a treatment");
        }
        if (MedicalActionService.start(null, idOf(TreatmentContent.BANDAGE.get()), null, -1)) {
            helper.fail("a null actor started a treatment");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void aTourniquetGoesOnWhenItsCastEnds(GameTestHelper helper) {
        TestBodies.Victim v = TestBodies.victim(helper);
        MedicalProfile profile = TestBodies.profileOf(helper, v);
        hold(v, TreatmentContent.TOURNIQUET.get());

        if (!MedicalActionService.start(v, idOf(TreatmentContent.TOURNIQUET.get()), LimbType.RIGHT_LEG, -1)) {
            helper.fail("the tourniquet was refused");
            return;
        }
        if (profile.limb(LimbType.RIGHT_LEG).hasTourniquet()) {
            helper.fail("the tourniquet went on before its cast ended");
        }
        complete(helper, v);
        if (!profile.limb(LimbType.RIGHT_LEG).hasTourniquet()) {
            helper.fail("the tourniquet did not go on");
        }
        if (profile.hasActiveTreatment()) {
            helper.fail("the cast never cleared");
        }
        if (v.getMainHandItem().getCount() != 1) {
            helper.fail("not exactly one tourniquet used up, left " + v.getMainHandItem().getCount());
        }
        if (MedicalActionService.start(v, idOf(TreatmentContent.TOURNIQUET.get()), LimbType.RIGHT_LEG, -1)) {
            helper.fail("a second tourniquet went on the same limb");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void aTourniquetCanBeCutOffAgain(GameTestHelper helper) {
        TestBodies.Victim v = TestBodies.victim(helper);
        MedicalProfile profile = TestBodies.profileOf(helper, v);
        profile.limb(LimbType.RIGHT_LEG).setTourniquet(true);

        if (!MedicalActionService.removeTourniquet(v, LimbType.RIGHT_LEG, -1)) {
            helper.fail("the tourniquet could not be removed");
        }
        if (profile.limb(LimbType.RIGHT_LEG).hasTourniquet()) {
            helper.fail("the tourniquet is still on");
        }
        if (MedicalActionService.removeTourniquet(v, LimbType.RIGHT_LEG, -1)) {
            helper.fail("removing a tourniquet that is not there reported success");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void aTreatmentThatChangesNothingDoesNotEatTheItem(GameTestHelper helper) {
        // A bandage used on an uninjured limb: the service still completes, but consuming the item for
        // nothing is the kind of quiet loss players notice and cannot explain.
        TestBodies.Victim v = TestBodies.victim(helper);
        ResourceLocation id = hold(v, TreatmentContent.BANDAGE.get());
        int before = v.getInventory().getItem(0).getCount();

        MedicalActionService.start(v, id, LimbType.TORSO, -1);
        complete(helper, v);

        if (v.getInventory().getItem(0).getCount() != before) {
            helper.fail("a no-op treatment consumed the item");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void aDownedPlayerCannotTreatAnyone(GameTestHelper helper) {
        TestBodies.Victim v = TestBodies.victim(helper);
        MedicalProfile profile = TestBodies.profileOf(helper, v);
        wound(helper, v, LimbType.TORSO, "laceration_large", 0.8F);
        hold(v, TreatmentContent.BANDAGE.get());

        profile.setOverdoseUnconscious(true);
        profile.recompute(MedicalConfig.toPhysiologyParams());

        if (MedicalActionService.start(v, idOf(TreatmentContent.BANDAGE.get()), LimbType.TORSO, -1)) {
            helper.fail("an unconscious player bandaged themselves");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void anInjectableRunsThroughTheSameCastAndDosesTheUser(GameTestHelper helper) {
        if (!MedicalConfig.enableInjectables()) {
            helper.succeed();
            return;
        }
        TestBodies.Victim v = TestBodies.victim(helper);
        MedicalProfile profile = TestBodies.profileOf(helper, v);
        ResourceLocation id = hold(v, SubstanceContent.MORPHINE_SYRINGE.get());

        if (!MedicalActionService.start(v, id, null, -1)) {
            helper.fail("the syringe was refused");
            return;
        }
        complete(helper, v);

        if (profile.getDrugLoad() <= 0.0F) {
            helper.fail("the syringe completed without dosing anyone");
        }
        if (v.getInventory().getItem(0).getCount() != 1) {
            helper.fail("the syringe was not consumed");
        }
        if (MedicalAttachments.get(v).getRevision() == 0) {
            helper.fail("nothing was marked for resync");
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void oneCombatStimulantCastLeavesASoberPlayerConsciousAndConsumesOneDose(GameTestHelper helper) {
        TestBodies.Victim v = TestBodies.victim(helper);
        MedicalProfile profile = TestBodies.profileOf(helper, v);
        var stim = com.wf.wfmedical.substance.Substances.get("wfmedical:combat_stimulant_i");
        if (stim == null || stim.doseLoad() >= stim.overdoseThreshold()) {
            helper.fail("the fixture needs a registered stimulant with a safe first-dose window");
            return;
        }
        ResourceLocation id = hold(v, com.wf.wfmedical.substance.SubstanceContent.COMBAT_STIMULANT_I.get());
        if (profile.getDrugLoad() != 0.0F || !MedicalActionService.start(v, id, null, -1)) {
            helper.fail("a sober player's first stimulant cast was not started");
            return;
        }
        complete(helper, v);
        // Later engine ticks after completion must not apply the same action again.
        for (int i = 0; i < 20; i++) {
            MedicalActionService.tick(v, profile, helper.getLevel().getGameTime() + 100 + i);
        }
        if (Math.abs(profile.getDrugLoad() - stim.doseLoad()) > 0.0001F
                || profile.getStimulant() <= 0.0F || profile.isDowned()
                || profile.getBlackoutGraceUntil() > 0L || profile.isAsphyxiating()) {
            helper.fail("one stimulant cast caused an overdose or failed to grant its buff: load="
                    + profile.getDrugLoad() + " state=" + profile.getState());
            return;
        }
        if (v.getInventory().getItem(0).getCount() != 1 || profile.hasActiveTreatment()) {
            helper.fail("a completed cast must consume exactly one syringe and stop");
            return;
        }
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public void resuscitationNeverClaimsToWakeSomeoneWithADestroyedTorso(GameTestHelper helper) {
        TestBodies.Victim patient = TestBodies.spawn(helper, TestBodies.victim(helper));
        TestBodies.Victim medic = TestBodies.spawn(helper, TestBodies.attacker(helper, patient, 1.0D));
        MedicalProfile p = TestBodies.profileOf(helper, patient);
        for (int i = 0; i < 6; i++) {
            Trauma t = wound(helper, patient, LimbType.TORSO, "laceration_large", 1.0F);
            t.setBleedFactor(0.0F);
        }
        p.markDirty();
        p.setUnconsciousLatched(true);
        p.recompute(MedicalConfig.toPhysiologyParams());
        helper.assertTrue(p.cached().unconscious(), "setup: not down");
        for (int i = 0; i < 20; i++) {
            MedicalActionService.startResuscitation(medic, patient.getId());
            complete(helper, medic);
            helper.assertTrue(p.cached().unconscious() && p.isUnconsciousLatched() && !p.isReviveGraceActive(),
                    "attempt " + i + " left the patient half awake");
        }
        helper.succeed();
    }
}
