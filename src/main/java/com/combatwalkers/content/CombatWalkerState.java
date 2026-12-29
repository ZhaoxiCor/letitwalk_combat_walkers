package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * Persistent combat stats of a combat walker.
 *
 * Shield (shown as "护盾" in the controller) absorbs damage first and regenerates
 * on its own; armor takes the overflow and does not regenerate on its own.
 * Redstone-powered walker equipment can spend capacitance to restore shield
 * or armor while the walker is alive. Capacitance
 * recharges on its own at a slow base rate, or faster while a Combat Walker
 * Energy Proxy has prepaid boosted ticks with lava from an adjacent fluid
 * container. Firing training weapons spends capacitance and adds heat. Heat
 * dissipates every tick at a slow base rate, or faster while an energy proxy
 * has prepaid boosted ticks with water; production and dissipation are
 * concurrent. The proxy never consumes fluid when there is nothing to recharge
 * or cool.
 * Power grid and CPU are load resources
 * for future installed walker equipment: their current load starts at zero,
 * while the maximum is the capacity supplied by the walker or its core.
 *
 * <p>A controller without a core starts with full shield and armor (200 each),
 * other maxima and capacitance at 10, heat and loads at zero, and a maximum speed
 * gear of 1. Installing a core only changes the maxima and gear ceiling, leaving
 * current values untouched (over-cap values are clamped). Removing the core
 * resets every numeric value to these controller defaults.</p>
 */
public final class CombatWalkerState {
    public static final double DEFAULT_MAX_STAT = 10.0D;
    public static final double DEFAULT_MAX_ARMOR_AND_SHIELD = 200.0D;
    public static final double SHIELD_REGEN_PER_SECOND = 4.0D;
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
    /** Maximum prepaid boosted ticks an energy proxy may hold on a walker. */
    public static final int MAX_PREPAID_BOOST_TICKS = 5;
    /**
     * Version 2 changed power grid and CPU from static stats to load resources.
     * Version 3 introduced the 10-point controller baseline, capacity-only cores
     * and per-core speed-gear ceilings. Pre-version-3 saves migrate to the new
     * baseline; the walker core read hook re-applies an installed core's capacities.
     */
    public static final int CAPACITY_ONLY_CORES_VERSION = 3;
    /** Version 4 scales stock armor and shield pools while preserving damage. */
    public static final int STAT_MODEL_VERSION = 4;
    private static final String STAT_MODEL_TAG = "StatModelVersion";
    private static final String ENERGY_PROXY_POS_TAG = "EnergyProxyPos";
    private static final double SHIELD_REGEN_PER_TICK = SHIELD_REGEN_PER_SECOND / TICKS_PER_SECOND;
    private static final double EPSILON = 1.0E-9D;

    private double armor = DEFAULT_MAX_ARMOR_AND_SHIELD;
    private double maxArmor = DEFAULT_MAX_ARMOR_AND_SHIELD;
    private double shield = DEFAULT_MAX_ARMOR_AND_SHIELD;
    private double maxShield = DEFAULT_MAX_ARMOR_AND_SHIELD;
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
     * Prepaid boosted ticks granted by an energy proxy that already drained the
     * matching fluid. Each walker tick uses at most one tick of each kind and
     * only while the resource still needs work; never persisted.
     */
    private transient int lavaBoostTicks;
    private transient int waterBoostTicks;
    /**
     * The one energy proxy bound to this walker. Persisted so the limit survives
     * reloads; stale bindings are replaced when no live proxy occupies the slot.
     */
    @Nullable
    private BlockPos energyProxyPos;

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

    /**
     * Replaces admitted equipment loads with the coordinator's current
     * reservations. Derived from installed stations, never consumed per shot.
     *
     * @return true when either load changed
     */
    public boolean setLoadReservations(double cpuLoad, double powerGridLoad) {
        double nextCpu = Double.isFinite(cpuLoad) ? Math.max(0.0D, Math.min(cpuLoad, maxCpu)) : 0.0D;
        double nextGrid = Double.isFinite(powerGridLoad) ? Math.max(0.0D, Math.min(powerGridLoad, maxPowerGrid)) : 0.0D;
        boolean changed = Math.abs(cpu - nextCpu) > EPSILON || Math.abs(powerGrid - nextGrid) > EPSILON;
        cpu = nextCpu;
        powerGrid = nextGrid;
        return changed;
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
     * Adds shield, clamped to [0, maxShield]. A destroyed walker cannot be
     * restored. Used by shield recharger equipment and covered by the same
     * whole-cost energy payment immediately before the call.
     *
     * @return true if the shield value changed
     */
    public boolean addShield(double amount) {
        if (destroyed || !Double.isFinite(amount) || amount <= 0.0D) {
            return false;
        }
        double updated = Math.min(maxShield, shield + amount);
        if (maxShield - updated < EPSILON) {
            updated = maxShield;
        }
        if (Double.compare(shield, updated) == 0) {
            return false;
        }
        shield = updated;
        return true;
    }

    /**
     * Adds armor, clamped to [0, maxArmor]. A destroyed walker cannot be
     * repaired back to life. Used by armor repairer equipment after its energy
     * cost has been paid.
     *
     * @return true if the armor value changed
     */
    public boolean addArmor(double amount) {
        if (destroyed || !Double.isFinite(amount) || amount <= 0.0D) {
            return false;
        }
        double updated = Math.min(maxArmor, armor + amount);
        if (maxArmor - updated < EPSILON) {
            updated = maxArmor;
        }
        if (Double.compare(armor, updated) == 0) {
            return false;
        }
        armor = updated;
        return true;
    }

    /**
     * Spends capacitor charge for an operation such as firing a training weapon.
     * The whole cost must be available; a failed spend leaves the charge untouched.
     *
     * @return true if the full amount was spent
     */
    public boolean spendCapacitance(double amount) {
        if (destroyed || !Double.isFinite(amount) || amount < 0.0D) {
            return false;
        }
        if (amount == 0.0D) {
            return true;
        }
        if (capacitance + EPSILON < amount) {
            return false;
        }
        capacitance -= amount;
        if (capacitance < EPSILON) {
            capacitance = 0.0D;
        }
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

    public boolean hasLavaBoostCredit() {
        return lavaBoostTicks > 0;
    }

    public boolean hasWaterBoostCredit() {
        return waterBoostTicks > 0;
    }

    public int lavaBoostTicks() {
        return lavaBoostTicks;
    }

    public int waterBoostTicks() {
        return waterBoostTicks;
    }

    /**
     * Records boosted ticks paid for with lava drained by an energy proxy.
     * Prepayment is capped at {@link #MAX_PREPAID_BOOST_TICKS}.
     */
    public void grantLavaBoost(int ticks) {
        if (ticks > 0) {
            lavaBoostTicks = Math.min(MAX_PREPAID_BOOST_TICKS, lavaBoostTicks + ticks);
        }
    }

    /**
     * Records boosted ticks paid for with water drained by an energy proxy.
     */
    public void grantWaterBoost(int ticks) {
        if (ticks > 0) {
            waterBoostTicks = Math.min(MAX_PREPAID_BOOST_TICKS, waterBoostTicks + ticks);
        }
    }

    /**
     * Uses one prepaid lava tick only when the capacitor still needs charging.
     * Credits stay banked while the capacitor is full.
     *
     * @return true when this walker tick recharges at the boosted rate
     */
    public boolean useLavaBoostTick() {
        if (lavaBoostTicks <= 0 || !needsCapacitorCharge()) {
            return false;
        }
        lavaBoostTicks--;
        return true;
    }

    /**
     * Uses one prepaid water tick only when there is heat to dissipate. Credits
     * stay banked while heat is zero.
     *
     * @return true when this walker tick dissipates at the boosted rate
     */
    public boolean useWaterBoostTick() {
        if (waterBoostTicks <= 0 || !hasHeatToDissipate()) {
            return false;
        }
        waterBoostTicks--;
        return true;
    }

    @Nullable
    public BlockPos energyProxyPos() {
        return energyProxyPos;
    }

    public void setEnergyProxyPos(@Nullable BlockPos pos) {
        energyProxyPos = pos == null ? null : pos.immutable();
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
     * <p>Equivalent to {@link #hurt(double, double, double)} with both
     * multipliers at 1.0 (no equipment reduction).</p>
     *
     * @return true if damage was applied
     */
    public boolean hurt(double amount) {
        return hurt(amount, 1.0D, 1.0D);
    }

    /**
     * Applies damage with separate equipment multipliers for the shield and
     * armor pools. The shield multiplier scales the incoming hit entering the
     * shield layer; whatever overflows then has the armor multiplier applied
     * before it is removed from armor. With no shield, the armor multiplier
     * applies to the whole hit. Multipliers are clamped to [0, 1] and multiple
     * equipment reductions are already multiplied together by the caller.
     *
     * @param shieldDamageMultiplier multiplier applied to damage entering the shield pool
     * @param armorDamageMultiplier  multiplier applied to overflow reaching armor
     * @return true if damage was applied
     */
    public boolean hurt(double amount, double shieldDamageMultiplier, double armorDamageMultiplier) {
        if (destroyed || !Double.isFinite(amount) || amount <= 0.0D) {
            return false;
        }
        double shieldMultiplier = WalkerDamageReduction.sanitizeMultiplier(shieldDamageMultiplier);
        double armorMultiplier = WalkerDamageReduction.sanitizeMultiplier(armorDamageMultiplier);
        double remaining = amount;
        if (shield > 0.0D) {
            double shieldIncoming = remaining * shieldMultiplier;
            double absorbed = Math.min(shield, shieldIncoming);
            shield -= absorbed;
            remaining = Math.max(0.0D, shieldIncoming - absorbed);
            if (shield < EPSILON) {
                shield = 0.0D;
            }
        }
        if (remaining > 0.0D) {
            double armorIncoming = remaining * armorMultiplier;
            armor -= armorIncoming;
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
        this.maxArmor = DEFAULT_MAX_ARMOR_AND_SHIELD;
        this.maxShield = DEFAULT_MAX_ARMOR_AND_SHIELD;
        this.maxCapacitance = DEFAULT_MAX_STAT;
        this.maxHeat = DEFAULT_MAX_STAT;
        this.maxPowerGrid = DEFAULT_MAX_STAT;
        this.maxCpu = DEFAULT_MAX_STAT;
        this.maxSpeedGear = CombatWalkerGear.DEFAULT_MAX_SPEED_GEAR;
        this.armor = maxArmor;
        this.shield = maxShield;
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
        this.maxShield = Math.max(DEFAULT_MAX_ARMOR_AND_SHIELD, profile.maxHealth());
        this.maxArmor = Math.max(DEFAULT_MAX_ARMOR_AND_SHIELD, profile.maxArmor());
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
     * Advances one server tick of passive shield regeneration.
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
        if (energyProxyPos != null) {
            tag.putLong(ENERGY_PROXY_POS_TAG, energyProxyPos.asLong());
        } else {
            tag.remove(ENERGY_PROXY_POS_TAG);
        }
        return tag;
    }

    public static CombatWalkerState load(CompoundTag tag) {
        CombatWalkerState state = new CombatWalkerState();
        int modelVersion = tag.getInt(STAT_MODEL_TAG);
        if (modelVersion < CAPACITY_ONLY_CORES_VERSION) {
            state.constructionMode = !tag.contains("ConstructionMode") || tag.getBoolean("ConstructionMode");
            return state;
        }
        double defaultPool = modelVersion == 3 ? 10.0D : DEFAULT_MAX_ARMOR_AND_SHIELD;
        state.maxArmor = readMax(tag, "MaxArmor", defaultPool);
        state.maxShield = readMax(tag, "MaxShield", defaultPool);
        state.maxCapacitance = readMax(tag, "MaxCapacitance", DEFAULT_MAX_STAT);
        state.maxCpu = readMax(tag, "MaxCpu", DEFAULT_MAX_STAT);
        state.maxPowerGrid = readMax(tag, "MaxPowerGrid", DEFAULT_MAX_STAT);
        state.maxHeat = readMax(tag, "MaxHeat", DEFAULT_MAX_STAT);
        state.maxSpeedGear = CombatWalkerGear.sanitizeMaxSpeedGear(
                tag.contains("MaxSpeedGear") ? tag.getInt("MaxSpeedGear")
                        : CombatWalkerGear.DEFAULT_MAX_SPEED_GEAR);
        state.armor = readClamped(tag, "Armor", state.maxArmor, state.maxArmor);
        state.shield = readClamped(tag, "Shield", state.maxShield, state.maxShield);
        if (modelVersion == 3 && state.hasStockV3Capacities()) {
            state.armor *= 20.0D;
            state.maxArmor *= 20.0D;
            state.shield *= 20.0D;
            state.maxShield *= 20.0D;
        }
        state.capacitance = readClamped(tag, "Capacitance", state.maxCapacitance, state.maxCapacitance);
        state.cpu = readClamped(tag, "Cpu", state.maxCpu, 0.0D);
        state.powerGrid = readClamped(tag, "PowerGrid", state.maxPowerGrid, 0.0D);
        state.heat = readClamped(tag, "Heat", state.maxHeat, 0.0D);
        state.constructionMode = !tag.contains("ConstructionMode") || tag.getBoolean("ConstructionMode");
        state.destroyed = tag.getBoolean("Destroyed") || state.armor <= 0.0D;
        if (tag.contains(ENERGY_PROXY_POS_TAG)) {
            state.energyProxyPos = BlockPos.of(tag.getLong(ENERGY_PROXY_POS_TAG));
        }
        if (state.destroyed) {
            state.armor = 0.0D;
            state.shield = 0.0D;
        }
        return state;
    }

    // Only migrate the shipped v3 pairs. Keep custom capacities as saved.
    private boolean hasStockV3Capacities() {
        return (maxArmor == 10 && maxShield == 10)  // Controller
                || (maxArmor == 12 && maxShield == 16)  // Light
                || (maxArmor == 20 && maxShield == 20)  // Standard
                || (maxArmor == 40 && maxShield == 32)  // Heavy
                || (maxArmor == 10 && maxShield == 14); // Experimental
    }

    private static double readMax(CompoundTag tag, String key, double fallback) {
        double value = tag.contains(key) ? tag.getDouble(key) : fallback;
        return Double.isFinite(value) && value > 0.0D ? value : fallback;
    }

    private static double readClamped(CompoundTag tag, String key, double maximum, double fallback) {
        double value = tag.contains(key) ? tag.getDouble(key) : fallback;
        if (!Double.isFinite(value)) {
            return fallback;
        }
        return Math.max(0.0D, Math.min(maximum, value));
    }
}
