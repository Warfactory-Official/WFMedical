package com.wf.wfmedical.damage.gametest;

import com.wf.ahf.part.HitboxPart;
import com.wf.wfmedical.WFMedical;
import com.wf.wfmedical.body.MedicalEngine;
import com.wf.wfmedical.body.gametest.TestBodies;
import com.wf.wfmedical.damage.HitReactions;
import com.wf.wfmedical.damage.Stagger;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import com.wf.wflib.platform.ids.Ids;

/** xray-monolith stagger: a rifle round to the head staggers (slowed, then recovers); a graze to a limb does not. */
@GameTestHolder(WFMedical.MOD_ID)
@PrefixGameTestTemplate(false)
public class HitReactionGameTest {

    private static final String TEMPLATE = "empty";
    private static final float RIFLE = 10.0F;

    private static DamageSource shot(GameTestHelper helper, TestBodies.Victim v, HitboxPart part) {
        Vec3 feet = v.position();
        return WfLibRounds.strike(helper.getLevel(), "SMALL_ARMS", feet.add(0.0, 1.0, 2.0),
                feet.add(0.0, 1.0, -2.0), List.of(part));
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public static void aHeadHitStaggersThenTheCasualtyRecovers(GameTestHelper helper) {
        TestBodies.Victim v = TestBodies.victim(helper);
        v.hurt(shot(helper, v, HitboxPart.HEAD), RIFLE);
        helper.assertTrue(HitReactions.isStaggered(v), "head hit did not stagger");
        helper.assertTrue(v.getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(
                Ids.of(WFMedical.MOD_ID, "stagger")), "no slow while staggered");
        helper.runAfterDelay(com.wf.wfmedical.damage.HitClips.staggerTicks(Stagger.Zone.HEAD, 0) + 6, () -> {
            helper.assertTrue(!HitReactions.isStaggered(v), "still staggered");
            HitReactions.tick(v);
            helper.assertTrue(!v.getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(
                    Ids.of(WFMedical.MOD_ID, "stagger")), "slow not removed");
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = TEMPLATE)
    public static void aSingleLimbHitDoesNotStagger(GameTestHelper helper) {
        TestBodies.Victim v = TestBodies.victim(helper);
        v.hurt(shot(helper, v, HitboxPart.RIGHT_ARM), RIFLE);
        helper.assertTrue(!HitReactions.isStaggered(v), "one arm hit staggered");
        helper.succeed();
    }

    @GameTest(templateNamespace = WFMedical.MOD_ID, template = "empty")
    public static void theVoidKillsAWoundedPlayer(GameTestHelper helper) {
        TestBodies.Victim v = TestBodies.victim(helper);
        Vec3 feet = v.position();
        v.hurt(WfLibRounds.strike(helper.getLevel(), "SMALL_ARMS", feet.add(0.0, 1.0, 2.0), feet.add(0.0, 1.0, -2.0),
                List.of(HitboxPart.RIGHT_ARM)), 5.0F);
        helper.assertTrue(v.isAlive(), "died of the arm wound");
        int hits = (int) Math.ceil(v.getHealth() / 4.0F);
        for (int i = 0; i < hits && v.isAlive(); i++) {
            v.invulnerableTime = 0;
            v.hurt(v.damageSources().fellOutOfWorld(), 4.0F);
            if (v.isAlive()) {
                MedicalEngine.resync(v, true);
            }
        }
        helper.assertTrue(!v.isAlive(), "health back at " + v.getHealth() + " after " + hits + " void hits");
        helper.succeed();
    }
}
