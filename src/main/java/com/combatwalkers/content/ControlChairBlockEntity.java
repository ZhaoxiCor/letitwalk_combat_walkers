package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import dev.letitwalk.content.PilotControlsBlockEntity;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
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
 */
public class ControlChairBlockEntity extends PilotControlsBlockEntity {
    private static final String POSE_TORSO_STABILIZATION_TAG = "TorsoHeightStabilization";

    private boolean torsoHeightStabilization = true;

    public ControlChairBlockEntity(BlockPos pos, BlockState state) {
        super(pos, state);
    }

    @Override
    public BlockEntityType<?> getType() {
        return ModRegistry.CONTROL_CHAIR_BE.get();
    }

    public boolean isTorsoHeightStabilization() {
        return torsoHeightStabilization;
    }

    public void setTorsoHeightStabilization(boolean value) {
        if (torsoHeightStabilization == value) {
            return;
        }
        torsoHeightStabilization = value;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
            applyPoseConfigToLinkedWalker();
        }
    }

    public void applyPoseConfigToLinkedWalker() {
        if (level instanceof ServerLevel serverLevel) {
            ChairPoseConfig.applyToWalker(serverLevel, worldPosition, linkedWalker, torsoHeightStabilization);
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        applyPoseConfigToLinkedWalker();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean(POSE_TORSO_STABILIZATION_TAG, torsoHeightStabilization);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        torsoHeightStabilization = !tag.contains(POSE_TORSO_STABILIZATION_TAG)
                || tag.getBoolean(POSE_TORSO_STABILIZATION_TAG);
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new ControlChairMenu(id, inventory, this);
    }
}
