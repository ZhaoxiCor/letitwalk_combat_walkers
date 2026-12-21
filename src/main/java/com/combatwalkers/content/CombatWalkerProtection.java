package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.level.Level;

/**
 * Life-like protection rules for combat walkers, inspired by Sable Life's
 * living-body design. A combat walker whose construction mode is OFF cannot
 * have its blocks broken, but can be damaged through explosion/projectile/melee
 * attacks and is immune to suffocation, fall and lava/fire environment damage.
 */
public final class CombatWalkerProtection {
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

    public static boolean isImmuneDamage(DamageSource source) {
        return source.is(DamageTypes.IN_FIRE)
                || source.is(DamageTypes.ON_FIRE)
                || source.is(DamageTypes.LAVA)
                || source.is(DamageTypes.HOT_FLOOR)
                || source.is(DamageTypes.FALL)
                || source.is(DamageTypes.FLY_INTO_WALL)
                || source.is(DamageTypes.IN_WALL)
                || source.is(DamageTypes.CRAMMING)
                || source.is(DamageTypes.DROWN);
    }
}
