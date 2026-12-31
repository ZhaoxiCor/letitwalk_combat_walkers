package com.combatwalkers.autonomy;

import com.combatwalkers.ModRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Persistent bindings travel with each proxy. Only the live controller owns locks and leases. */
public final class AutonomousComputerBlockEntity extends BlockEntity {
    final AutonomousFireControl control;

    public AutonomousComputerBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.AUTONOMOUS_COMPUTER_BE.get(), pos, state);
        control = new AutonomousFireControl(pos.immutable());
    }

    void serverTick() {
        if (level instanceof ServerLevel server) control.tick(server);
    }

    @Override
    public void setRemoved() {
        if (level instanceof ServerLevel server) control.release(server);
        super.setRemoved();
    }
}
