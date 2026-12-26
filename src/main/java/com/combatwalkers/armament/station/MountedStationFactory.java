package com.combatwalkers.armament.station;

import com.combatwalkers.armament.contract.WeaponStation;

import java.util.List;

/** Adapter discovery hook for stations mounted on the walker's body. */
public interface MountedStationFactory {
    List<WeaponStation> create(MountedStationDiscoveryContext context);
}
