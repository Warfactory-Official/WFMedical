package com.wf.wfmedical.treatment.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.ahf.client.body.AhfBody;
import com.wf.ahf.client.body.BodyRenderer;
import com.wf.ahf.client.body.FirstPersonBody;
import com.wf.ahf.rig.ArmSolver;
import com.wf.gemrender.direct.DirectPass;
import com.wf.wfmedical.treatment.MedicalPoses;
import com.wf.wfmedical.treatment.TreatmentReach;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Drawn third-person treating arms ({@link TreatmentReach}) and the item in them; render thread. */
public final class TreatmentBody extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {

    private static final TreatmentReach REACH = new TreatmentReach();
    private static final ArmSolver IK = new ArmSolver();
    private static final PoseStack STACK = new PoseStack();
    private static final Matrix4f WAIST = new Matrix4f(), UNBEND = new Matrix4f(), INVERSE = new Matrix4f();
    private static final Matrix4f UPPER = new Matrix4f(), LOWER = new Matrix4f(), ITEM = new Matrix4f(), HELD = new Matrix4f();
    private static final Vector3f DOWN = new Vector3f(), POLE = new Vector3f(), TARGET = new Vector3f();
    private static final Vector3f X = new Vector3f(), Z = new Vector3f();
    private static final Matrix4f[] UPPER_ARM = {new Matrix4f(), new Matrix4f()};
    private static Player solved;
    private static int solvedArms;

    public TreatmentBody(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    /** Before the model draw; true => {@link AhfBody#clear} after it. */
    public static boolean solve(LivingEntity e, EntityModel<?> drawn, Matrix4fc entityPose, float pt) {
        solved = null;
        MedicalPoses.Active a = MedicalPoses.of(e);
        if (a == null || !(drawn instanceof PlayerModel<?> model) || FirstPersonBody.drawing(e)) {
            return false;
        }
        Player player = (Player) e;
        entityPose.invertAffine(INVERSE);
        Vector3f patient = null;
        if (!a.self()) {
            Vec3 at = TourniquetLayer.pass() == DirectPass.GUI ? null
                    : TreatmentReach.patientPoint(e.level(), a, pt);
            if (at == null) {
                return false;
            }
            patient = INVERSE.transformPosition(
                    at.subtract(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()).toVector3f());
        }
        boolean slim = ((BodyRenderer.SlimArms) model).ahf$slim();
        STACK.setIdentity();
        BodyRenderer.handPre(model, slim, STACK);
        WAIST.set(STACK.last().pose()).invertAffine(UNBEND);
        int mask = REACH.solve(a, MedicalPoses.rightHanded(player),
                e.level().getGameTime() - a.start() + pt, WAIST, patient);
        Vec3 hang = Vec3.directionFromRotation(e.getViewXRot(pt) + 90.0F, e.getViewYRot(pt));
        INVERSE.transformDirection(DOWN.set((float) hang.x, (float) hang.y, (float) hang.z));
        for (HumanoidArm side : HumanoidArm.values()) {
            if ((mask & 1 << side.ordinal()) != 0) {
                arm(model, side, slim);
            }
        }
        solved = player;
        solvedArms = mask;
        return true;
    }

    private static void arm(PlayerModel<?> model, HumanoidArm side, boolean slim) {
        boolean left = side == HumanoidArm.LEFT;
        ModelPart part = left ? model.leftArm : model.rightArm;
        ArmSolver.Landmarks lm = ArmSolver.Landmarks.vanilla(left, slim);
        UNBEND.transformPosition(left ? REACH.left : REACH.right, TARGET);
        IK.solve(part.x, part.y, part.z, lm, TARGET, ArmSolver.hangPole(DOWN, left, UNBEND, POLE), UPPER, LOWER);
        UPPER.mulLocal(WAIST);
        LOWER.mulLocal(WAIST);
        if (side == REACH.holder) {
            boolean palm = REACH.up.y == -1.0F;
            LOWER.transformPosition(TARGET.set(0.0F, (lm.wristY() - lm.elbowY() + (palm ? 1.0F : 2.0F)) / 16.0F, 0.0F))
                    .fma(palm ? 0.14F : 0.0F, REACH.up);
            X.set(1.0F, 0.0F, 0.0F).fma(-REACH.up.x, REACH.up).normalize();
            X.cross(REACH.up, Z);
            ITEM.set(X.x, X.y, X.z, 0, REACH.up.x, REACH.up.y, REACH.up.z, 0, Z.x, Z.y, Z.z, 0,
                    TARGET.x, TARGET.y, TARGET.z, 1);
        }
        ArmSolver.partFrames(lm, UPPER, LOWER, UPPER, LOWER);
        AhfBody.overrideArm(side, UPPER, LOWER);
        UPPER_ARM[side.ordinal()].set(UPPER);
    }

    /** Solved upper arm of {@code e} this draw, part frame; null => not solved. */
    @Nullable
    static Matrix4fc upperArm(LivingEntity e, HumanoidArm side) {
        return solved == e && (solvedArms & 1 << side.ordinal()) != 0 ? UPPER_ARM[side.ordinal()] : null;
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffer, int light, AbstractClientPlayer player,
                       float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw,
                       float headPitch) {
        MedicalPoses.Active a = solved == player ? MedicalPoses.of(player) : null;
        if (a == null || a.kind() == MedicalPoses.Kind.COMPRESS) {
            return;
        }
        MedicalItemRenderer.held(player.getMainHandItem(), pose.last().pose().mul(ITEM, HELD), light,
                TourniquetLayer.pass());
    }
}
