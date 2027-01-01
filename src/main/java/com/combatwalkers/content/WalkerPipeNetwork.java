package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.jetbrains.annotations.Nullable;

final class WalkerPipeNetwork {
    private WalkerPipeNetwork() {}

    static boolean canConnect(Level level, BlockPos target, Direction face) {
        if (!level.hasChunkAt(target)) return false;
        Block block = level.getBlockState(target).getBlock();
        return block instanceof WalkerPipeBlock || block instanceof CombatWalkerEnergyProxyBlock
                || handler(level, target, face) != null;
    }

    @Nullable
    private static IFluidHandler handler(Level level, BlockPos pos, Direction face) {
        IFluidHandler sided = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, face);
        if (sided != null) return sided;
        // Also support older tanks that directly implement the interface.
        return level.getBlockEntity(pos) instanceof IFluidHandler direct ? direct : null;
    }
}
