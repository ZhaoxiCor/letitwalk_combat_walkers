package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import org.jetbrains.annotations.Nullable;

/**
 * Server-side damage entry point for combat walkers that accepts any vanilla or
 * modded {@link DamageSource}.
 *
 * <p>Damage types are allowed by default. Only the small environmental blacklist
 * in {@link CombatWalkerProtection#isImmuneDamage(DamageSource)} (fall, fire,
 * lava, drowning, suffocation/cramming, ...) is rejected. Construction mode and
 * the destroyed state are still enforced by the walker itself, and the hit is
 * reduced by the installed shield/armor equipment as usual.</p>
 *
 * <p>Use this from integrations that already resolved a hit against a walker
 * structure block, for example a custom spell, beam or area attack. The mod's own
 * melee, projectile and explosion listeners go through the same path.</p>
 */
public final class CombatWalkerDamage {
    private CombatWalkerDamage() {
    }

    /**
     * Applies damage to the combat walker owning the structure block at {@code pos}.
     *
     * @param level  server level containing the struck structure block
     * @param pos    block position from the hit result (world or Sable sub-level plot position)
     * @param amount incoming damage before shield/armor reduction
     * @param source actual damage source, including any custom/modded damage type
     * @return true when the damage was accepted and applied to the walker
     */
    public static boolean hurt(ServerLevel level, BlockPos pos, float amount, @Nullable DamageSource source) {
        if (level == null || pos == null || source == null) {
            return false;
        }
        return hurt(CombatWalkerControllerBlock.findWalkerCore(level, pos), amount, source);
    }

    /**
     * Applies damage to an already resolved combat walker core.
     */
    public static boolean hurt(@Nullable WalkerCoreBlockEntity core, float amount, @Nullable DamageSource source) {
        if (core == null || source == null) {
            return false;
        }
        return core instanceof CombatWalkerAccess access
                && access.isCombatWalker()
                && access.damageCombatWalker(amount, source);
    }
}
