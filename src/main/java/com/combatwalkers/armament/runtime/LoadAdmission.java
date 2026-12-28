package com.combatwalkers.armament.runtime;

import com.combatwalkers.armament.contract.LoadRequirement;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.WeaponStation;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deterministic capacity admission shared by the walker runtime and focused
 * tests. Denied stations reserve nothing and are not authorized to fire.
 */
public final class LoadAdmission {
    public record Result(Map<StationId, Boolean> admitted, double cpu, double powerGrid) {
        public boolean isAdmitted(StationId id) {
            return Boolean.TRUE.equals(admitted.get(id));
        }
    }

    private LoadAdmission() {
    }

    public static Result evaluate(Iterable<WeaponStation> stations, double maxCpu, double maxPowerGrid) {
        return evaluateReserving(stations, 0.0D, 0.0D, maxCpu, maxPowerGrid);
    }

    /**
     * Admits weapon stations after pre-committed equipment loads. Installed
     * walker controllers reserve their CPU / power-grid cost first; weapon
     * stations are then admitted greedily from the remaining budget. The
     * returned loads include both the reserved equipment and admitted stations.
     */
    public static Result evaluateReserving(Iterable<WeaponStation> stations,
                                           double reservedCpu, double reservedPowerGrid,
                                           double maxCpu, double maxPowerGrid) {
        double usedCpu = Double.isFinite(reservedCpu) ? Math.max(0.0D, reservedCpu) : 0.0D;
        double usedGrid = Double.isFinite(reservedPowerGrid) ? Math.max(0.0D, reservedPowerGrid) : 0.0D;
        Map<StationId, Boolean> admitted = new LinkedHashMap<>();
        for (WeaponStation station : stations) {
            LoadRequirement need = station.loadRequirement();
            boolean fits = usedCpu + need.cpu() <= maxCpu + 1.0E-9D
                    && usedGrid + need.powerGrid() <= maxPowerGrid + 1.0E-9D;
            admitted.put(station.descriptor().id(), fits);
            if (fits) {
                usedCpu += need.cpu();
                usedGrid += need.powerGrid();
            }
        }
        return new Result(Map.copyOf(admitted), usedCpu, usedGrid);
    }
}
