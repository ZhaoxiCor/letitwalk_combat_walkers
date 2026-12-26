package com.combatwalkers.armament.station;

import com.combatwalkers.armament.contract.WeaponStation;
import org.jetbrains.annotations.Nullable;

/**
 * Adapter discovery hook for hand-borne stations.
 */
@FunctionalInterface
public interface HandStationFactory {
    @Nullable
    WeaponStation create(HandStationDiscoveryContext context);
}
