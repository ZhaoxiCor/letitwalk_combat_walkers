package com.combatwalkers.armament.station;

import com.combatwalkers.armament.compat.offroad.OffroadBoreheadStationFactory;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.own.TrainingFirearmStationFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Explicit composition root for native station adapters. Core orchestration
 * only calls this resolver; vendor and concrete weapon knowledge stays in the
 * factories registered here.
 */
public final class ArmamentStations {
    private static final List<HandStationFactory> HAND_FACTORIES = List.of(
            new OffroadBoreheadStationFactory(),
            new TrainingFirearmStationFactory()
    );

    private ArmamentStations() {
    }

    public static List<WeaponStation> resolveHand(HandStationDiscoveryContext context) {
        List<WeaponStation> stations = new ArrayList<>(1);
        for (HandStationFactory factory : HAND_FACTORIES) {
            WeaponStation station = factory.create(context);
            if (station != null) {
                stations.add(station);
            }
        }
        return List.copyOf(stations);
    }
}
