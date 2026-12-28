package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.Map;

/**
 * Persistent cached positions of the controller blocks installed on a combat
 * walker. The blocks themselves live in the walker structure; this state is
 * stored on the walker core so the coordinator can validate the two controller
 * positions in O(1) each tick without rescanning the hull. Legacy item-slot
 * data from 0.0.53 is ignored.
 */
public final class WalkerEquipmentState {
    private static final String TAG_RADAR_CONTROLLER_POS = "RadarControllerPos";
    private static final String TAG_AUXILIARY_LOCK_CONTROLLER_POS = "AuxiliaryLockControllerPos";

    private final Map<WalkerEquipmentSlot, BlockPos> positions =
            new EnumMap<>(WalkerEquipmentSlot.class);

    @Nullable
    public BlockPos position(WalkerEquipmentSlot slot) {
        return positions.get(slot);
    }

    public boolean isInstalled(WalkerEquipmentSlot slot) {
        return positions.containsKey(slot);
    }

    /**
     * Stores or clears one controller block position.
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
        return true;
    }

    public boolean isEmpty() {
        return positions.isEmpty();
    }

    /** Keeps the registries signature used by the core NBT hooks. */
    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag root = new CompoundTag();
        BlockPos radar = positions.get(WalkerEquipmentSlot.RADAR_CONTROLLER);
        if (radar != null) {
            root.putLong(TAG_RADAR_CONTROLLER_POS, radar.asLong());
        }
        BlockPos auxiliary = positions.get(WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER);
        if (auxiliary != null) {
            root.putLong(TAG_AUXILIARY_LOCK_CONTROLLER_POS, auxiliary.asLong());
        }
        return root;
    }

    public static WalkerEquipmentState load(CompoundTag root, HolderLookup.Provider registries) {
        WalkerEquipmentState state = new WalkerEquipmentState();
        if (root.contains(TAG_RADAR_CONTROLLER_POS, 4)) {
            state.positions.put(WalkerEquipmentSlot.RADAR_CONTROLLER,
                    BlockPos.of(root.getLong(TAG_RADAR_CONTROLLER_POS)));
        }
        if (root.contains(TAG_AUXILIARY_LOCK_CONTROLLER_POS, 4)) {
            state.positions.put(WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER,
                    BlockPos.of(root.getLong(TAG_AUXILIARY_LOCK_CONTROLLER_POS)));
        }
        return state;
    }
}
