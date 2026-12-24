package com.combatwalkers.content;

/**
 * Immutable attribute set carried by a combat walker core item.
 *
 * <p>The six attributes are, in display order:
 * health (stored as the walker's shield pool, the first layer that absorbs damage),
 * armor (the hull pool that is destroyed at zero), capacitance, heat, power grid and CPU.
 * Every attribute has a current value and a maximum. For a freshly built core, heat,
 * power grid load and CPU load start at zero; the core supplies the capacities.</p>
 */
public record CombatWalkerCoreProfile(
        double health, double maxHealth,
        double armor, double maxArmor,
        double capacitance, double maxCapacitance,
        double heat, double maxHeat,
        double powerGrid, double maxPowerGrid,
        double cpu, double maxCpu) {

    public CombatWalkerCoreProfile {
        maxHealth = requireMax(maxHealth, "maxHealth");
        maxArmor = requireMax(maxArmor, "maxArmor");
        maxCapacitance = requireMax(maxCapacitance, "maxCapacitance");
        maxHeat = requireMax(maxHeat, "maxHeat");
        maxPowerGrid = requireMax(maxPowerGrid, "maxPowerGrid");
        maxCpu = requireMax(maxCpu, "maxCpu");
        health = requireCurrent(health, maxHealth, "health");
        armor = requireCurrent(armor, maxArmor, "armor");
        capacitance = requireCurrent(capacitance, maxCapacitance, "capacitance");
        heat = requireCurrent(heat, maxHeat, "heat");
        powerGrid = requireCurrent(powerGrid, maxPowerGrid, "powerGrid");
        cpu = requireCurrent(cpu, maxCpu, "cpu");
    }

    /**
     * Builds a fresh core profile: health, armor and capacitance start full at their
     * maximum, while heat, power grid load and CPU load start at zero. Power grid
     * and CPU arguments are the capacities installed equipment may load onto.
     */
    public static CombatWalkerCoreProfile fresh(double health, double armor, double capacitance,
                                                double maxHeat, double maxPowerGrid, double maxCpu) {
        return new CombatWalkerCoreProfile(health, health, armor, armor, capacitance, capacitance,
                0.0D, maxHeat, 0.0D, maxPowerGrid, 0.0D, maxCpu);
    }

    private static double requireMax(double value, String name) {
        if (!Double.isFinite(value) || value <= 0.0D) {
            throw new IllegalArgumentException(name + " must be finite and positive: " + value);
        }
        return value;
    }

    private static double requireCurrent(double value, double maximum, String name) {
        if (!Double.isFinite(value) || value < 0.0D || value > maximum) {
            throw new IllegalArgumentException(name + " must be within [0, " + maximum + "]: " + value);
        }
        return value;
    }
}
