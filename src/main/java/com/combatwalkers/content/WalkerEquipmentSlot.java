package com.combatwalkers.content;

import com.combatwalkers.armament.contract.LoadRequirement;
import org.jetbrains.annotations.Nullable;

/**
 * Block-mounted combat-walker controllers. Each controller is a dedicated
 * block placed on the walker structure and reserves a fixed CPU / power-grid
 * load while installed.
 */
public enum WalkerEquipmentSlot {
    RADAR_CONTROLLER("combat_walker_radar_controller"),
    AUXILIARY_LOCK_CONTROLLER("combat_walker_auxiliary_lock_controller");

    public static final double CPU_LOAD = 5.0D;
    public static final double POWER_GRID_LOAD = 2.0D;

    private final String serializedName;

    WalkerEquipmentSlot(String serializedName) {
        this.serializedName = serializedName;
    }

    /** Stable NBT name; never renamed. */
    public String serializedName() {
        return serializedName;
    }

    public LoadRequirement loadRequirement() {
        return new LoadRequirement(CPU_LOAD, POWER_GRID_LOAD);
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
