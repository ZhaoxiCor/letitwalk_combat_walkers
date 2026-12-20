package com.combatwalkers.content;

import net.minecraft.world.item.ItemStack;
import java.util.Objects;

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

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof RedstoneChannelPair other)) {
            return false;
        }
        return sameStack(first, other.first) && sameStack(second, other.second);
    }

    @Override
    public int hashCode() {
        return 31 * stackHash(first) + stackHash(second);
    }

    private static boolean sameStack(ItemStack a, ItemStack b) {
        if (a.isEmpty() || b.isEmpty()) {
            return a.isEmpty() && b.isEmpty();
        }
        return ItemStack.isSameItemSameComponents(a, b);
    }

    private static int stackHash(ItemStack stack) {
        return stack.isEmpty() ? 0 : ItemStack.hashItemAndComponents(stack);
    }
}
