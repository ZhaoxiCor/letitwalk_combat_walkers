package com.combatwalkers.content;

import com.combatwalkers.armament.contract.LoadRequirement;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import java.util.EnumMap;
import java.util.Map;

/**
 * Persistent dedicated equipment slots stored on a combat walker core.
 * One matching controller may occupy each slot; unknown or mismatched stacks
 * are ignored when loading so a malformed save cannot install the wrong item.
 */
public final class WalkerEquipmentState {
    private static final String TAG_ITEMS = "Items";
    private static final String TAG_SLOT = "Slot";
    private static final String TAG_ITEM = "Item";

    private final Map<WalkerEquipmentSlot, ItemStack> items =
            new EnumMap<>(WalkerEquipmentSlot.class);

    public ItemStack get(WalkerEquipmentSlot slot) {
        ItemStack stack = items.get(slot);
        return stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copy();
    }

    public boolean isInstalled(WalkerEquipmentSlot slot) {
        ItemStack stack = items.get(slot);
        return stack != null && !stack.isEmpty();
    }

    /**
     * Replaces one dedicated slot. Empty stacks clear it; a stack of the wrong
     * item is refused. Only one item per slot is retained.
     *
     * @return true when the stored item changed
     */
    public boolean set(WalkerEquipmentSlot slot, ItemStack stack) {
        ItemStack normalized;
        if (stack == null || stack.isEmpty()) {
            normalized = ItemStack.EMPTY;
        } else if (stack.getItem() instanceof WalkerEquipmentItem item && item.slot() == slot) {
            normalized = stack.copyWithCount(1);
        } else {
            return false;
        }
        ItemStack previous = items.get(slot);
        ItemStack prior = previous == null ? ItemStack.EMPTY : previous;
        if (normalized.isEmpty() && prior.isEmpty()) {
            return false;
        }
        if (ItemStack.matches(prior, normalized)) {
            return false;
        }
        if (normalized.isEmpty()) {
            items.remove(slot);
        } else {
            items.put(slot, normalized);
        }
        return true;
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    /** Sum of the fixed loads of all installed controllers. */
    public LoadRequirement loadRequirement() {
        double cpu = 0.0D;
        double powerGrid = 0.0D;
        for (WalkerEquipmentSlot slot : items.keySet()) {
            LoadRequirement need = slot.loadRequirement();
            cpu += need.cpu();
            powerGrid += need.powerGrid();
        }
        return new LoadRequirement(cpu, powerGrid);
    }

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag root = new CompoundTag();
        ListTag list = new ListTag();
        for (WalkerEquipmentSlot slot : WalkerEquipmentSlot.values()) {
            ItemStack stack = items.get(slot);
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            CompoundTag entry = new CompoundTag();
            entry.putString(TAG_SLOT, slot.serializedName());
            entry.put(TAG_ITEM, stack.save(registries));
            list.add(entry);
        }
        root.put(TAG_ITEMS, list);
        return root;
    }

    public static WalkerEquipmentState load(CompoundTag root, HolderLookup.Provider registries) {
        WalkerEquipmentState state = new WalkerEquipmentState();
        ListTag list = root.getList(TAG_ITEMS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            WalkerEquipmentSlot slot = WalkerEquipmentSlot.byName(entry.getString(TAG_SLOT));
            if (slot == null || !entry.contains(TAG_ITEM, Tag.TAG_COMPOUND)) {
                continue;
            }
            ItemStack stack = ItemStack.parseOptional(registries, entry.getCompound(TAG_ITEM));
            state.set(slot, stack);
        }
        return state;
    }
}
