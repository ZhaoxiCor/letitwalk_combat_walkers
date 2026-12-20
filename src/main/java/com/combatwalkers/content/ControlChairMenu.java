package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import dev.ryanhcode.sable.Sable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Empty container menu used to open the Control Chair's keyboard keymap screen.
 * The keymap itself lives in the client config (ChairKeymap).
 */
public class ControlChairMenu extends AbstractContainerMenu {
    private final BlockPos pos;
    @Nullable
    private final ControlChairBlockEntity blockEntity;
    private final boolean torsoHeightStabilization;

    public ControlChairMenu(int id, Inventory inv, RegistryFriendlyByteBuf buf) {
        super(ModRegistry.CONTROL_CHAIR_MENU.get(), id);
        this.pos = buf.readBlockPos();
        this.torsoHeightStabilization = buf.readBoolean();
        BlockEntity be = inv.player.level().getBlockEntity(pos);
        this.blockEntity = be instanceof ControlChairBlockEntity chair ? chair : null;
    }

    public ControlChairMenu(int id, Inventory inv, ControlChairBlockEntity blockEntity) {
        super(ModRegistry.CONTROL_CHAIR_MENU.get(), id);
        this.pos = blockEntity.getBlockPos();
        this.blockEntity = blockEntity;
        this.torsoHeightStabilization = blockEntity.isTorsoHeightStabilization();
    }

    public BlockPos chairPos() {
        return pos;
    }

    public boolean torsoHeightStabilization() {
        return torsoHeightStabilization;
    }

    @Override
    public boolean stillValid(Player player) {
        if (blockEntity == null) {
            return false;
        }
        return player.level().getBlockEntity(pos) == blockEntity
                && Sable.HELPER.distanceSquaredWithSubLevels(player.level(), player.position(),
                Vec3.atCenterOf(pos)) <= 4096.0;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
