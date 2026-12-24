package com.combatwalkers.content;

import net.minecraft.nbt.CompoundTag;

/**
 * Persistent combat stats of a combat walker.
 *
 * Shield (shown as "护盾" in the controller) absorbs damage first and regenerates
 * on its own; armor takes the overflow and never regenerates. Capacitance is
 * reserved for future walker armaments. Power grid and CPU are load resources
 * for future installed walker equipment: their current load starts at zero,
 * while the maximum is the capacity supplied by the walker or its core.
 *
 * <p>A controller without a core starts at 10.0 for every maximum, with shield,
 * armor and capacitance full (10.0), heat and loads at zero, and a maximum speed
 * gear of 1. Installing a core only changes the maxima and gear ceiling, leaving
 * current values untouched (over-cap values are clamped). Removing the core
 * resets every numeric value to these controller defaults.</p>
 */
public final class CombatWalkerState {
    public static final double DEFAULT_MAX_STAT = 10.0D;
    public static final double SHIELD_REGEN_PER_SECOND = 0.2D;
    public static final double HEAT_COOL_PER_SECOND = 1.0D;
    public static final double GALLOP_HEAT_PER_SECOND = 0.75D;
    public static final double DASH_HEAT_FACTOR = 0.2D;
    public static final int TICKS_PER_SECOND = 20;
    /**
     * Version 2 changed power grid and CPU from static stats to load resources.
     * Version 3 introduced the 10-point controller baseline, capacity-only cores
     * and per-core speed-gear ceilings. Pre-version-3 saves migrate to the new
     * baseline; the walker core read hook re-applies an installed core's capacities.
     */
    public static final int STAT_MODEL_VERSION = 3;
    private static final String STAT_MODEL_TAG = "StatModelVersion";
    private static final double SHIELD_REGEN_PER_TICK = SHIELD_REGEN_PER_SECOND / TICKS_PER_SECOND;
    private static final double EPSILON = 1.0E-9D;

    private double armor = DEFAULT_MAX_STAT;
    private double maxArmor = DEFAULT_MAX_STAT;
    private double shield = DEFAULT_MAX_STAT;
    private double maxShield = DEFAULT_MAX_STAT;
    private double capacitance = DEFAULT_MAX_STAT;
    private double maxCapacitance = DEFAULT_MAX_STAT;
    private double cpu = 0.0D;
    private double maxCpu = DEFAULT_MAX_STAT;
    private double powerGrid = 0.0D;
    private double maxPowerGrid = DEFAULT_MAX_STAT;
    private double heat = 0.0D;
    private double maxHeat = DEFAULT_MAX_STAT;
    private int maxSpeedGear = CombatWalkerGear.DEFAULT_MAX_SPEED_GEAR;
    private boolean constructionMode = true;
    private boolean destroyed;

    public double armor() {
        return armor;
    }

    public double maxArmor() {
        return maxArmor;
    }

    public double shield() {
        return shield;
    }

    public double maxShield() {
        return maxShield;
    }

    public double capacitance() {
        return capacitance;
    }

    public double maxCapacitance() {
        return maxCapacitance;
    }

    public double cpu() {
        return cpu;
    }

    public double maxCpu() {
        return maxCpu;
    }

    public double powerGrid() {
        return powerGrid;
    }

    public double maxPowerGrid() {
        return maxPowerGrid;
    }

    public double heat() {
        return heat;
    }

    public double maxHeat() {
        return maxHeat;
    }

    /**
     * Highest allowed displayed speed gear (one-based, 1..5).
     */
    public int maxSpeedGear() {
        return maxSpeedGear;
    }

    /**
     * Sets heat, clamped to [0, maxHeat].
     *
     * @return true if the value changed
     */
    public boolean setHeat(double value) {
        if (!Double.isFinite(value)) {
            return false;
        }
        double clamped = Math.max(0.0D, Math.min(maxHeat, value));
        if (Double.compare(heat, clamped) == 0) {
            return false;
        }
        heat = clamped;
        return true;
    }

    /**
     * Adds (or removes, for negative amounts) heat, clamped to [0, maxHeat].
     *
     * @return true if the value changed
     */
    public boolean addHeat(double amount) {
        return Double.isFinite(amount) && setHeat(heat + amount);
    }

    public boolean isDestroyed() {
        return destroyed;
    }

    /**
     * Construction mode defaults to ON: walker blocks can be broken normally and
     * armor/shield take no damage. When OFF the walker is "alive": its blocks are
     * protected and explosion/projectile/attack damage applies to armor/shield.
     */
    public boolean isConstructionMode() {
        return constructionMode;
    }

    public boolean setConstructionMode(boolean value) {
        if (constructionMode == value) {
            return false;
        }
        constructionMode = value;
        return true;
    }

    /**
     * Applies damage: shield absorbs first, overflow goes to armor.
     * Armor reaching zero destroys the walker.
     *
     * @return true if damage was applied
     */
    public boolean hurt(double amount) {
        if (destroyed || !Double.isFinite(amount) || amount <= 0.0D) {
            return false;
        }
        double remaining = amount;
        if (shield > 0.0D) {
            double absorbed = Math.min(shield, remaining);
            shield -= absorbed;
            remaining -= absorbed;
            if (shield < EPSILON) {
                shield = 0.0D;
            }
        }
        if (remaining > 0.0D) {
            armor -= remaining;
            if (armor <= EPSILON) {
                armor = 0.0D;
                shield = 0.0D;
                destroyed = true;
            }
        }
        return true;
    }

    /**
     * Advances one server tick of heat: cools by 1 per second by default, or
     * builds 0.75 per second while the walker is galloping.
     */
    public void tickHeat(boolean galloping) {
        if (destroyed) {
            return;
        }
        if (galloping) {
            addHeat(GALLOP_HEAT_PER_SECOND / TICKS_PER_SECOND);
        } else {
            addHeat(-HEAT_COOL_PER_SECOND / TICKS_PER_SECOND);
        }
    }

    /**
     * Adds heat for a released jump or dash / jet burst:
     * charge fraction * max heat * 0.2.
     */
    public void addBurstHeat(double chargeFraction) {
        if (destroyed || !Double.isFinite(chargeFraction) || chargeFraction <= 0.0D) {
            return;
        }
        double charge = Math.min(1.0D, chargeFraction);
        addHeat(charge * maxHeat * DASH_HEAT_FACTOR);
    }

    /**
     * Restores every numeric value (current and maximum) plus the speed-gear
     * ceiling to the controller's initial values. Construction mode is a mode,
     * not a numeric stat, and is preserved.
     */
    public void resetToControllerDefaults() {
        this.maxArmor = DEFAULT_MAX_STAT;
        this.maxShield = DEFAULT_MAX_STAT;
        this.maxCapacitance = DEFAULT_MAX_STAT;
        this.maxHeat = DEFAULT_MAX_STAT;
        this.maxPowerGrid = DEFAULT_MAX_STAT;
        this.maxCpu = DEFAULT_MAX_STAT;
        this.maxSpeedGear = CombatWalkerGear.DEFAULT_MAX_SPEED_GEAR;
        this.armor = DEFAULT_MAX_STAT;
        this.shield = DEFAULT_MAX_STAT;
        this.capacitance = DEFAULT_MAX_STAT;
        this.heat = 0.0D;
        this.powerGrid = 0.0D;
        this.cpu = 0.0D;
        this.destroyed = false;
    }

    /**
     * Installs a core: only maxima and the allowed speed gear are raised to the
     * core's capacities (never below the controller baseline). Current shield,
     * armor, capacitance, heat and loads are not refilled or otherwise changed,
     * except that a current value above a newly lowered maximum is clamped.
     */
    public void installCoreProfile(CombatWalkerCoreProfile profile) {
        this.maxShield = Math.max(DEFAULT_MAX_STAT, profile.maxHealth());
        this.maxArmor = Math.max(DEFAULT_MAX_STAT, profile.maxArmor());
        this.maxCapacitance = Math.max(DEFAULT_MAX_STAT, profile.maxCapacitance());
        this.maxHeat = Math.max(DEFAULT_MAX_STAT, profile.maxHeat());
        this.maxPowerGrid = Math.max(DEFAULT_MAX_STAT, profile.maxPowerGrid());
        this.maxCpu = Math.max(DEFAULT_MAX_STAT, profile.maxCpu());
        this.maxSpeedGear = CombatWalkerGear.sanitizeMaxSpeedGear(profile.maxSpeedGear());
        this.shield = Math.min(this.shield, this.maxShield);
        this.armor = Math.min(this.armor, this.maxArmor);
        this.capacitance = Math.min(this.capacitance, this.maxCapacitance);
        this.heat = Math.min(this.heat, this.maxHeat);
        this.powerGrid = Math.min(this.powerGrid, this.maxPowerGrid);
        this.cpu = Math.min(this.cpu, this.maxCpu);
        if (this.destroyed) {
            this.armor = 0.0D;
            this.shield = 0.0D;
        }
    }

    /**
     * Advances one server tick of shield regeneration (0.2 per second).
     */
    public void tickRegen() {
        if (destroyed || shield >= maxShield) {
            return;
        }
        shield += SHIELD_REGEN_PER_TICK;
        if (maxShield - shield < EPSILON) {
            shield = maxShield;
        }
    }

    public CompoundTag save(CompoundTag tag) {
        tag.putDouble("Armor", armor);
        tag.putDouble("MaxArmor", maxArmor);
        tag.putDouble("Shield", shield);
        tag.putDouble("MaxShield", maxShield);
        tag.putDouble("Capacitance", capacitance);
        tag.putDouble("MaxCapacitance", maxCapacitance);
        tag.putDouble("Cpu", cpu);
        tag.putDouble("MaxCpu", maxCpu);
        tag.putDouble("PowerGrid", powerGrid);
        tag.putDouble("MaxPowerGrid", maxPowerGrid);
        tag.putDouble("Heat", heat);
        tag.putDouble("MaxHeat", maxHeat);
        tag.putInt("MaxSpeedGear", maxSpeedGear);
        tag.putBoolean("ConstructionMode", constructionMode);
        tag.putBoolean("Destroyed", destroyed);
        tag.putInt(STAT_MODEL_TAG, STAT_MODEL_VERSION);
        return tag;
    }

    public static CombatWalkerState load(CompoundTag tag) {
        CombatWalkerState state = new CombatWalkerState();
        state.maxArmor = readMax(tag, "MaxArmor");
        state.maxShield = readMax(tag, "MaxShield");
        state.maxCapacitance = readMax(tag, "MaxCapacitance");
        state.maxCpu = readMax(tag, "MaxCpu");
        state.maxPowerGrid = readMax(tag, "MaxPowerGrid");
        state.maxHeat = readMax(tag, "MaxHeat");
        int modelVersion = tag.getInt(STAT_MODEL_TAG);
        if (modelVersion < STAT_MODEL_VERSION) {
            state.resetToControllerDefaults();
            state.constructionMode = !tag.contains("ConstructionMode") || tag.getBoolean("ConstructionMode");
            return state;
        }
        state.maxSpeedGear = CombatWalkerGear.sanitizeMaxSpeedGear(
                tag.contains("MaxSpeedGear") ? tag.getInt("MaxSpeedGear")
                        : CombatWalkerGear.DEFAULT_MAX_SPEED_GEAR);
        state.armor = readClamped(tag, "Armor", state.maxArmor, state.maxArmor);
        state.shield = readClamped(tag, "Shield", state.maxShield, state.maxShield);
        state.capacitance = readClamped(tag, "Capacitance", state.maxCapacitance, state.maxCapacitance);
        state.cpu = readClamped(tag, "Cpu", state.maxCpu, 0.0D);
        state.powerGrid = readClamped(tag, "PowerGrid", state.maxPowerGrid, 0.0D);
        state.heat = readClamped(tag, "Heat", state.maxHeat, 0.0D);
        state.constructionMode = !tag.contains("ConstructionMode") || tag.getBoolean("ConstructionMode");
        state.destroyed = tag.getBoolean("Destroyed") || state.armor <= 0.0D;
        if (state.destroyed) {
            state.armor = 0.0D;
            state.shield = 0.0D;
        }
        return state;
    }

    private static double readMax(CompoundTag tag, String key) {
        double value = tag.contains(key) ? tag.getDouble(key) : DEFAULT_MAX_STAT;
        return Double.isFinite(value) && value > 0.0D ? value : DEFAULT_MAX_STAT;
    }

    private static double readClamped(CompoundTag tag, String key, double maximum, double fallback) {
        double value = tag.contains(key) ? tag.getDouble(key) : fallback;
        if (!Double.isFinite(value)) {
            return fallback;
        }
        return Math.max(0.0D, Math.min(maximum, value));
    }
}
