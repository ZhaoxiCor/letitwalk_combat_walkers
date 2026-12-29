package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.Map;

/**
 * Persistent cached positions of the equipment blocks installed on a combat
 * walker, plus the remaining cycle timer of each health-equipment block and
 * redstone-triggered amplifier. The blocks themselves live in the walker
 * structure; this state is stored on the walker core so the coordinator can
 * validate each equipment position in O(1) per tick without rescanning the
 * hull. Timers survive saving and reloading so an interrupted armor repair or
 * a running amplifier benefit cannot be skipped, and are cleared when the
 * matching block position is removed or replaced. Legacy item-slot data from
 * 0.0.53 is ignored.
 */
public final class WalkerEquipmentState {
    private final Map<WalkerEquipmentSlot, BlockPos> positions =
            new EnumMap<>(WalkerEquipmentSlot.class);
    private final Map<WalkerEquipmentSlot, Integer> cooldowns =
            new EnumMap<>(WalkerEquipmentSlot.class);

    @Nullable
    public BlockPos position(WalkerEquipmentSlot slot) {
        return positions.get(slot);
    }

    public boolean isInstalled(WalkerEquipmentSlot slot) {
        return positions.containsKey(slot);
    }

    /** Remaining cycle ticks for one cyclic slot, or zero. */
    public int cooldownTicks(WalkerEquipmentSlot slot) {
        if (!slot.isCyclicEquipment()) {
            return 0;
        }
        return cooldowns.getOrDefault(slot, 0);
    }

    /**
     * Stores one cycle timer (cooldown for rechargers/repairers, remaining
     * benefit for redstone amplifiers). Non-cyclic slots and zero values are
     * never persisted.
     *
     * @return true when the stored cooldown changed
     */
    public boolean setCooldownTicks(WalkerEquipmentSlot slot, int ticks) {
        if (!slot.isCyclicEquipment()) {
            return false;
        }
        int clamped = Math.max(0, Math.min(slot.cycleTicks(), ticks));
        int previous = cooldownTicks(slot);
        if (previous == clamped) {
            return false;
        }
        if (clamped == 0) {
            cooldowns.remove(slot);
        } else {
            cooldowns.put(slot, clamped);
        }
        return true;
    }

    /**
     * Stores or clears one equipment block position. Any installation or
     * removal resets that slot's cycle timer so a moved or replaced block
     * starts from a clean cycle.
     *
     * @return true when the cached position changed
     */
    public boolean setPosition(WalkerEquipmentSlot slot, @Nullable BlockPos pos) {
        BlockPos next = pos == null ? null : pos.immutable();
        BlockPos previous = positions.get(slot);
        if (previous == null ? next == null : previous.equals(next)) {
            return false;
        }
        if (next == null) {
            positions.remove(slot);
        } else {
            positions.put(slot, next);
        }
        cooldowns.remove(slot);
        return true;
    }

    public boolean isEmpty() {
        return positions.isEmpty();
    }

    /** Keeps the registries signature used by the core NBT hooks. */
    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag root = new CompoundTag();
        for (Map.Entry<WalkerEquipmentSlot, BlockPos> entry : positions.entrySet()) {
            WalkerEquipmentSlot slot = entry.getKey();
            root.putLong(slot.positionTag(), entry.getValue().asLong());
            int cooldown = cooldownTicks(slot);
            if (cooldown > 0) {
                root.putInt(slot.cooldownTag(), cooldown);
            }
        }
        return root;
    }

    public static WalkerEquipmentState load(CompoundTag root, HolderLookup.Provider registries) {
        WalkerEquipmentState state = new WalkerEquipmentState();
        for (WalkerEquipmentSlot slot : WalkerEquipmentSlot.values()) {
            if (!root.contains(slot.positionTag(), 4)) {
                continue;
            }
            state.positions.put(slot, BlockPos.of(root.getLong(slot.positionTag())));
            if (slot.isCyclicEquipment() && root.contains(slot.cooldownTag(), 3)) {
                int cooldown = Math.max(0, Math.min(slot.cycleTicks(),
                        root.getInt(slot.cooldownTag())));
                if (cooldown > 0) {
                    state.cooldowns.put(slot, cooldown);
                }
            }
        }
        return state;
    }
}
