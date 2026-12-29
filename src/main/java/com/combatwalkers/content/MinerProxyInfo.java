package com.combatwalkers.content;

import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable projection of one installed miner's ghost filter configuration,
 * used by the weapon-proxy menu and its layout payload.
 */
public record MinerProxyInfo(WalkerEquipmentSlot slot, List<ItemStack> filters) {
    public MinerProxyInfo {
        Objects.requireNonNull(slot, "slot");
        if (!slot.isMiner()) {
            throw new IllegalArgumentException("Not a miner slot: " + slot);
        }
        if (filters == null || filters.size() != slot.filterSlotCount()) {
            throw new IllegalArgumentException("Miner " + slot
                    + " requires exactly " + slot.filterSlotCount() + " filter slots");
        }
        List<ItemStack> normalized = new ArrayList<>(filters.size());
        for (ItemStack stack : filters) {
            normalized.add(normalize(stack));
        }
        filters = List.copyOf(normalized);
    }

    public static MinerProxyInfo fromState(WalkerWeaponState state, WalkerEquipmentSlot slot) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(slot, "slot");
        return new MinerProxyInfo(slot, state.minerFilters(slot));
    }

    public MinerProxyInfo withFilter(int index, ItemStack stack) {
        if (index < 0 || index >= filters.size()) {
            throw new IndexOutOfBoundsException("Filter index " + index + " for " + slot);
        }
        List<ItemStack> updated = new ArrayList<>(filters);
        updated.set(index, normalize(stack));
        return new MinerProxyInfo(slot, updated);
    }

    public int configuredCount() {
        return WalkerMinerRules.configuredFilterCount(filters);
    }

    public boolean hasAnyFilter() {
        return WalkerMinerRules.hasAnyFilter(filters);
    }

    public static ItemStack normalize(ItemStack stack) {
        return stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
    }

    /**
     * Value equality using {@link ItemStack#matches(ItemStack, ItemStack)}:
     * ItemStack has identity equality only, so the generated record equals
     * would treat identical copies as different and defeat menu change
     * detection as well as payload round-trip checks.
     */
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof MinerProxyInfo that) || slot != that.slot
                || filters.size() != that.filters.size()) {
            return false;
        }
        for (int i = 0; i < filters.size(); i++) {
            if (!ItemStack.matches(filters.get(i), that.filters.get(i))) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        int result = slot.hashCode();
        for (ItemStack stack : filters) {
            result = 31 * result + stack.getCount();
            result = 31 * result + (stack.isEmpty() ? 0 : ItemStack.hashItemAndComponents(stack));
        }
        return result;
    }
}
