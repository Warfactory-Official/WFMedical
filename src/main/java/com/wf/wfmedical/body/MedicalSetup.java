package com.wf.wfmedical.body;

import com.wf.wfmedical.body.attachment.IMedicalData;
import com.wf.wfmedical.body.limb.Limb;
import com.wf.wfmedical.body.limb.LimbType;
import com.wf.wfmedical.body.network.BodyNetwork;
import com.wf.wfmedical.body.trauma.Trauma;
import com.wf.wfmedical.body.trauma.TraumaType;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Test-setup states no real path produces on demand (forced states, set blood, wiped wounds); each ends in
 * {@code markDirty} + {@link MedicalEngine#resync}. Commands and gametests only.
 */
public final class MedicalSetup {

    private MedicalSetup() {
    }

    public static void heal(ServerPlayer player, MedicalProfile profile) {
        clearAllTrauma(profile);
        profile.setBloodMl(profile.getMaxBloodMl());
        profile.setPainSuppression(0.0F);
        profile.setPainKoSince(0L);
        profile.setAdrenalineExhausted(false);
        profile.setDrugLoad(0.0F);
        profile.setStimulant(0.0F);
        profile.setClottingBoost(0.0F);
        clearUnconsciousCauses(profile);
        profile.setBleedoutSinceTick(-1L);
        profile.setForcedState(null);
        profile.setState(HealthState.HEALTHY);
        commit(player, profile);
    }

    /** Fresh profile; the downed broadcast flag survives. */
    public static void reset(ServerPlayer player, IMedicalData data) {
        MedicalProfile fresh = new MedicalProfile(MedicalConfig.maxBloodMl());
        fresh.setLastBroadcastDowned(data.getProfile().isLastBroadcastDowned());
        data.setProfile(fresh);
        data.bumpRevision();
        MedicalEngine.resync(player);
    }

    public static void kill(ServerPlayer player, IMedicalData data) {
        MedicalProfile profile = data.getProfile();
        clearUnconsciousCauses(profile);
        profile.setBleedoutSinceTick(-1L);
        profile.setForcedState(null);
        profile.setState(HealthState.DEAD);
        if (profile.isLastBroadcastDowned()) {
            BodyNetwork.broadcastDowned(player, false);
            profile.setLastBroadcastDowned(false);
        }
        profile.markDirty();
        data.bumpRevision();
        player.kill();
    }

    /** @return false when the player is dead or removed */
    public static boolean revive(ServerPlayer player, MedicalProfile profile) {
        if (!player.isAlive() || player.isRemoved()) {
            return false;
        }
        profile.setForcedState(null);
        profile.setState(HealthState.HEALTHY);
        profile.setBleedoutSinceTick(-1L);
        clearUnconsciousCauses(profile);
        profile.setDrugLoad(0.0F);
        clearMajorTrauma(profile);
        double safeBlood = MedicalConfig.bloodLowFraction() * profile.getMaxBloodMl();
        if (profile.getBloodMl() < safeBlood) {
            profile.setBloodMl(safeBlood);
        }
        commit(player, profile);
        DerivedStats stats = profile.cached();
        float target = Math.min(stats.effectiveMaxHealth(), Math.max(1.0F, stats.effectiveMaxHealth() * 0.5F));
        if (player.getHealth() < target) {
            player.setHealth(target);
        }
        return true;
    }

    public static void addTrauma(ServerPlayer player, MedicalProfile profile, LimbType limb, TraumaType type,
                                 float severity) {
        profile.limb(limb).tryMerge(new Trauma(type, limb, severity, player.level().getGameTime()),
                MedicalConfig.maxTraumaPerLimb());
        commit(player, profile);
    }

    /** @return false when no trauma of {@code traumaId} on the limb */
    public static boolean removeTrauma(ServerPlayer player, MedicalProfile profile, LimbType limb, String traumaId) {
        Limb l = profile.limb(limb);
        Trauma match = null;
        for (Trauma t : l.getTraumas()) {
            if (t.getType().getId().equals(traumaId)) {
                match = t;
                break;
            }
        }
        if (match == null) {
            return false;
        }
        l.removeTrauma(match);
        commit(player, profile);
        return true;
    }

    /** {@code limb == null} => all limbs. */
    public static void clearTrauma(ServerPlayer player, MedicalProfile profile, @Nullable LimbType limb) {
        if (limb != null) {
            clearLimbTrauma(profile.limb(limb));
        } else {
            clearAllTrauma(profile);
        }
        commit(player, profile);
    }

    public static void blood(ServerPlayer player, MedicalProfile profile, double ml, boolean add) {
        profile.setBloodMl(add ? profile.getBloodMl() + ml : ml);
        commit(player, profile);
    }

    /** Timed => overdose cause (wake roll once stable); untimed => forced UNCONSCIOUS with bleed-out timer. */
    public static void unconscious(ServerPlayer player, MedicalProfile profile, boolean timed) {
        if (timed) {
            profile.setOverdoseUnconscious(true);
        } else {
            profile.setForcedState(HealthState.UNCONSCIOUS);
            profile.setState(HealthState.UNCONSCIOUS);
            profile.setBleedoutSinceTick(player.level().getGameTime());
        }
        commit(player, profile);
    }

    /** Caller checks {@code asphyxiaEnabled}. */
    public static void asphyxia(ServerPlayer player, MedicalProfile profile) {
        float floor = (float) MedicalConfig.asphyxiaThreshold();
        if (profile.getDrugLoad() < floor) {
            profile.setDrugLoad(floor);
        }
        profile.setOverdoseUnconscious(false);
        profile.setOverdoseUntilTick(0L);
        profile.startAsphyxia(player.level().getGameTime());
        commit(player, profile);
    }

    /** {@code target != DEAD}. */
    public static void state(ServerPlayer player, MedicalProfile profile, HealthState target) {
        state(profile, target, player.level().getGameTime());
        commit(player, profile);
    }

    static void state(MedicalProfile profile, HealthState target, long now) {
        profile.setUnconsciousLatched(false);
        profile.setBlackoutGraceUntil(0L);
        profile.setForcedState(target == HealthState.HEALTHY ? null : target);
        profile.setState(target);
        if (target == HealthState.UNCONSCIOUS) {
            profile.setBleedoutSinceTick(now);
        } else {
            profile.setBleedoutSinceTick(-1L);
            if (target == HealthState.HEALTHY) {
                profile.setOverdoseUnconscious(false);
                profile.setOverdoseUntilTick(0L);
                profile.clearAsphyxia();
            }
        }
    }

    public static void commit(ServerPlayer player, MedicalProfile profile) {
        profile.markDirty();
        MedicalEngine.resync(player);
    }

    private static void clearUnconsciousCauses(MedicalProfile profile) {
        profile.setOverdoseUnconscious(false);
        profile.setOverdoseUntilTick(0L);
        profile.clearAsphyxia();
        profile.setBlackoutGraceUntil(0L);
        profile.setUnconsciousLatched(false);
    }

    static void clearMajorTrauma(MedicalProfile profile) {
        for (LimbType lt : LimbType.VALUES) {
            Limb limb = profile.limb(lt);
            List<Trauma> traumas = limb.getTraumas();
            boolean changed = false;
            for (int i = traumas.size() - 1; i >= 0; i--) {
                if (!traumas.get(i).isMinor()) {
                    traumas.remove(i);
                    changed = true;
                }
            }
            if (changed) {
                limb.markDirty();
            }
        }
        profile.markDirty();
    }

    static void clearAllTrauma(MedicalProfile profile) {
        for (LimbType lt : LimbType.VALUES) {
            clearLimbTrauma(profile.limb(lt));
        }
        profile.markDirty();
    }

    private static void clearLimbTrauma(Limb limb) {
        if (!limb.getTraumas().isEmpty()) {
            limb.getTraumas().clear();
        }
        limb.setMinorDamage(0.0F);
        limb.setLocalNumbing(0.0F);
        limb.markDirty();
    }
}
