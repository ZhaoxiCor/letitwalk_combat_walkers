package com.combatwalkers.content;

import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/**
 * Compatibility facade for the old weapon entry points. Production ticks now
 * enter {@link ArmamentCoordinator} directly from the walker core; existing
 * callers and focused station tests can keep using these methods while the
 * concrete firearm and mining-tool logic live in their own station adapters.
 */
public final class WalkerWeaponCombat {
    private WalkerWeaponCombat() {
    }

    /**
     * Central fire-control insurance predicate, retained for existing callers.
     */
    public static boolean fireControlAllowsFire(@Nullable CombatWalkerAccess access) {
        return ArmamentCoordinator.fireControlAllowsFire(access);
    }

    public static void tick(WalkerCoreBlockEntity core) {
        ArmamentCoordinator.tick(core);
    }

    /**
     * Compatibility entry for ticking one configured hand. The coordinator
     * resolves whether that hand is a firearm or a hand tool and applies the
     * common safety gate before dispatching to the station adapter.
     */
    public static ExecutionResult tickHand(ServerLevel level, WalkerCoreBlockEntity core,
                                           CombatWalkerAccess access, WalkerWeaponState state,
                                           int side, BlockPos handPos, long gameTime) {
        return ArmamentCoordinator.tickHand(level, core, access, state, side, handPos, gameTime);
    }
}
