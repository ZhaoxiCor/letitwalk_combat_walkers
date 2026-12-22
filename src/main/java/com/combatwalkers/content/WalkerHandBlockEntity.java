package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Block entity of the walker hand. The fist model is posed by
 * {@code WalkerHandRenderer}; {@link #open(float)} drives the finger curl so
 * future weapon-grabbing logic only has to flip the block's {@code OPEN}
 * state (or call the setter below).
 */
public class WalkerHandBlockEntity extends BlockEntity {
    private static final float OPEN_STEP = 0.08F;
    private float open;
    private float openOld;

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
}
