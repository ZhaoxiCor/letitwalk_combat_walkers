package com.combatwalkers.content;

import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * Contract for item-form firearms carried by a walker hand.
 */
public interface WalkerFirearm {
    /**
     * Distance from the hand centre to the muzzle along the hand aim axis.
     */
    default double muzzleOffset(ItemStack stack) {
        return WalkerWeaponRules.DEFAULT_MUZZLE_OFFSET;
    }

    /**
     * Ammo matcher used to validate the proxy ammo mark and reload pulls.
     * Returning null means any marked item is accepted.
     */
    @Nullable
    default Predicate<ItemStack> ammoMatcher(ItemStack stack) {
        return null;
    }

    default int magazineSize(ItemStack stack) {
        return 0;
    }

    default int fireIntervalTicks(ItemStack stack) {
        return 5;
    }

    default int reloadTicks(ItemStack stack) {
        return 30;
    }

    default float damage(ItemStack stack) {
        return 0.0F;
    }

    default float explosionRadius(ItemStack stack) {
        return 0.0F;
    }

    default float explosionDamage(ItemStack stack) {
        return 0.0F;
    }
}
