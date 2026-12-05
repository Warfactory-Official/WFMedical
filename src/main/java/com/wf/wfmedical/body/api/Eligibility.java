package com.wf.wfmedical.body.api;

import com.wf.wfmedical.body.DerivedStats;
import com.wf.wfmedical.body.HealthState;
import com.wf.wfmedical.body.MedicalConfig;
import com.wf.wfmedical.body.MedicalProfile;
import com.wf.wfmedical.body.attachment.IMedicalData;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * Whether a hit, tick, treatment action, substance or stress step applies to a medical body.
 * Config read here only; each rule has a plain-value overload.
 */
public final class Eligibility {

    /** IMMUNE != SKIP: caller clears effects. */
    public enum Tick { SKIP, IMMUNE, RUN }

    private Eligibility() {
    }

    public static boolean exempt(boolean creative, boolean spectator, boolean immuneInCreative) {
        return (creative || spectator) && immuneInCreative;
    }

    /** Creative/spectator and {@code effectImmuneInCreative}. */
    public static boolean exempt(Player player) {
        return exempt(player.isCreative(), player.isSpectator(), MedicalConfig.effectImmuneInCreative());
    }

    /** By the mode being entered, not the current one. */
    public static boolean exemptIn(GameType mode) {
        return exempt(mode == GameType.CREATIVE, mode == GameType.SPECTATOR, MedicalConfig.effectImmuneInCreative());
    }

    /** Persistent bodies pass {@code exempt=false}. */
    public static boolean hit(boolean exempt, boolean bypassesInvulnerability, boolean hasData, float amount) {
        return !exempt && !bypassesInvulnerability && hasData && amount > 0.0F;
    }

    /** {@code victim} = player or persistent body. */
    public static boolean hit(LivingEntity victim, @Nullable IMedicalData data, DamageSource source, float amount) {
        return hit(victim instanceof Player p && exempt(p), source.is(DamageTypeTags.BYPASSES_INVULNERABILITY),
                data != null, amount);
    }

    public static Tick tick(boolean hasData, boolean exempt, boolean alive, boolean active) {
        if (!hasData) {
            return Tick.SKIP;
        }
        if (exempt) {
            return Tick.IMMUNE;
        }
        return alive && active ? Tick.RUN : Tick.SKIP;
    }

    public static Tick tick(Player player, @Nullable IMedicalData data) {
        if (data == null) {
            return Tick.SKIP;
        }
        boolean exempt = exempt(player);
        boolean alive = player.getHealth() > 0.0F;
        return tick(true, exempt, alive, !exempt && alive && active(data.getProfile()));
    }

    /** Actor eligibility only; target creative/spectator is not checked. */
    public static boolean treatment(Player actor) {
        return !exempt(actor);
    }

    /** Non-players always eligible. */
    public static boolean substance(LivingEntity target) {
        return !(target instanceof Player p) || !exempt(p);
    }

    public static boolean stress(boolean enabled, boolean creative, boolean immuneInCreative, boolean hasData) {
        return enabled && !(creative && immuneInCreative) && hasData;
    }

    // FIXME: spectator not exempt (hit/tick/treatment/substance all exempt it): spectator accrues stress the tick skips.
    public static boolean stress(Player player, @Nullable IMedicalData data) {
        return stress(MedicalConfig.stressEnabled(), player.isCreative(), MedicalConfig.effectImmuneInCreative(),
                data != null);
    }

    /** Idle profiles skip {@link #tick}. */
    static boolean active(MedicalProfile profile) {
        if (profile.isDirty() || profile.getPainSuppression() > 0.0F || profile.hasActiveTreatment()
                || profile.getStress() > 0.0F) {
            return true;
        }
        if (profile.getDrugLoad() > 0.0F || profile.isOverdoseUnconscious() || profile.getOverdoseUntilTick() > 0L
                || profile.isUnconsciousLatched() || profile.getBlackoutGraceUntil() > 0L
                || profile.anyLocalNumbing() || profile.getPainKoSince() > 0L || profile.isAdrenalineExhausted()
                || profile.isAsphyxiating() || profile.isAsphyxiaUnconscious()
                || profile.getStimulant() > 0.0F || profile.getClottingBoost() > 0.0F) {
            return true;
        }
        DerivedStats c = profile.cached();
        if (c.totalBleeding() > 0.0D || c.totalPain() > 0.0F || c.healthModifier() > 0.0F) {
            return true;
        }
        if (profile.getBloodMl() < MedicalConfig.bloodLowFraction() * profile.getMaxBloodMl()) {
            return true;
        }
        // Heart above resting still drives the bleed rate.
        if (Math.abs(profile.getHeartRate() - (float) MedicalConfig.heartRateResting()) > 0.5F) {
            return true;
        }
        // Blood-low check covers the deep-loss band only; regen also runs in 60%..100%.
        if (MedicalConfig.bloodRegenMlPerSecond() > 0.0D && profile.getBloodMl() < profile.getMaxBloodMl()) {
            return true;
        }
        return c.state() != HealthState.HEALTHY;
    }
}
