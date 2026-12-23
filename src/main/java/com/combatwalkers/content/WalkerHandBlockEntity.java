package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Block entity of the walker hand. The fist model is posed by
 * {@code WalkerHandRenderer}; {@link #open(float)} drives the finger curl so
 * future weapon-grabbing logic only has to flip the block's {@code OPEN}
 * state (or call the setter below). {@link #heldWeapon()} exposes the firearm
 * assigned through the weapon proxy for the future gripped-weapon model.
 */
public class WalkerHandBlockEntity extends BlockEntity {
    private static final String HELD_WEAPON_TAG = "HeldWeapon";
    private static final float OPEN_STEP = 0.08F;
    private float open;
    private float openOld;
    private ItemStack heldWeapon = ItemStack.EMPTY;

    public WalkerHandBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.WALKER_HAND_BE.get(), pos, state);
    }

    /**
     * Opens or closes the fingers. 0 is a clenched fist, 1 is an open hand.
     */
    public void setOpenAmount(float amount) {
        float clamped = Math.max(0.0F, Math.min(1.0F, amount));
        openOld = open;
        open = clamped;
    }

    public ItemStack heldWeapon() {
        return heldWeapon;
    }

    public void setHeldWeapon(ItemStack stack) {
        ItemStack next = stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
        if (ItemStack.matches(heldWeapon, next)) {
            return;
        }
        heldWeapon = next;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    public void tickClient(BlockState state) {
        float target = state.getValue(WalkerHandBlock.OPEN) ? 1.0F : 0.0F;
        openOld = open;
        float delta = target - open;
        if (Math.abs(delta) <= OPEN_STEP) {
            open = target;
        } else {
            open += Math.copySign(OPEN_STEP, delta);
        }
    }

    /**
     * Interpolated finger opening for rendering: 0 = clenched fist, 1 = open.
     */
    public float open(float partialTick) {
        return openOld + (open - openOld) * partialTick;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!heldWeapon.isEmpty()) {
            tag.put(HELD_WEAPON_TAG, heldWeapon.save(registries));
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        heldWeapon = tag.contains(HELD_WEAPON_TAG, 10)
                ? ItemStack.parseOptional(registries, tag.getCompound(HELD_WEAPON_TAG))
                : ItemStack.EMPTY;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        if (!heldWeapon.isEmpty()) {
            tag.put(HELD_WEAPON_TAG, heldWeapon.save(registries));
        }
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
