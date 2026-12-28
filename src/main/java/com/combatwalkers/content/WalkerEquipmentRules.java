package com.combatwalkers.content;

import com.combatwalkers.armament.contract.LoadRequirement;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Single read-only gate for controller-provided walker capabilities and their
 * CPU / power-grid reservation. Missing equipment returns false / zero load.
 */
public final class WalkerEquipmentRules {
    private WalkerEquipmentRules() {
    }

    public static boolean has(@Nullable CombatWalkerAccess access, WalkerEquipmentSlot slot) {
        WalkerEquipmentState equipment = access == null ? null : access.getEquipmentState();
        return equipment != null && equipment.isInstalled(slot);
    }

    public static boolean hasRadar(@Nullable CombatWalkerAccess access) {
        return has(access, WalkerEquipmentSlot.RADAR_CONTROLLER);
    }

    public static boolean hasRadar(@Nullable WalkerCoreBlockEntity core) {
        return core instanceof CombatWalkerAccess access && access.isCombatWalker() && hasRadar(access);
    }

    public static boolean hasAuxiliaryLock(@Nullable CombatWalkerAccess access) {
        return has(access, WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER);
    }

    public static boolean hasAuxiliaryLock(@Nullable WalkerCoreBlockEntity core) {
        return core instanceof CombatWalkerAccess access && access.isCombatWalker()
                && hasAuxiliaryLock(access);
    }

    public static LoadRequirement load(@Nullable CombatWalkerAccess access) {
        WalkerEquipmentState equipment = access == null ? null : access.getEquipmentState();
        return equipment == null ? LoadRequirement.NONE : equipment.loadRequirement();
    }
}
