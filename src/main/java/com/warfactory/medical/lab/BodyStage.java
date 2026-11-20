package com.warfactory.medical.lab;

import com.google.gson.JsonObject;
import com.warfactory.medical.body.MedicalConfig;
import com.warfactory.medical.body.PhysiologyParams;
import com.warfactory.medical.body.limb.LimbType;
import com.wf.wflib.armor.api.ArmorOutcome;
import com.wf.wflib.armor.api.ArmorSetups;
import com.wf.wflib.labs.api.LabArmors;
import com.wf.wflib.labs.api.LabContext;
import com.wf.wflib.labs.api.LabLauncher;
import com.wf.wflib.labs.api.LabRows;
import com.wf.wflib.labs.api.ScenarioStage;
import com.wf.wflib.labs.api.ScenarioState;
import com.wf.wflib.round.api.KineticPreset;
import com.wf.wflib.round.api.Rounds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Terminal scenario layer: the arriving round strikes a posed body ({@link HitZones}), armour and untreated wounds as
 * {@link ChainProducer}. Spec: {@code limb=} ({@code head torso arm leg all} or a zone name, default {@code all}),
 * {@code armor=} (setup label, default {@code none}), {@code stance=}, {@code aim=}, {@code bearing=},
 * {@code samples=} (wound samples, default 16). Hit shares use the arrival range ({@code ScenarioState.rangeM}) and the firing
 * launcher's dispersion; {@code hit_samples} param as the chain. Multi-zone limbs weight zones by hit share, wound
 * columns conditional on a hit. {@code t_*_s = -1}: never within the horizon.
 */
public final class BodyStage implements ScenarioStage {
    public static final String ID = "body";
    private static final Set<String> KEYS = Set.of("limb", "armor", "stance", "aim", "bearing", "samples");
    private static final Map<String, List<LimbType>> GROUPS = groups();

    private static Map<String, List<LimbType>> groups() {
        Map<String, List<LimbType>> g = new LinkedHashMap<>();
        g.put("head", List.of(LimbType.HEAD));
        g.put("torso", List.of(LimbType.TORSO));
        g.put("arm", List.of(LimbType.LEFT_ARM, LimbType.RIGHT_ARM));
        g.put("leg", List.of(LimbType.LEFT_LEG, LimbType.RIGHT_LEG));
        g.put("all", List.of(LimbType.VALUES));
        for (LimbType l : LimbType.VALUES) {
            g.put(WoundModel.limbName(l), List.of(l));
        }
        return g;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Result apply(LabContext ctx, ScenarioState in, JsonObject spec) {
        for (String k : spec.keySet()) {
            if (!KEYS.contains(k)) {
                throw new IllegalArgumentException("body: unknown key " + k + ": one of " + String.join(",", KEYS));
            }
        }
        String limbName = text(spec, "limb", "all").toLowerCase(Locale.ROOT);
        List<LimbType> limbs = GROUPS.get(limbName);
        if (limbs == null) {
            throw new IllegalArgumentException("body: limb " + limbName + ": one of " + String.join(",", GROUPS.keySet()));
        }
        String armorId = text(spec, "armor", "none");
        ArmorSetups.Setup set = null;
        if (!armorId.equals("none")) {
            List<ArmorSetups.Setup> sets = LabArmors.sets(ctx);
            set = sets.stream().filter(s -> s.label().equals(armorId)).findFirst().orElseThrow(
                    () -> new IllegalArgumentException("body: armor " + armorId + ": none or one of "
                            + String.join(",", sets.stream().map(ArmorSetups.Setup::label).toList())));
        }
        int st = HitZones.indices(text(spec, "stance", "stand"), HitZones.STANCES, "stance").get(0);
        int ai = HitZones.indices(text(spec, "aim", "centre"), HitZones.AIMS, "aim").get(0);
        double bearing = number(spec, "bearing", 0.0);
        int samples = (int) number(spec, "samples", 16);
        String label = limbName + (set == null ? "" : " in " + set.label()) + " " + HitZones.STANCES[st] + "/"
                + HitZones.AIMS[ai] + " @ " + bearing + " deg";

        LabLauncher launcher = ctx.launchers().stream().filter(l -> l.id().equals(in.launcher())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("body: unknown launcher " + in.launcher()));
        double range = in.rangeM();
        ServerLevel level = ctx.level();
        long seed = ctx.seed();
        HitZones.Body[][] bodies = HitZones.bodies(level, List.of(st), HitZones.IDLE_PHASES);
        HitZones.Cell cell = new HitZones.Cell(launcher.dispersionMoa(), range);
        HitZones.Dist dist = HitZones.solve(ctx.executor(), bodies, List.of(cell), List.of(st), List.of(ai),
                List.of(bearing), (int) ctx.paramNum("hit_samples", 2000), seed).get(cell.moa(), range, st, ai, 0);

        KineticPreset p = in.round();
        Vec3 vel = new Vec3(in.speedMs() / 20.0, 0.0, 0.0);
        double damage = in.speedMs() > 0.0 ? Rounds.impactDamage(p, vel) : 0.0;
        Map<LimbType, WoundAgg> answers = new EnumMap<>(LimbType.class);
        if (damage > 0.0) {
            PhysiologyParams params = MedicalConfig.toPhysiologyParams();
            Map<String, WoundModel.Sim> cache = new ConcurrentHashMap<>();
            FakePlayer victim = LabRows.victim(level);
            List<LimbType> worn = set == null ? List.of() : WoundModel.covered(set);
            List<LimbType> bare = limbs.stream().filter(l -> !worn.contains(l)).toList();
            answers.putAll(WoundAgg.runLimbs(level, victim, null, EquipmentSlot.CHEST, bare, p, vel, damage,
                    launcher.damageScale(), samples, seed, params, cache));
            if (set != null) {
                answers.putAll(WoundAgg.runLimbs(level, victim, set.stack(), set.slot(),
                        limbs.stream().filter(worn::contains).toList(), p, vel, damage, launcher.damageScale(), samples,
                        seed, params, cache));
            }
        }
        WoundAgg.Mix m = WoundAgg.mix(limbs, answers::get, l -> dist.part(l.part()));
        boolean wounds = damage > 0.0 && m.hit() > 0.0;
        double hit = m.hit();

        double wear = 0.0;
        double bleed = 0.0;
        double pain = 0.0;
        double bleedW = 0.0;
        Set<String> armorModes = new LinkedHashSet<>();
        Set<String> woundModes = new LinkedHashSet<>();
        boolean through = false;
        for (LimbType l : limbs) {
            WoundAgg a = answers.get(l);
            if (a == null) {
                continue;
            }
            double w = dist.part(l.part());
            wear += w * a.mean(a.wear, a.n);
            armorModes.add(a.armorMode());
            through |= w > 0.0 && (a.major > 0 || a.armor.getOrDefault(ArmorOutcome.STOPPED, 0) < a.n);
            if (a.woundN > 0) {
                bleed += w * a.mean(a.bleed, a.woundN);
                pain += w * a.mean(a.pain, a.woundN);
                bleedW += w;
                woundModes.add(a.woundMode());
            }
        }
        double pi = wounds ? m.pi() / hit : 0.0;
        double pd = wounds ? m.pd() / hit : 0.0;
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("speed_ms", in.speedMs());
        d.put("p_hit", hit);
        d.put("damage_in", damage * launcher.damageScale());
        d.put("armor_outcome", one(armorModes));
        d.put("armor_wear_frac", wounds ? wear / hit : 0.0);
        d.put("p_major_trauma", wounds ? m.major() / hit : 0.0);
        d.put("p_fracture", wounds ? m.fracture() / hit : 0.0);
        d.put("p_internal_bleeding", wounds ? m.internal() / hit : 0.0);
        d.put("wound_mode", one(woundModes));
        d.put("bleed_ml_tick", bleedW > 0.0 ? bleed / bleedW : 0.0);
        d.put("pain", bleedW > 0.0 ? pain / bleedW : 0.0);
        d.put("p_incapacitated", pi);
        d.put("t_incapacitated_s", wounds && m.pi() > 0.0 ? m.ti() / m.pi() : -1.0);
        d.put("p_dead", pd);
        d.put("t_dead_s", wounds && m.pd() > 0.0 ? m.td() / m.pd() : -1.0);
        d.put("p_incapacitated_total", in.pReach() * m.pi());
        d.put("p_dead_total", in.pReach() * m.pd());
        d.put("samples", m.n());
        String verdict = !wounds ? (damage > 0.0 ? "MISS" : "NO_WOUND") : through ? "WOUND" : "NO_PENETRATION";
        return new Result(0.0, 1.0, verdict, label, d);
    }

    private static String one(Set<String> modes) {
        modes.remove(null);
        return modes.isEmpty() ? "none" : modes.size() == 1 ? modes.iterator().next() : "mixed";
    }

    private static String text(JsonObject spec, String key, String fallback) {
        return spec.has(key) ? spec.get(key).getAsString() : fallback;
    }

    private static double number(JsonObject spec, String key, double fallback) {
        return spec.has(key) ? spec.get(key).getAsDouble() : fallback;
    }
}
