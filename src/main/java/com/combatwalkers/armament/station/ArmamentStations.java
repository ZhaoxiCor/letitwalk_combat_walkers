package com.combatwalkers.armament.station;

import com.combatwalkers.armament.compat.offroad.OffroadBoreheadStationFactory;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStationFactory;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.own.TrainingFirearmStationFactory;
import net.minecraft.server.level.ServerLevel;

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
    private static final List<MountedStationFactory> MOUNTED_FACTORIES = List.of(
            new CbcCannonMountStationFactory()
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

    public static List<WeaponStation> resolveMounted(MountedStationDiscoveryContext context) {
        List<WeaponStation> stations = new ArrayList<>();
        for (MountedStationFactory factory : MOUNTED_FACTORIES) {
            stations.addAll(factory.create(context));
        }
        return List.copyOf(stations);
    }

    /**
     * Monotonic revision of CBC's lifecycle-fed mounted-mount registry for this
     * level. The coordinator only re-resolves mounted stations when it changes.
     */
    public static long mountedRevision(ServerLevel level) {
        return CbcCannonMountRegistry.revision(level);
    }

    /** Drops cached mount lifecycle state when the server stops. */
    public static void clearMountedRegistry() {
        CbcCannonMountRegistry.clearAll();
    }
}
