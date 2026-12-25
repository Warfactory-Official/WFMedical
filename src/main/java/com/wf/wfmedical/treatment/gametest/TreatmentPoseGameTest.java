package com.wf.wfmedical.treatment.gametest;

import com.wf.ahf.hook.AhfHooks;
import com.wf.ahf.rig.HumanoidRig;
import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.body.MedicalProfile;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.trauma.TreatmentAction;
import com.wf.wfmedical.treatment.MedicalPoses;
import com.wf.wfmedical.treatment.TreatmentContent;
import com.wf.wfmedical.treatment.MedicalActionService;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import com.wf.wfmedical.body.gametest.TestBodies;
import com.wf.wfmedical.substance.SubstanceContent;

/** {@link MedicalPoses}: a running treatment poses the server rig from its set; done => vanilla again. */
@GameTestHolder(WFMedical.MOD_ID)
@PrefixGameTestTemplate(false)
public class TreatmentPoseGameTest {

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = "empty")
    public void bandagingPosesTheRig(GameTestHelper helper) {
        TestBodies.Victim actor = TestBodies.spawn(helper, TestBodies.victim(helper));
        actor.getInventory().selected = 0;
        actor.getInventory().setItem(0, new ItemStack(TreatmentContent.BANDAGE.get(), 2));
        Vec3 idle = HumanoidRig.compute(actor).rightForearm.center();
        if (!MedicalActionService.start(actor, BuiltInRegistries.ITEM.getKey(TreatmentContent.BANDAGE.get()),
                LimbType.LEFT_ARM, -1)) {
            helper.fail("bandage treatment refused");
            return;
        }
        helper.assertTrue(MedicalPoses.STAND.equals(AhfHooks.poseSet(actor)), "set " + AhfHooks.poseSet(actor));
        MedicalProfile p = TestBodies.profileOf(helper, actor);
        Vec3 treating = HumanoidRig.compute(actor, p.getActiveStartGameTime() + p.getActiveTotalTicks() / 2)
                .rightForearm.center();
        helper.assertTrue(treating.distanceTo(idle) > 0.1, "right forearm " + treating + " still at " + idle);
        MedicalActionService.tick(actor, p, p.getActiveStartGameTime() + p.getActiveTotalTicks());
        helper.assertTrue(AhfHooks.poseSet(actor) == null, "set after the treatment " + AhfHooks.poseSet(actor));
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = "empty")
    public void handsGoToTheTreatedLimb(GameTestHelper helper) {
        double head = handHeight(helper, LimbType.HEAD);
        double arm = handHeight(helper, LimbType.LEFT_ARM);
        double leg = handHeight(helper, LimbType.LEFT_LEG);
        helper.assertTrue(head > arm + 0.3 && arm > leg + 0.1, "head " + head + " arm " + arm + " leg " + leg);
        helper.succeed();
    }

    private static double handHeight(GameTestHelper helper, LimbType limb) {
        TestBodies.Victim actor = TestBodies.spawn(helper, TestBodies.victim(helper));
        MedicalPoses.server(actor, new MedicalPoses.Active(MedicalPoses.Kind.DAB, limb, -1, false, 40, 0));
        double y = HumanoidRig.compute(actor, 20L).rightForearm.center().y;
        MedicalPoses.server(actor, null);
        return y;
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = "empty")
    public void everyItemHasItsMotion(GameTestHelper helper) {
        helper.assertTrue(kind(SubstanceContent.MORPHINE_SYRINGE.get()) == MedicalPoses.Kind.INJECT, "syringe");
        helper.assertTrue(kind(TreatmentContent.MEDKIT.get()) == MedicalPoses.Kind.KIT, "medkit");
        helper.assertTrue(kind(TreatmentContent.SPLINT.get()) == MedicalPoses.Kind.PRESS, "splint");
        helper.assertTrue(kind(TreatmentContent.PAINKILLERS.get()) == MedicalPoses.Kind.SWALLOW, "painkillers");
        helper.assertTrue(MedicalPoses.kind(TreatmentAction.RESUSCITATE, "") == MedicalPoses.Kind.COMPRESS, "resuscitate");
        helper.succeed();
    }

    private static MedicalPoses.Kind kind(Item item) {
        return MedicalPoses.kind(TreatmentAction.HEAL_TRAUMA, BuiltInRegistries.ITEM.getKey(item).toString());
    }
}
