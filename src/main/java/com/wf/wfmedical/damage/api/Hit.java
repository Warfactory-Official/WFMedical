package com.wf.wfmedical.damage.api;

import net.minecraft.world.damagesource.DamageSource;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * A resolved hit. {@code source} is passed through to {@link HitBody}, never inspected by the outcome.
 *
 * @param attackingPlayer attacker when a player other than the victim; else null
 * @param byEntity        source has a causing entity: only an attacker finishes a {@link HitBody} that is downed
 */
public record Hit(DamageSource source, float amount, DamageCategory category, @Nullable UUID attackingPlayer,
                  boolean byEntity) {
}
