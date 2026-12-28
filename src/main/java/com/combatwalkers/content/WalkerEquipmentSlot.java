package com.combatwalkers.content;

import com.combatwalkers.armament.contract.LoadRequirement;
import org.jetbrains.annotations.Nullable;

/**
 * Dedicated combat-walker equipment slots. Each slot accepts exactly one
 * matching controller item and reserves a fixed CPU / power-grid load while
 * installed.
 */
public enum WalkerEquipmentSlot {
    RADAR_CONTROLLER("radar_controller", 0),
    AUXILIARY_LOCK_CONTROLLER("auxiliary_lock_controller", 1);

    public static final double CPU_LOAD = 5.0D;
    public static final double POWER_GRID_LOAD = 2.0D;

    private final String serializedName;
    private final int containerIndex;

    WalkerEquipmentSlot(String serializedName, int containerIndex) {
        this.serializedName = serializedName;
        this.containerIndex = containerIndex;
    }

    /** Stable NBT name; never renamed. */
    public String serializedName() {
        return serializedName;
    }

    /** Position inside the controller Equipment page's two-slot container. */
    public int containerIndex() {
        return containerIndex;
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
