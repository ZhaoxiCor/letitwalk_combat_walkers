package com.combatwalkers.armament.contract;

import com.combatwalkers.content.CombatWalkerAccess;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.server.level.ServerLevel;

import java.util.Objects;

/**
 * Per-tick inputs shared by every station. Concrete weapon state, vendor
 * objects and hand positions stay inside each station implementation.
 */
public record StationTickContext(ServerLevel level, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                                 long gameTime, AimIntent aimIntent) {
    public StationTickContext {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(core, "core");
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(aimIntent, "aimIntent");
    }
}
