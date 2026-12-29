package com.combatwalkers.armament.contract;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import com.combatwalkers.content.WalkerWeaponState;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/**
 * One logical weapon or tool station on a walker. A station consumes neutral
 * aiming and trigger intents; it owns its actuator, readiness checks and effect
 * execution. Stations never decide strategic targets or read pilot input.
 */
public interface WeaponStation {
    StationDescriptor descriptor();

    ExecutionResult tick(StationTickContext context, TriggerIntent trigger);

    /** A compatible empty launcher keeps its target through the loading cycle. */
    enum MissileReadiness {
        UNSUPPORTED, EMPTY, LOADED, GUIDED;

        public boolean loaded() {
            return this == LOADED || this == GUIDED;
        }
    }

    default MissileReadiness missileReadiness(ServerLevel level, WalkerWeaponState state) {
        return MissileReadiness.UNSUPPORTED;
    }

    /**
     * Capacity this station needs while admitted. Existing hand stations do
     * not reserve the future equipment loads until an adapter opts in.
     */
    default LoadRequirement loadRequirement() {
        return LoadRequirement.NONE;
    }

    /**
     * Whether a freshly discovered candidate can reuse this adapter instance
     * unchanged. Default identity is the descriptor plus booked capacity;
     * vendor adapters with additional cached hardware state (for example a
     * CBC cannon head) must include it so a same-position rebuild cannot keep
     * stale ballistics or display data.
     */
    default boolean hasSameAdapterIdentity(WeaponStation candidate) {
        return candidate != null
                && descriptor().equals(candidate.descriptor())
                && loadRequirement().equals(candidate.loadRequirement());
    }

    /**
     * Called once when this adapter is no longer present on the walker, so
     * transient runtime state can spin down or release resources.
     */
    default void onDetached(WalkerCoreBlockEntity core) {
    }

    /**
     * Display snapshot of this station for the armament readout published by
     * the coordinator. Presentation only: it never drives the station or the
     * network. Stations without a dedicated readout return {@code null} and are
     * simply omitted from the snapshot.
     */
    @Nullable
    default StationReadout readout() {
        return null;
    }

    /**
     * Latest read-only ballistic diagnostic for stations that perform external
     * projectile solving. Null for stations without such a check, before the
     * first probe, or when no current diagnostic was produced this tick.
     * Presentation/diagnostics only: it never grants a fire permission.
     */
    @Nullable
    default BallisticDiagnostic ballisticDiagnostic() {
        return null;
    }
}
