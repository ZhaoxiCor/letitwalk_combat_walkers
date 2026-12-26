package com.combatwalkers.armament.contract;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import org.jetbrains.annotations.Nullable;

/**
 * One logical weapon or tool station on a walker. A station consumes neutral
 * aiming and trigger intents; it owns its actuator, readiness checks and effect
 * execution. Stations never decide strategic targets or read pilot input.
 */
public interface WeaponStation {
    StationDescriptor descriptor();

    ExecutionResult tick(StationTickContext context, TriggerIntent trigger);

    /**
     * Capacity this station needs while admitted. Existing hand stations do
     * not reserve the future equipment loads until an adapter opts in.
     */
    default LoadRequirement loadRequirement() {
        return LoadRequirement.NONE;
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
}
