package com.wf.wfmedical.damage.api;

import com.wf.wflib.armor.api.ArmorOutcome;
import org.jetbrains.annotations.Nullable;

/**
 * What one hit did to a medical body.
 *
 * @param taken   false => medical model declined ({@code Eligibility}); nothing changed
 * @param dead    medical state set dead; entity must die
 * @param wounded a wound or downing applied
 * @param armor   primary limb outcome; null unless resolved
 */
public record HitOutcome(boolean taken, boolean dead, boolean wounded, @Nullable ArmorOutcome armor) {

    public static final HitOutcome NOT_TAKEN = new HitOutcome(false, false, false, null);

    private static final float BLOCKED_RESIDUAL_FRACTION = 0.15F;
    private static final float BLOCKED_RESIDUAL_MAX = 1.0F;

    /** Vanilla damage left for the event: dead => lethal; wounded => `STOPPED ? min(15%,1) : 0`; else unchanged. */
    public float residualDamage(float amount, float victimHealth) {
        if (dead) {
            return Math.max(amount, victimHealth + 1.0F);
        }
        if (wounded) {
            return armor == ArmorOutcome.STOPPED ? Math.min(amount * BLOCKED_RESIDUAL_FRACTION, BLOCKED_RESIDUAL_MAX) : 0.0F;
        }
        return amount;
    }
}
