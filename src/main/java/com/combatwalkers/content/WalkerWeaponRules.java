package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * Shared rules for item-form firearms, muzzle placement and ammo marking.
 */
public final class WalkerWeaponRules {
    public static final TagKey<Item> FIREARMS = TagKey.create(Registries.ITEM, ModRegistry.id("firearms"));
    public static final TagKey<Block> MOUNTED_WEAPONS =
            TagKey.create(Registries.BLOCK, ModRegistry.id("mounted_weapons"));
    public static final double DEFAULT_MUZZLE_OFFSET = 0.75D;

    private WalkerWeaponRules() {
    }

    /**
     * A hand weapon is a non-empty stack that either implements {@link WalkerFirearm},
     * belongs to the {@code #letitwalk_combat_walkers:firearms} item tag, or is a
     * single-instance item (the conventional stack size for firearms). Future item
     * firearms can opt in through either mechanism.
     */
    public static boolean isFirearm(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (stack.getItem() instanceof WalkerFirearm) {
            return true;
        }
        if (stack.is(FIREARMS)) {
            return true;
        }
        return stack.getMaxStackSize() == 1;
    }

    public static double muzzleOffset(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0.0D;
        }
        if (stack.getItem() instanceof WalkerFirearm firearm) {
            double offset = firearm.muzzleOffset(stack);
            return Double.isFinite(offset) && offset > 0.0D ? offset : DEFAULT_MUZZLE_OFFSET;
        }
        return DEFAULT_MUZZLE_OFFSET;
    }

    public static boolean matchesFilter(ItemStack candidate, @Nullable ItemStack filter) {
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        return filter == null || filter.isEmpty() || ItemStack.isSameItem(candidate, filter);
    }

    /**
     * Whether {@code candidate} is suitable ammo for the equipped hand weapon.
     * Future firearms can restrict their ammo through {@link WalkerFirearm#ammoMatcher}.
     */
    public static boolean isCompatibleAmmo(ItemStack weapon, ItemStack candidate) {
        if (weapon == null || weapon.isEmpty() || candidate == null || candidate.isEmpty()) {
            return false;
        }
        if (weapon.getItem() instanceof WalkerFirearm firearm) {
            Predicate<ItemStack> matcher = firearm.ammoMatcher(weapon);
            if (matcher != null) {
                return matcher.test(candidate);
            }
        }
        return true;
    }

    /**
     * Hand weapon ammo supply rule: the hand must hold a weapon, the ammo mark
     * must be set (it is a marker item, never consumed), and the candidate must
     * match both the mark and the weapon's compatibility rule.
     */
    public static boolean acceptsAmmo(ItemStack weapon, ItemStack ammoMark, ItemStack candidate) {
        if (weapon == null || weapon.isEmpty()
                || ammoMark == null || ammoMark.isEmpty()
                || candidate == null || candidate.isEmpty()) {
            return false;
        }
        return matchesFilter(candidate, ammoMark) && isCompatibleAmmo(weapon, candidate);
    }

    /**
     * Mounted weapon ammo supply rule: the mark must be set and match the candidate.
     */
    public static boolean acceptsMountedAmmo(ItemStack ammoMark, ItemStack candidate) {
        if (ammoMark == null || ammoMark.isEmpty() || candidate == null || candidate.isEmpty()) {
            return false;
        }
        return matchesFilter(candidate, ammoMark);
    }
}
