package com.wf.wfmedical.treatment;

import com.wf.ahf.rig.HumanoidRig;
import com.wf.ahf.rig.HumanoidRig.LocalRig;
import com.wf.ahf.stance.StancePose;
import com.wf.wfmedical.body.limb.LimbType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Math;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Wrists of a treating player, vanilla model space (blocks, +Y down, -Z forward, right arm at -X): one answer for the
 * rig and the drawn arms.
 */
public final class TreatmentReach {

    /** Ticks per stroke. */
    private static final float STROKE = 14.0F;
    /** 110 compressions / min. */
    private static final float COMPRESSION = 20.0F * 60.0F / 110.0F;
    private static final float EASE_IN = 0.14F, EASE_OUT = 0.12F;

    public final Vector3f right = new Vector3f();
    public final Vector3f left = new Vector3f();
    /** Hand holding the item. */
    public HumanoidArm holder = HumanoidArm.RIGHT;
    /** Item up axis: away from the treated spot. */
    public final Vector3f up = new Vector3f();
    private final Vector3f spot = new Vector3f();
    private final Vector3f out = new Vector3f();
    private final Vector3f along = new Vector3f();

    /** World point of the treated limb; null => patient gone. */
    @Nullable
    public static Vec3 patientPoint(Level level, MedicalPoses.Active a, float pt) {
        if (!(level.getEntity(a.targetId()) instanceof LivingEntity patient)) {
            return null;
        }
        Vec3 feet = patient.getPosition(pt);
        if (!(patient instanceof Player)) {
            return feet.add(0.0, patient.getBbHeight() * 0.6, 0.0);
        }
        LocalRig.Slot slot = a.limb() == null ? LocalRig.Slot.CHEST : switch (a.limb()) {
            case HEAD -> LocalRig.Slot.HEAD;
            case TORSO -> LocalRig.Slot.CHEST;
            case LEFT_ARM -> LocalRig.Slot.LEFT_FOREARM;
            case RIGHT_ARM -> LocalRig.Slot.RIGHT_FOREARM;
            case LEFT_LEG -> LocalRig.Slot.LEFT_LEG;
            case RIGHT_LEG -> LocalRig.Slot.RIGHT_LEG;
        };
        Vec3 local = slot.get(HumanoidRig.compute(patient, pt)).center();
        return feet.add(StancePose.localToWorld(local, patient.yBodyRotO + pt * Mth.wrapDegrees(patient.yBodyRot - patient.yBodyRotO)));
    }

    /**
     * {@code upper}: waist bend, model space; {@code patient}: treated point, model space, null => self. Returns
     * {@code AhfHooks.HandTargets} bits.
     */
    public int solve(MedicalPoses.Active a, boolean rightHanded, float elapsed, Matrix4fc upper,
                     @Nullable Vector3fc patient) {
        float t = Math.clamp(0.0F, 1.0F, elapsed / a.ticks());
        LimbType limb = a.limb();
        boolean ownArm = patient == null && limb != null && limb.isArm() && a.kind() != MedicalPoses.Kind.SWALLOW;
        boolean workRight = ownArm ? limb == LimbType.LEFT_ARM : rightHanded;
        float side = workRight ? -1.0F : 1.0F;
        Vector3f work = workRight ? right : left;
        Vector3f other = workRight ? left : right;
        boolean both = true;
        if (patient != null) {
            spot.set(patient);
            out.set(0.0F, 0.1F, 0.0F).sub(spot).normalize().add(0.0F, -0.8F, 0.0F).normalize();
            other.set(spot).add(-side * 0.16F, 0.0F, 0.0F).fma(0.06F, out);
        } else if (ownArm) {
            upper.transformPosition(spot.set(-side * 0.17F, 0.58F, -0.38F));
            out.set(0.0F, -0.9F, -0.44F);
            upper.transformPosition(other.set(side * 0.06F, 0.58F, -0.50F));
        } else if (limb == LimbType.HEAD) {
            upper.transformPosition(spot.set(side * 0.22F, -0.26F, -0.14F));
            out.set(side * 0.7F, 0.1F, -0.7F);
            both = false;
        } else if (limb != null && limb.isLeg()) {
            spot.set(limb == LimbType.LEFT_LEG ? 0.13F : -0.13F, 0.92F, -0.18F);
            out.set(0.0F, -0.3F, -0.95F);
            other.set(spot).add(-side * 0.13F, 0.02F, -0.05F);
        } else {
            upper.transformPosition(spot.set(0.0F, 0.42F, -0.16F));
            out.set(0.0F, 0.0F, -1.0F);
            upper.transformPosition(other.set(-side * 0.13F, 0.50F, -0.22F));
        }
        holder = workRight ? HumanoidArm.RIGHT : HumanoidArm.LEFT;
        up.set(out);
        along.set(1.0F, 0.0F, 0.0F);
        float strokes = Math.max(1, Math.round(a.ticks() / STROKE));
        float phase = Mth.TWO_PI * strokes * t;
        switch (a.kind()) {
            case WRAP -> {
                Vector3f across = out.cross(along, new Vector3f());
                float angle = 1.2F * Math.sin(phase);
                work.set(spot).fma(0.15F * Math.cos(angle), out).fma(0.15F * Math.sin(angle), across)
                        .fma(0.10F * (t - 0.5F), along);
            }
            case TWIST -> work.set(spot).fma(0.11F, out).add(0.045F * Math.cos(phase * 2.0F),
                    0.045F * Math.sin(phase * 2.0F), 0.0F);
            case PRESS -> work.set(spot).fma(0.09F, out).fma(0.09F * Math.cos(phase / strokes * 2.0F), along);
            case INJECT -> work.set(spot).fma(Mth.lerp(ease((t - 0.2F) / 0.15F) - ease((t - 0.8F) / 0.1F), 0.28F, 0.13F), out);
            case RUB -> work.set(spot).fma(0.10F, out).fma(0.08F * Math.sin(phase), along);
            case DAB -> work.set(spot).fma(0.11F + 0.03F * Math.sin(phase), out);
            case KIT -> {
                float reachIn = 0.5F - 0.5F * Math.cos(phase / strokes * Math.max(1, strokes / 3));
                other.set(spot).fma(0.16F, out).add(-side * 0.16F, 0.10F, 0.0F);
                work.set(spot).fma(0.10F, out).lerp(other, 0.65F * reachIn);
                holder = holder.getOpposite();
                up.set(0.0F, -1.0F, 0.0F);
            }
            case TRANSFUSE -> {
                work.set(spot).fma(0.09F, out);
                other.set(-side * 0.34F, -0.22F, -0.36F);
                both = true;
                holder = holder.getOpposite();
                up.set(0.0F, -1.0F, 0.0F);
            }
            case SWALLOW -> {
                float raise = ease((t - 0.35F) / 0.2F) - ease((t - 0.8F) / 0.1F);
                Vector3f mouth = upper.transformPosition(new Vector3f(side * 0.03F, -0.04F, -0.34F));
                upper.transformPosition(work.set(side * 0.12F, 0.46F, -0.40F)).lerp(mouth, raise);
                upper.transformPosition(other.set(-side * 0.08F, 0.46F, -0.42F));
                both = true;
                holder = holder.getOpposite();
                up.set(0.0F, -1.0F, 0.0F);
            }
            case COMPRESS -> {
                float press = 0.03F * Math.cos(Mth.TWO_PI * elapsed / COMPRESSION);
                work.set(spot).add(side * 0.03F, -0.14F - press, 0.0F);
                other.set(spot).add(-side * 0.03F, -0.17F - press, 0.0F);
            }
        }
        float in = ease(t / EASE_IN) * ease((1.0F - t) / EASE_OUT);
        rest(work, side, in);
        rest(other, -side, in);
        return both ? 3 : 1 << (workRight ? HumanoidArm.RIGHT : HumanoidArm.LEFT).ordinal();
    }

    private static void rest(Vector3f wrist, float side, float in) {
        wrist.set(Mth.lerp(in, side * 0.38F, wrist.x), Mth.lerp(in, 0.70F, wrist.y), Mth.lerp(in, -0.05F, wrist.z));
    }

    private static float ease(float v) {
        float t = Math.clamp(0.0F, 1.0F, v);
        return t * t * (3.0F - 2.0F * t);
    }
}
