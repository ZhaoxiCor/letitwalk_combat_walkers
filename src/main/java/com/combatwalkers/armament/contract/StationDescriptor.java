package com.combatwalkers.armament.contract;

import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

/**
 * Public, vendor-neutral description of a logical weapon or tool station.
 *
 * @param id              logical station identity on the walker
 * @param driverId        adapter/driver family, not an installed item or block id
 * @param triggerGroup    logical pilot trigger group bound to this station
 * @param activationMode  how held / pressed / toggle input is interpreted
 * @param usesAmmunition   optional capability; tools do not implement magazines
 * @param supportsAimAssist whether fire control 2 may feed this station a
 *                           crosshair-assisted target; tools remain direct-only
 */
public record StationDescriptor(StationId id, ResourceLocation driverId, TriggerGroup triggerGroup,
                                ActivationMode activationMode, boolean usesAmmunition,
                                boolean supportsAimAssist) {
    public StationDescriptor {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(driverId, "driverId");
        Objects.requireNonNull(triggerGroup, "triggerGroup");
        Objects.requireNonNull(activationMode, "activationMode");
    }
}
