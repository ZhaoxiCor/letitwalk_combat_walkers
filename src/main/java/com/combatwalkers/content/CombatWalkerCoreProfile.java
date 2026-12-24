package com.combatwalkers.content;

/**
 * Immutable capacity profile carried by a combat walker core item.
 *
 * <p>A core only defines capacity ceilings: shield, armor, capacitance, heat,
 * power grid and CPU maxima, plus the highest allowed speed gear. It has no
 * current values and does not refill or replace the walker's current stats
 * when installed. {@code maxSpeedGear} uses the displayed one-based gear
 * numbering (1..5).</p>
 */
public record CombatWalkerCoreProfile(
        double maxHealth, double maxArmor, double maxCapacitance,
        double maxHeat, double maxPowerGrid, double maxCpu,
        int maxSpeedGear) {

    public CombatWalkerCoreProfile {
        maxHealth = requireMax(maxHealth, "maxHealth");
        maxArmor = requireMax(maxArmor, "maxArmor");
        maxCapacitance = requireMax(maxCapacitance, "maxCapacitance");
        maxHeat = requireMax(maxHeat, "maxHeat");
        maxPowerGrid = requireMax(maxPowerGrid, "maxPowerGrid");
        maxCpu = requireMax(maxCpu, "maxCpu");
        if (maxSpeedGear < CombatWalkerGear.DEFAULT_MAX_SPEED_GEAR
                || maxSpeedGear > CombatWalkerGear.ABSOLUTE_MAX_SPEED_GEAR) {
            throw new IllegalArgumentException("maxSpeedGear must be within 1.."
                    + CombatWalkerGear.ABSOLUTE_MAX_SPEED_GEAR + ": " + maxSpeedGear);
        }
    }

    public static CombatWalkerCoreProfile capacities(double maxHealth, double maxArmor, double maxCapacitance,
                                                     double maxHeat, double maxPowerGrid, double maxCpu,
                                                     int maxSpeedGear) {
        return new CombatWalkerCoreProfile(maxHealth, maxArmor, maxCapacitance,
                maxHeat, maxPowerGrid, maxCpu, maxSpeedGear);
    }

    private static double requireMax(double value, String name) {
        if (!Double.isFinite(value) || value <= 0.0D) {
            throw new IllegalArgumentException(name + " must be finite and positive: " + value);
        }
        return value;
    }

}
