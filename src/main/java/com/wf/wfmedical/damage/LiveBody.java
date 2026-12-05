package com.wf.wfmedical.damage;

import com.wf.ahf.config.AhfConfig;
import com.wf.ahf.hit.HitSampler;
import com.wf.ahf.part.HitboxPart;
import com.wf.wfmedical.body.BalanceLog;
import com.wf.wfmedical.body.attachment.IMedicalData;
import com.wf.wfmedical.body.attachment.MedicalAttachments;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.trauma.TraumaTypes;
import com.wf.wfmedical.damage.api.Hit;
import com.wf.wfmedical.damage.api.HitBody;
import com.wf.wflib.armor.api.ArmorResult;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;

/** {@link HitBody} over a live entity; subclasses: online player, persistent body. */
public abstract class LiveBody implements HitBody {

    final LivingEntity victim;

    LiveBody(LivingEntity victim) {
        this.victim = victim;
    }

    public static LiveBody of(LivingEntity victim) {
        return victim instanceof ServerPlayer player ? new PlayerBody(player) : new PersistentBody(victim);
    }

    @Override
    public IMedicalData data() {
        return MedicalAttachments.get(victim);
    }

    @Override
    public long gameTime() {
        return victim.level().getGameTime();
    }

    @Override
    public RandomSource random() {
        return victim.getRandom();
    }

    @Override
    public float health() {
        return victim.getHealth();
    }

    @Override
    public TraumaTypes.Lookup traumaTypes() {
        return TraumaTypes.LIVE;
    }

    @Override
    public double penetrationFalloff() {
        return AhfConfig.penetrationEnergyFalloff();
    }

    @Override
    public ArmorResult armor(LimbType limb, DamageSource source, float amount, boolean applyWear) {
        return ArmorResolution.resolve(victim, limb, source, amount, applyWear);
    }

    @Override
    public List<LimbType> pickLimbs(Hit hit) {
        DamageSource src = hit.source();
        RandomSource rand = victim.getRandom();
        List<HitboxPart> parts = Strikes.parts(src);
        boolean pierce = AhfConfig.penetrationEnabled();
        if (parts == null) {
            if (!pierce) {
                return List.of(LimbType.of(HitSampler.pick(victim, src, hit.category().hitCategory(), rand)));
            }
            parts = HitSampler.pickPierced(victim, src, hit.category().hitCategory(), rand);
        } else if (!pierce) {
            return List.of(LimbType.of(parts.get(0)));
        }
        List<LimbType> limbs = new ArrayList<>(parts.size());
        for (HitboxPart part : parts) {
            limbs.add(LimbType.of(part));
        }
        return limbs;
    }

    @Override
    public void balanceLog(Hit hit, boolean wasDowned, boolean finishedOff, boolean instakill) {
        BalanceLog.hit(victim, hit.source(), hit.category(), hit.amount(), wasDowned, finishedOff, instakill,
                data().getProfile());
    }
}
