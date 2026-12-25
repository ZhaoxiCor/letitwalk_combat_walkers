package com.combatwalkers.content;

import net.minecraft.nbt.CompoundTag;

/**
 * Persistent combat stats of a combat walker.
 *
 * Shield (shown as "护盾" in the controller) absorbs damage first and regenerates
 * on its own; armor takes the overflow and never regenerates. Capacitance
 * recharges on its own at a slow base rate, or faster while a Combat Walker
 * Energy Proxy supplies lava from an adjacent fluid container. Heat dissipates
 * at a slow base rate, or faster while an energy proxy supplies water; the
 * proxy never consumes fluid when there is nothing to recharge or cool.
 * Power grid and CPU are load resources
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
    /** Capacitor recharge per second without lava supplied by an energy proxy. */
    public static final double BASE_CAPACITOR_RECHARGE_PER_SECOND = 0.1D;
    /** Capacitor recharge per second while an energy proxy supplies lava. */
    public static final double BOOSTED_CAPACITOR_RECHARGE_PER_SECOND = 1.0D;
    /** Heat dissipation per second without water supplied by an energy proxy. */
    public static final double BASE_HEAT_DISSIPATION_PER_SECOND = 0.1D;
    /** Heat dissipation per second while an energy proxy supplies water. */
    public static final double BOOSTED_HEAT_DISSIPATION_PER_SECOND = 1.0D;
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
    /**
     * Transient offers set by an energy proxy that already drained the matching
     * fluid. They are applied by the walker's own next tick and never persisted.
     */
    private transient long lavaBoostValidUntil = Long.MIN_VALUE;
    private transient long waterBoostValidUntil = Long.MIN_VALUE;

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

    /**
     * Adds (or removes, for negative amounts) capacitance, clamped to
     * [0, maxCapacitance].
     *
     * @return true if the value changed
     */
    public boolean addCapacitance(double amount) {
        if (destroyed || !Double.isFinite(amount)) {
            return false;
        }
        double updated = Math.max(0.0D, Math.min(maxCapacitance, capacitance + amount));
        if (maxCapacitance - updated < EPSILON) {
            updated = maxCapacitance;
        }
        if (Double.compare(capacitance, updated) == 0) {
            return false;
        }
        capacitance = updated;
        return true;
    }

    /**
     * @return true when the capacitor is below its maximum and can accept a recharge
     */
    public boolean needsCapacitorCharge() {
        return !destroyed && capacitance < maxCapacitance - EPSILON;
    }

    /**
     * @return true when there is heat left to dissipate
     */
    public boolean hasHeatToDissipate() {
        return !destroyed && heat > 0.0D;
    }

    public boolean hasPendingLavaBoost(long gameTime) {
        return lavaBoostValidUntil >= gameTime;
    }

    public boolean hasPendingWaterBoost(long gameTime) {
        return waterBoostValidUntil >= gameTime;
    }

    /**
     * Records that an energy proxy drained lava for this walker. The offer is
     * valid for the current tick and the immediately following tick so it is
     * applied exactly once regardless of block-entity tick order.
     */
    public void offerLavaBoost(long gameTime) {
        lavaBoostValidUntil = gameTime + 1L;
    }

    /**
     * Records that an energy proxy drained water for this walker.
     *
     * @see #offerLavaBoost(long)
     */
    public void offerWaterBoost(long gameTime) {
        waterBoostValidUntil = gameTime + 1L;
    }

    /**
     * @return true if a lava boost was pending and is now consumed by this tick
     */
    public boolean consumeLavaBoost(long gameTime) {
        if (lavaBoostValidUntil < gameTime) {
            lavaBoostValidUntil = Long.MIN_VALUE;
            return false;
        }
        lavaBoostValidUntil = Long.MIN_VALUE;
        return true;
    }

    /**
     * @return true if a water boost was pending and is now consumed by this tick
     */
    public boolean consumeWaterBoost(long gameTime) {
        if (waterBoostValidUntil < gameTime) {
            waterBoostValidUntil = Long.MIN_VALUE;
            return false;
        }
        waterBoostValidUntil = Long.MIN_VALUE;
        return true;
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
     * Advances one server tick of heat. Heat always dissipates while present:
     * 0.1 per second by default, or 1 per second while an energy proxy supplies
     * water. Galloping additionally builds 0.75 per second.
     */
    public void tickHeat(boolean galloping, boolean waterSupplied) {
        if (destroyed) {
            return;
        }
        double dissipation = waterSupplied
                ? BOOSTED_HEAT_DISSIPATION_PER_SECOND
                : BASE_HEAT_DISSIPATION_PER_SECOND;
        addHeat(-dissipation / TICKS_PER_SECOND);
        if (galloping) {
            addHeat(GALLOP_HEAT_PER_SECOND / TICKS_PER_SECOND);
        }
    }

    /**
     * Advances one server tick of capacitor recharge: 0.1 per second by default,
     * or 1 per second while an energy proxy supplies lava.
     */
    public void tickCapacitorRecharge(boolean lavaSupplied) {
        if (destroyed) {
            return;
        }
        double rate = lavaSupplied
                ? BOOSTED_CAPACITOR_RECHARGE_PER_SECOND
                : BASE_CAPACITOR_RECHARGE_PER_SECOND;
        addCapacitance(rate / TICKS_PER_SECOND);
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
