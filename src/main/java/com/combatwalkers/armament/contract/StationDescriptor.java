package com.combatwalkers.armament.contract;

import com.combatwalkers.content.AimSource;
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
 * @param aimSource          aiming source of this station (§14.2). Hand
 *                           weapons/tools are not part of the two-axis cannon
 *                           configuration and keep the default follow-mouse
 *                           value, which simply means "pilot intent".
 */
public record StationDescriptor(StationId id, ResourceLocation driverId, TriggerGroup triggerGroup,
                                ActivationMode activationMode, boolean usesAmmunition,
                                boolean supportsAimAssist, AimSource aimSource) {
    /** Compatibility constructor: stations without a configured aim source follow the pilot. */
    public StationDescriptor(StationId id, ResourceLocation driverId, TriggerGroup triggerGroup,
                             ActivationMode activationMode, boolean usesAmmunition,
                             boolean supportsAimAssist) {
        this(id, driverId, triggerGroup, activationMode, usesAmmunition, supportsAimAssist,
                AimSource.FOLLOW_MOUSE);
    }

    public StationDescriptor {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(driverId, "driverId");
        Objects.requireNonNull(triggerGroup, "triggerGroup");
        Objects.requireNonNull(activationMode, "activationMode");
        Objects.requireNonNull(aimSource, "aimSource");
    }
}
