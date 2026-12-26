package com.combatwalkers.armament.contract;

/**
 * Capacity reserved while a station is installed and admitted. These are
 * allocation loads, not consumable energy spent by each shot.
 */
public record LoadRequirement(double cpu, double powerGrid) {
    public static final LoadRequirement NONE = new LoadRequirement(0.0D, 0.0D);

    public LoadRequirement {
        if (!Double.isFinite(cpu) || !Double.isFinite(powerGrid) || cpu < 0.0D || powerGrid < 0.0D) {
            throw new IllegalArgumentException("load requirement must be finite and non-negative");
        }
    }
}
