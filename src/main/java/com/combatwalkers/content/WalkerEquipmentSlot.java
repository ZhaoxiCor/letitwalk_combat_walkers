package com.combatwalkers.content;

import com.combatwalkers.armament.contract.LoadRequirement;
import org.jetbrains.annotations.Nullable;

/**
 * Block-mounted combat-walker equipment. Each entry is a dedicated block placed
 * on the walker structure and reserves a fixed CPU / power-grid load while
 * installed. Radar and auxiliary-lock controllers provide capability gates;
 * the six health-equipment entries are redstone-driven shield rechargers and
 * armor repairers whose energy costs, restore amounts and tiers are defined
 * here as the single source of truth.
 */
public enum WalkerEquipmentSlot {
    RADAR_CONTROLLER("combat_walker_radar_controller", "RadarControllerPos",
            5.0D, 2.0D, Effect.NONE, 0.0D, 0.0D),
    AUXILIARY_LOCK_CONTROLLER("combat_walker_auxiliary_lock_controller", "AuxiliaryLockControllerPos",
            5.0D, 2.0D, Effect.NONE, 0.0D, 0.0D),
    SMALL_SHIELD_RECHARGER("combat_walker_small_shield_recharger", "SmallShieldRechargerPos",
            5.0D, 2.0D, Effect.SHIELD_RECHARGER, 2.0D, 2.0D),
    MEDIUM_SHIELD_RECHARGER("combat_walker_medium_shield_recharger", "MediumShieldRechargerPos",
            10.0D, 4.0D, Effect.SHIELD_RECHARGER, 4.0D, 5.0D),
    LARGE_SHIELD_RECHARGER("combat_walker_large_shield_recharger", "LargeShieldRechargerPos",
            15.0D, 6.0D, Effect.SHIELD_RECHARGER, 7.0D, 10.0D),
    SMALL_ARMOR_REPAIRER("combat_walker_small_armor_repairer", "SmallArmorRepairerPos",
            2.0D, 5.0D, Effect.ARMOR_REPAIRER, 2.0D, 2.0D),
    MEDIUM_ARMOR_REPAIRER("combat_walker_medium_armor_repairer", "MediumArmorRepairerPos",
            4.0D, 10.0D, Effect.ARMOR_REPAIRER, 4.0D, 5.0D),
    LARGE_ARMOR_REPAIRER("combat_walker_large_armor_repairer", "LargeArmorRepairerPos",
            6.0D, 15.0D, Effect.ARMOR_REPAIRER, 7.0D, 10.0D);

    public enum Effect {
        NONE,
        SHIELD_RECHARGER,
        ARMOR_REPAIRER
    }

    private final String serializedName;
    private final String positionTag;
    private final double cpuLoad;
    private final double powerGridLoad;
    private final Effect effect;
    private final double energyCost;
    private final double restoreAmount;

    WalkerEquipmentSlot(String serializedName, String positionTag, double cpuLoad, double powerGridLoad,
                        Effect effect, double energyCost, double restoreAmount) {
        this.serializedName = serializedName;
        this.positionTag = positionTag;
        this.cpuLoad = cpuLoad;
        this.powerGridLoad = powerGridLoad;
        this.effect = effect;
        this.energyCost = energyCost;
        this.restoreAmount = restoreAmount;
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
        return effect != Effect.NONE;
    }

    public boolean isShieldRecharger() {
        return effect == Effect.SHIELD_RECHARGER;
    }

    public boolean isArmorRepairer() {
        return effect == Effect.ARMOR_REPAIRER;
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
