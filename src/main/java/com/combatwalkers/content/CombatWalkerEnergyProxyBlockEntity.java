package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * Block entity for the energy proxy. Holds no inventory and no fluid buffer:
 * every boosted tick pulls exactly {@link #FLUID_PER_BOOSTED_TICK} mB straight
 * from the first adjacent fluid container that can spare it.
 */
public class CombatWalkerEnergyProxyBlockEntity extends BlockEntity {
    /** Fluid drained per boosted tick: 1 mB/tick, i.e. 20 mB per boosted second. */
    public static final int FLUID_PER_BOOSTED_TICK = 1;

    public CombatWalkerEnergyProxyBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.COMBAT_WALKER_ENERGY_PROXY_BE.get(), pos, state);
    }

    /**
     * Server tick: finds the combat walker carrying this proxy and lets it draw
     * lava / water from the six neighbouring blocks, but only for the resource
     * that actually needs work (capacitor not full / heat above zero).
     */
    public static void serverTick(Level level, BlockPos pos, CombatWalkerEnergyProxyBlockEntity proxy) {
        if (!(level instanceof ServerLevel server) || proxy == null || proxy.isRemoved()) {
            return;
        }
        WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(server, pos);
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            return;
        }
        CombatWalkerState state = access.getCombatWalkerState();
        if (state == null || state.isDestroyed()) {
            return;
        }
        long gameTime = server.getGameTime();
        if (!needsFluid(state, gameTime)) {
            return;
        }
        List<IFluidHandler> handlers = adjacentFluidHandlers(server, pos);
        if (handlers.isEmpty()) {
            return;
        }
        supplyFromFluidHandlers(state, handlers, gameTime);
    }

    static boolean needsFluid(CombatWalkerState state, long gameTime) {
        boolean lava = state.needsCapacitorCharge() && !state.hasPendingLavaBoost(gameTime);
        boolean water = state.hasHeatToDissipate() && !state.hasPendingWaterBoost(gameTime);
        return lava || water;
    }

    /**
     * Drains the needed fluids from the supplied handlers and offers the matching
     * boosts to the walker state for its next tick.
     *
     * <ul>
     *     <li>Lava is drained only while the capacitor is below maximum and no
     *     lava boost is already pending for this tick.</li>
     *     <li>Water is drained only while heat is above zero and no water boost
     *     is already pending for this tick.</li>
     * </ul>
     * A boost is offered only when the full per-tick amount was extracted.
     */
    public static void supplyFromFluidHandlers(CombatWalkerState state, List<IFluidHandler> handlers,
                                               long gameTime) {
        if (state == null || state.isDestroyed() || handlers == null || handlers.isEmpty()) {
            return;
        }
        if (state.needsCapacitorCharge() && !state.hasPendingLavaBoost(gameTime)
                && drainFluid(handlers, Fluids.LAVA, FLUID_PER_BOOSTED_TICK) >= FLUID_PER_BOOSTED_TICK) {
            state.offerLavaBoost(gameTime);
        }
        if (state.hasHeatToDissipate() && !state.hasPendingWaterBoost(gameTime)
                && drainFluid(handlers, Fluids.WATER, FLUID_PER_BOOSTED_TICK) >= FLUID_PER_BOOSTED_TICK) {
            state.offerWaterBoost(gameTime);
        }
    }

    private static List<IFluidHandler> adjacentFluidHandlers(ServerLevel level, BlockPos pos) {
        List<IFluidHandler> handlers = new ArrayList<>();
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = pos.relative(direction);
            if (!level.isLoaded(neighbor)) {
                continue;
            }
            IFluidHandler handler = level.getCapability(
                    Capabilities.FluidHandler.BLOCK, neighbor, direction.getOpposite());
            if (handler == null) {
                BlockEntity blockEntity = level.getBlockEntity(neighbor);
                if (blockEntity instanceof IFluidHandler fluidHandler) {
                    handler = fluidHandler;
                }
            }
            if (handler != null) {
                handlers.add(handler);
            }
        }
        return handlers;
    }

    /**
     * Pulls at most {@code amount} mB of the exact fluid from the first handler
     * that can provide it, simulating first so a handler is never asked to give
     * more than it really has. Other fluids in the same handler are untouched.
     */
    private static int drainFluid(List<IFluidHandler> handlers, Fluid fluid, int amount) {
        if (amount <= 0) {
            return 0;
        }
        for (IFluidHandler handler : handlers) {
            if (handler == null) {
                continue;
            }
            FluidStack simulated = handler.drain(new FluidStack(fluid, amount), IFluidHandler.FluidAction.SIMULATE);
            if (simulated == null || simulated.isEmpty() || !simulated.is(fluid)) {
                continue;
            }
            int available = Math.min(amount, simulated.getAmount());
            if (available <= 0) {
                continue;
            }
            FluidStack drained = handler.drain(new FluidStack(fluid, available), IFluidHandler.FluidAction.EXECUTE);
            if (drained != null && !drained.isEmpty() && drained.is(fluid)) {
                return drained.getAmount();
            }
        }
        return 0;
    }
}
