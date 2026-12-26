package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import dev.letitwalk.content.PilotControlsBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Reuses let_it_walk's PilotControlsBlockEntity state (linkedWalker, frequencies,
 * redstone keys, status syncing) while registering under this mod's own block
 * entity type so it saves and loads with the chair block.
 *
 * Also stores the chair's fire-control unlock switch: OFF (default) keeps stock
 * Let it Walk arm motion; ON lets piloted walker hands follow the mouse crosshair.
 */
public class ControlChairBlockEntity extends PilotControlsBlockEntity {
    private static final String FIRE_CONTROL_UNLOCKED_TAG = "FireControlUnlocked";
    private static final String AIM_ASSIST_ENABLED_TAG = "AimAssistEnabled";

    private boolean fireControlUnlocked;
    private boolean aimAssistEnabled;

    public ControlChairBlockEntity(BlockPos pos, BlockState state) {
        super(pos, state);
    }

    @Override
    public BlockEntityType<?> getType() {
        return ModRegistry.CONTROL_CHAIR_BE.get();
    }

    public boolean isFireControlUnlocked() {
        return fireControlUnlocked;
    }

    public boolean setFireControlUnlocked(boolean value) {
        if (fireControlUnlocked == value) {
            return false;
        }
        fireControlUnlocked = value;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
        return true;
    }

    public boolean isAimAssistEnabled() {
        return aimAssistEnabled;
    }

    public boolean setAimAssistEnabled(boolean value) {
        if (aimAssistEnabled == value) {
            return false;
        }
        aimAssistEnabled = value;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
        return true;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean(FIRE_CONTROL_UNLOCKED_TAG, fireControlUnlocked);
        tag.putBoolean(AIM_ASSIST_ENABLED_TAG, aimAssistEnabled);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        fireControlUnlocked = tag.contains(FIRE_CONTROL_UNLOCKED_TAG)
                && tag.getBoolean(FIRE_CONTROL_UNLOCKED_TAG);
        aimAssistEnabled = tag.contains(AIM_ASSIST_ENABLED_TAG)
                && tag.getBoolean(AIM_ASSIST_ENABLED_TAG);
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new ControlChairMenu(id, inventory, this);
    }
}
