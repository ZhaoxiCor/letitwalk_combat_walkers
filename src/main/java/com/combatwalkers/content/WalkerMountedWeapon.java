package com.combatwalkers.content;

import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * Marker interface for torso/limb mounted weapons placed on a walker.
 *
 * A block or block entity implementing this interface is discovered by the
 * weapon proxy, shown in its UI and given an ammo mark slot. Future mounted
 * weapon blocks can also opt in through the
 * {@code #letitwalk_combat_walkers:mounted_weapons} block tag.
 */
public interface WalkerMountedWeapon {
    /**
     * Optional ammo compatibility predicate for this mounted weapon.
     * Returning null means any item matching the proxy ammo mark is accepted.
     */
    @Nullable
    default Predicate<ItemStack> mountedAmmoMatcher() {
        return null;
    }
}
