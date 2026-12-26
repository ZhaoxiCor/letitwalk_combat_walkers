package com.combatwalkers.armament.station;

import com.combatwalkers.content.CombatWalkerAccess;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.server.level.ServerLevel;

import java.util.Objects;

/** Raw facts offered to torso/limb mounted station factories. */
public record MountedStationDiscoveryContext(ServerLevel level, WalkerCoreBlockEntity core,
                                             CombatWalkerAccess access) {
    public MountedStationDiscoveryContext {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(core, "core");
        Objects.requireNonNull(access, "access");
    }
}
