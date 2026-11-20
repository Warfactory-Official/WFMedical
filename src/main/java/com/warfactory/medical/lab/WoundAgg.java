package com.warfactory.medical.lab;

import com.warfactory.medical.body.PhysiologyParams;
import com.warfactory.medical.body.limb.LimbType;
import com.wf.wflib.armor.api.ArmorOutcome;
import com.wf.wflib.round.api.KineticPreset;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/** Seeded samples of {@link WoundModel#hit} folded into the table's measures. */
final class WoundAgg {
    private static final long STRIDE = 0x9E3779B97F4A7C15L;

    int n;
    int major;
    final EnumMap<ArmorOutcome, Integer> armor = new EnumMap<>(ArmorOutcome.class);
    int fractures;
    int internals;
    double wear;
    int incapN;
    double incapSum;
    int deathN;
    double deathSum;
    int woundN;
    double bleed;
    double pain;
    double maxHp;
    final Map<String, Integer> traumas = new HashMap<>();

    static WoundAgg run(ServerLevel level, FakePlayer victim, @Nullable ItemStack armor, EquipmentSlot slot,
                        LimbType limb, KineticPreset p, Vec3 vel, double damage, double scale, int samples, long seed,
                        PhysiologyParams params, Map<String, WoundModel.Sim> cache) {
        WoundAgg a = new WoundAgg();
        for (int i = 0; i < samples; i++) {
            a.add(WoundModel.hit(level, victim, armor, slot, limb, p, vel, damage, scale, seed + i * STRIDE, params,
                    cache));
        }
        return a;
    }

    static Map<LimbType, WoundAgg> runLimbs(ServerLevel level, FakePlayer victim, @Nullable ItemStack armor,
                                            EquipmentSlot slot, Collection<LimbType> limbs, KineticPreset p, Vec3 vel,
                                            double damage, double scale, int samples, long seed,
                                            PhysiologyParams params, Map<String, WoundModel.Sim> cache) {
        Map<LimbType, WoundAgg> out = new EnumMap<>(LimbType.class);
        for (LimbType limb : limbs) {
            out.put(limb, run(level, victim, armor, slot, limb, p, vel, damage, scale, samples, seed, params, cache));
        }
        return out;
    }

    /** Part-weighted sums over {@code limbs}; a null answer adds weight to {@code hit} only. */
    record Mix(double hit, double major, double fracture, double internal, double pi, double ti, double pd, double td,
               int n) {
    }

    static Mix mix(Collection<LimbType> limbs, Function<LimbType, WoundAgg> answer, ToDoubleFunction<LimbType> weight) {
        double hit = 0.0;
        double major = 0.0;
        double fracture = 0.0;
        double internal = 0.0;
        double pi = 0.0;
        double pd = 0.0;
        double ti = 0.0;
        double td = 0.0;
        int n = 0;
        for (LimbType limb : limbs) {
            double w = weight.applyAsDouble(limb);
            WoundAgg a = answer.apply(limb);
            hit += w;
            if (a == null) {
                continue;
            }
            major += w * a.p(a.major);
            fracture += w * a.p(a.fractures);
            internal += w * a.p(a.internals);
            double wi = w * a.p(a.incapN);
            double wd = w * a.p(a.deathN);
            pi += wi;
            pd += wd;
            ti += a.incapN == 0 ? 0.0 : wi * a.mean(a.incapSum, a.incapN);
            td += a.deathN == 0 ? 0.0 : wd * a.mean(a.deathSum, a.deathN);
            n += a.n;
        }
        return new Mix(hit, major, fracture, internal, pi, ti, pd, td, n);
    }

    private void add(WoundModel.Outcome o) {
        n++;
        armor.merge(o.armor(), 1, Integer::sum);
        wear += o.armorWear();
        if (o.major()) {
            major++;
        } else {
            woundN++;
            fractures += o.fracture() ? 1 : 0;
            internals += o.internal() ? 1 : 0;
            traumas.merge(o.traumas(), 1, Integer::sum);
            bleed += o.sim().bleedTick();
            pain += o.sim().pain();
            maxHp += o.sim().effectiveMaxHealth();
        }
        if (!Double.isNaN(o.sim().incap())) {
            incapN++;
            incapSum += o.sim().incap();
        }
        if (!Double.isNaN(o.sim().death())) {
            deathN++;
            deathSum += o.sim().death();
        }
    }

    double p(int count) {
        return n == 0 ? Double.NaN : (double) count / n;
    }

    double mean(double sum, int count) {
        return count == 0 ? Double.NaN : sum / count;
    }

    String armorMode() {
        return armor.entrySet().stream().max(Map.Entry.comparingByValue()).map(e -> e.getKey().name()
                .toLowerCase(Locale.ROOT)).orElse(null);
    }

    String woundMode() {
        return traumas.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
    }
}
