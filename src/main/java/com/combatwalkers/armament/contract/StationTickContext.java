package com.combatwalkers.armament.contract;

import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.server.level.ServerLevel;
import com.combatwalkers.missile.MissileTarget;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Per-tick inputs shared by every station. Concrete weapon state, vendor
 * objects and hand positions stay inside each station implementation.
 */
public record StationTickContext(ServerLevel level, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                                 long gameTime, AimIntent aimIntent,
                                 @Nullable SharedTrackTable.TrackView assignedTrack,
                                 @Nullable FireReceiptSink fireReceipts, @Nullable MissileTarget missileTarget) {
    public StationTickContext(ServerLevel level, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                              long gameTime, AimIntent aimIntent, @Nullable SharedTrackTable.TrackView assignedTrack,
                              @Nullable FireReceiptSink fireReceipts) {
        this(level, core, access, gameTime, aimIntent, assignedTrack, fireReceipts, null);
    }

    /** Compatibility constructor for stations without an autonomous assignment. */
    public StationTickContext(ServerLevel level, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                              long gameTime, AimIntent aimIntent) {
        this(level, core, access, gameTime, aimIntent, null, null);
    }

    /** Compatibility constructor for adapters driven without receipt capture. */
    public StationTickContext(ServerLevel level, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                              long gameTime, AimIntent aimIntent,
                              @Nullable SharedTrackTable.TrackView assignedTrack) {
        this(level, core, access, gameTime, aimIntent, assignedTrack, null);
    }

    public StationTickContext {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(core, "core");
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(aimIntent, "aimIntent");
    }

    /** Non-null callback for adapters; legacy contexts receive the shared no-op sink. */
    public FireReceiptSink receipts() {
        return fireReceipts == null ? FireReceiptSink.NOOP : fireReceipts;
    }
}
