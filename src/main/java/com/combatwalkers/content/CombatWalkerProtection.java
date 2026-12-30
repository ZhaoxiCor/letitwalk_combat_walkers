package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Level;

import java.util.Set;

/**
 * Life-like protection rules for combat walkers, inspired by Sable Life's
 * living-body design. A combat walker whose construction mode is OFF cannot
 * have its blocks broken, but can be damaged through explosion/projectile/melee
 * attacks and any integrated damage source. Damage types are allowed by default;
 * only the small environmental blacklist below is immune.
 */
public final class CombatWalkerProtection {
    private static final Set<String> IMMUNE_DAMAGE_IDS = Set.of(
            "minecraft:in_fire",
            "minecraft:on_fire",
            "minecraft:lava",
            "minecraft:hot_floor",
            "minecraft:fall",
            "minecraft:fly_into_wall",
            "minecraft:in_wall",
            "minecraft:cramming",
            "minecraft:drown");

    private CombatWalkerProtection() {
    }

    public static boolean isProtected(Level level, BlockPos pos) {
        WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(level, pos);
        if (!(core instanceof CombatWalkerAccess access)) {
            return false;
        }
        CombatWalkerState state = access.getCombatWalkerState();
        return state != null && !state.isDestroyed() && !state.isConstructionMode();
    }

    /**
     * Only full damage-type ids are matched, so a modded type reusing a path such
     * as {@code mymod:fall} is still allowed. Any source without a resolvable key
     * (including custom direct holders) is allowed by default.
     */
    static boolean isBlacklistedDamageId(String damageTypeId) {
        return damageTypeId != null && IMMUNE_DAMAGE_IDS.contains(damageTypeId);
    }

    public static boolean isImmuneDamage(DamageSource source) {
        if (source == null) {
            return false;
        }
        return source.typeHolder().unwrapKey()
                .map(key -> isBlacklistedDamageId(key.location().toString()))
                .orElse(false);
    }
}
