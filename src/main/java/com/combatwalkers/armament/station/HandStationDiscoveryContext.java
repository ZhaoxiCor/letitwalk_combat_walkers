package com.combatwalkers.armament.station;

import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.WalkerWeaponState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.Objects;

/**
 * Raw hand facts offered to station factories. A factory decides whether this
 * hand currently contains a station it can drive.
 */
public record HandStationDiscoveryContext(ServerLevel level, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                                          WalkerWeaponState weaponState, int handSide, BlockPos handPos) {
    public HandStationDiscoveryContext {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(core, "core");
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(weaponState, "weaponState");
        Objects.requireNonNull(handPos, "handPos");
        if (handSide != 0 && handSide != 1) {
            throw new IllegalArgumentException("unknown hand side: " + handSide);
        }
    }
}
