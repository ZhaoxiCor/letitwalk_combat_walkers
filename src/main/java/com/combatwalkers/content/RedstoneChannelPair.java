package com.combatwalkers.content;

import net.minecraft.world.item.ItemStack;

/**
 * A Create Redstone Link frequency pair (blue/red frequency items) used by one
 * REDSTONE_CHANNEL key. Stacks are normalized to count 1.
 */
public record RedstoneChannelPair(ItemStack first, ItemStack second) {
    public RedstoneChannelPair {
        first = normalize(first);
        second = normalize(second);
    }

    public static ItemStack normalize(ItemStack stack) {
        return stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
    }

    public boolean isEmpty() {
        return first.isEmpty() && second.isEmpty();
    }
}
