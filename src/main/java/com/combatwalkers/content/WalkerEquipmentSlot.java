package com.combatwalkers.content;

import com.combatwalkers.armament.contract.LoadRequirement;
import org.jetbrains.annotations.Nullable;

/**
 * Block-mounted combat-walker equipment. Each entry is a dedicated block placed
 * on the walker structure and reserves a fixed CPU / power-grid load while
 * installed. Radar and auxiliary-lock controllers provide capability gates;
 * the six health-equipment entries are redstone-driven shield rechargers and
 * armor repairers; the four amplifier entries reduce incoming shield or armor
 * damage. Energy costs, restore amounts, cycle lengths and damage reductions
 * are defined here as the single source of truth.
 */
public enum WalkerEquipmentSlot {
    RADAR_CONTROLLER("combat_walker_radar_controller", "RadarControllerPos",
            5.0D, 2.0D, Effect.NONE, 0.0D, 0.0D, 0, 0.0D),
    AUXILIARY_LOCK_CONTROLLER("combat_walker_auxiliary_lock_controller", "AuxiliaryLockControllerPos",
            5.0D, 2.0D, Effect.NONE, 0.0D, 0.0D, 0, 0.0D),
    SMALL_SHIELD_RECHARGER("combat_walker_small_shield_recharger", "SmallShieldRechargerPos",
            5.0D, 2.0D, Effect.SHIELD_RECHARGER, 2.0D, 2.0D, WalkerHealthEquipment.COOLDOWN_TICKS, 0.0D),
    MEDIUM_SHIELD_RECHARGER("combat_walker_medium_shield_recharger", "MediumShieldRechargerPos",
            10.0D, 4.0D, Effect.SHIELD_RECHARGER, 4.0D, 5.0D, WalkerHealthEquipment.COOLDOWN_TICKS, 0.0D),
    LARGE_SHIELD_RECHARGER("combat_walker_large_shield_recharger", "LargeShieldRechargerPos",
            15.0D, 6.0D, Effect.SHIELD_RECHARGER, 7.0D, 10.0D, WalkerHealthEquipment.COOLDOWN_TICKS, 0.0D),
    SMALL_ARMOR_REPAIRER("combat_walker_small_armor_repairer", "SmallArmorRepairerPos",
            2.0D, 5.0D, Effect.ARMOR_REPAIRER, 2.0D, 2.0D, WalkerHealthEquipment.COOLDOWN_TICKS, 0.0D),
    MEDIUM_ARMOR_REPAIRER("combat_walker_medium_armor_repairer", "MediumArmorRepairerPos",
            4.0D, 10.0D, Effect.ARMOR_REPAIRER, 4.0D, 5.0D, WalkerHealthEquipment.COOLDOWN_TICKS, 0.0D),
    LARGE_ARMOR_REPAIRER("combat_walker_large_armor_repairer", "LargeArmorRepairerPos",
            6.0D, 15.0D, Effect.ARMOR_REPAIRER, 7.0D, 10.0D, WalkerHealthEquipment.COOLDOWN_TICKS, 0.0D),
    // Redstone-triggered amplifiers: powered activation pays 2 energy and
    // grants a 25% damage reduction on one pool for 100 ticks (5 seconds).
    ADAPTIVE_SHIELD_AMPLIFIER("combat_walker_adaptive_shield_amplifier", "AdaptiveShieldAmplifierPos",
            2.0D, 1.0D, Effect.SHIELD_AMPLIFIER, 2.0D, 0.0D, 100, 0.25D),
    REACTIVE_ARMOR_AMPLIFIER("combat_walker_reactive_armor_amplifier", "ReactiveArmorAmplifierPos",
            1.0D, 1.0D, Effect.ARMOR_AMPLIFIER, 2.0D, 0.0D, 100, 0.25D),
    // Passive amplifiers: permanent 10% reduction on one pool while installed.
    SELF_TUNING_SHIELD_MASK("combat_walker_self_tuning_shield_mask", "SelfTuningShieldMaskPos",
            2.0D, 1.0D, Effect.SHIELD_AMPLIFIER, 0.0D, 0.0D, 0, 0.10D),
    VOLTAGE_NANOFILM("combat_walker_voltage_nanofilm", "VoltageNanofilmPos",
            1.0D, 1.0D, Effect.ARMOR_AMPLIFIER, 0.0D, 0.0D, 0, 0.10D);

    public enum Effect {
        NONE,
        SHIELD_RECHARGER,
        ARMOR_REPAIRER,
        SHIELD_AMPLIFIER,
        ARMOR_AMPLIFIER
    }

    private final String serializedName;
    private final String positionTag;
    private final double cpuLoad;
    private final double powerGridLoad;
    private final Effect effect;
    private final double energyCost;
    private final double restoreAmount;
    private final int durationTicks;
    private final double damageReduction;

    WalkerEquipmentSlot(String serializedName, String positionTag, double cpuLoad, double powerGridLoad,
                        Effect effect, double energyCost, double restoreAmount,
                        int durationTicks, double damageReduction) {
        this.serializedName = serializedName;
        this.positionTag = positionTag;
        this.cpuLoad = cpuLoad;
        this.powerGridLoad = powerGridLoad;
        this.effect = effect;
        this.energyCost = energyCost;
        this.restoreAmount = restoreAmount;
        this.durationTicks = durationTicks;
        this.damageReduction = damageReduction;
    }

    /** Stable NBT name; never renamed. */
    public String serializedName() {
        return serializedName;
    }

    /** Stable core-NBT key holding this equipment's installed block position. */
    public String positionTag() {
        return positionTag;
    }

    /** Stable core-NBT key holding this health equipment's remaining cooldown. */
    public String cooldownTag() {
        return "Cooldown_" + serializedName;
    }

    public double cpuLoad() {
        return cpuLoad;
    }

    public double powerGridLoad() {
        return powerGridLoad;
    }

    public LoadRequirement loadRequirement() {
        return new LoadRequirement(cpuLoad, powerGridLoad);
    }

    public Effect effect() {
        return effect;
    }

    public boolean isHealthEquipment() {
        return effect == Effect.SHIELD_RECHARGER || effect == Effect.ARMOR_REPAIRER;
    }

    public boolean isShieldRecharger() {
        return effect == Effect.SHIELD_RECHARGER;
    }

    public boolean isArmorRepairer() {
        return effect == Effect.ARMOR_REPAIRER;
    }

    /** Shield or armor damage-reduction equipment (active or passive). */
    public boolean isAmplifier() {
        return effect == Effect.SHIELD_AMPLIFIER || effect == Effect.ARMOR_AMPLIFIER;
    }

    public boolean isShieldAmplifier() {
        return effect == Effect.SHIELD_AMPLIFIER;
    }

    public boolean isArmorAmplifier() {
        return effect == Effect.ARMOR_AMPLIFIER;
    }

    /** Redstone-triggered amplifier with a paid, timed damage-reduction cycle. */
    public boolean isRedstoneAmplifier() {
        return isAmplifier() && durationTicks > 0;
    }

    /** Always-on amplifier that needs no redstone, energy or cooldown. */
    public boolean isPassiveAmplifier() {
        return isAmplifier() && durationTicks == 0;
    }

    /**
     * Slots whose per-slot timer is persisted and advanced every server tick:
     * rechargers/repairers (40 tick cycles) and redstone amplifiers (100 tick
     * benefit windows).
     */
    public boolean isCyclicEquipment() {
        return isHealthEquipment() || isRedstoneAmplifier();
    }

    /** Length of one timer cycle in ticks, or zero for non-cyclic slots. */
    public int cycleTicks() {
        return isCyclicEquipment() ? durationTicks : 0;
    }

    /** Duration of an amplifier's damage reduction in ticks; zero for passive slots. */
    public int durationTicks() {
        return durationTicks;
    }

    /** Fraction of damage removed from this slot's protected pool, in [0, 1]. */
    public double damageReduction() {
        return damageReduction;
    }

    /** Capacitor charge consumed by one completed activation. */
    public double energyCost() {
        return energyCost;
    }

    /** Shield or armor restored by one completed activation. */
    public double restoreAmount() {
        return restoreAmount;
    }

    @Nullable
    public static WalkerEquipmentSlot byName(@Nullable String serializedName) {
        if (serializedName == null) {
            return null;
        }
        for (WalkerEquipmentSlot slot : values()) {
            if (slot.serializedName.equals(serializedName)) {
                return slot;
            }
        }
        return null;
    }
}
