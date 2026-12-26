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
        double usedCpu = 0.0D;
        double usedGrid = 0.0D;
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
