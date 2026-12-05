package com.wf.wfmedical.support;

import com.wf.wfmedical.body.MedicalConfig;
import com.wf.wfmedical.body.MedicalProfile;
import com.wf.wfmedical.body.attachment.IMedicalData;
import com.wf.wfmedical.body.attachment.MedicalData;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.trauma.TraumaTypes;
import com.wf.wfmedical.damage.api.DamageCategory;
import com.wf.wfmedical.damage.api.Hit;
import com.wf.wfmedical.damage.api.HitBody;
import com.wf.wflib.armor.api.ArmorOutcome;
import com.wf.wflib.armor.api.ArmorResult;
import com.wf.wflib.armor.api.ProtectionType;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Entity-free {@link HitBody}: fixed limbs and armour answer, calls recorded in order. */
public final class FakeHitBody implements HitBody {

    private static final DamageSource SOURCE = new DamageSource(Holder.direct(new DamageType("test", 0.0F)));

    public final MedicalProfile profile;
    public final List<String> calls = new ArrayList<>();
    public LimbType[] limbs = {LimbType.TORSO};
    public ArmorOutcome outcome = ArmorOutcome.THROUGH;
    public float through = 10.66F;
    public float absorbed = 0.10F;
    public float health = 20.0F;
    private final IMedicalData data = new MedicalData();
    private final TraumaTypes.Lookup registry = Fixtures.registry();
    private final RandomSource rand;

    public FakeHitBody(long seed) {
        this.rand = Fixtures.rand(seed);
        this.profile = Fixtures.profile();
        data.setProfile(profile);
    }

    public Hit hit(DamageCategory category, boolean byEntity, UUID attackingPlayer) {
        return new Hit(SOURCE, 10.0F, category, attackingPlayer, byEntity);
    }

    public Hit ballistic() {
        return hit(DamageCategory.BALLISTIC, true, null);
    }

    public int revision() {
        return data.getRevision();
    }

    @Override
    public IMedicalData data() {
        return data;
    }

    @Override
    public long gameTime() {
        return 0L;
    }

    @Override
    public RandomSource random() {
        return rand;
    }

    @Override
    public float health() {
        return health;
    }

    @Override
    public TraumaTypes.Lookup traumaTypes() {
        return registry;
    }

    @Override
    public List<LimbType> pickLimbs(Hit hit) {
        return List.of(limbs);
    }

    @Override
    public double penetrationFalloff() {
        return 0.5D;
    }

    @Override
    public ArmorResult armor(LimbType limb, DamageSource source, float amount, boolean applyWear) {
        return new ArmorResult(ProtectionType.KINETIC, amount, through, absorbed, outcome, List.of(), 1.0D);
    }

    @Override
    public void die() {
        calls.add("die");
        profile.enterDeadState(false);
        data.bumpRevision();
    }

    @Override
    public void cancelTreatment(String reason) {
        calls.add("cancel:" + reason);
        profile.clearActiveTreatment();
    }

    @Override
    public void react(Hit hit, LimbType primary, ArmorOutcome armor, float through) {
        calls.add("react:" + primary);
    }

    @Override
    public void resync() {
        calls.add("resync");
        profile.recompute(MedicalConfig.toPhysiologyParams());
        data.bumpRevision();
    }

    @Override
    public void balanceLog(Hit hit, boolean wasDowned, boolean finishedOff, boolean instakill) {
        calls.add("log");
    }
}
