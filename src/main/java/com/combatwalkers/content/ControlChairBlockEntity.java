package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import dev.letitwalk.content.PilotControlsBlockEntity;
import net.minecraft.core.BlockPos;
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
    public ControlChairBlockEntity(BlockPos pos, BlockState state) {
        super(pos, state);
    }

    @Override
    public BlockEntityType<?> getType() {
        return ModRegistry.CONTROL_CHAIR_BE.get();
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new ControlChairMenu(id, inventory, this);
    }
}
