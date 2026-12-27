package com.combatwalkers.armament.contract;

import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Per-tick inputs shared by every station. Concrete weapon state, vendor
 * objects and hand positions stay inside each station implementation.
 */
public record StationTickContext(ServerLevel level, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                                 long gameTime, AimIntent aimIntent,
                                 @Nullable SharedTrackTable.TrackView assignedTrack) {
    /** Compatibility constructor for stations without an autonomous assignment. */
    public StationTickContext(ServerLevel level, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                              long gameTime, AimIntent aimIntent) {
        this(level, core, access, gameTime, aimIntent, null);
    }

    public StationTickContext {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(core, "core");
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(aimIntent, "aimIntent");
    }
}
