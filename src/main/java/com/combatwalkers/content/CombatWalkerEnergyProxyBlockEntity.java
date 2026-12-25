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
 * Block entity for the energy proxy.
 *
 * <p>Work is throttled to one evaluation every {@link #CHECK_INTERVAL_TICKS}
 * ticks. On an evaluation tick the proxy locates its combat walker, claims the
 * walker's single proxy slot, and checks whether the capacitor is not full or
 * heat is present. Only when a boost is actually needed (and not already
 * prepaid) does it inspect the six neighbouring blocks for fluid handlers.</p>
 *
 * <p>A successful supply drains up to {@link #FLUID_PER_CHECK} mB in one batch
 * and prepays the same number of boosted walker ticks (1 mB per boosted tick),
 * so the boosted rate stays at 1/s while container access happens only once
 * per 5 ticks. The proxy holds no inventory and no fluid buffer.</p>
 */
public class CombatWalkerEnergyProxyBlockEntity extends BlockEntity {
    /** Evaluate fluid need and scan neighbouring containers every this many ticks. */
    public static final int CHECK_INTERVAL_TICKS = 5;
    /** Fluid drained per boosted walker tick: 1 mB. */
    public static final int FLUID_PER_BOOSTED_TICK = 1;
    /** Fluid drained per evaluation tick: enough for 5 boosted ticks, i.e. 5 mB. */
    public static final int FLUID_PER_CHECK = CHECK_INTERVAL_TICKS * FLUID_PER_BOOSTED_TICK;

    public CombatWalkerEnergyProxyBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.COMBAT_WALKER_ENERGY_PROXY_BE.get(), pos, state);
    }

    /**
     * @return true on ticks when the proxy is allowed to evaluate fluid needs
     */
    public static boolean isCheckTick(long gameTime) {
        return gameTime % CHECK_INTERVAL_TICKS == 0L;
    }

    /**
     * Server tick. Off-schedule ticks return immediately before any walker or
     * container lookup. On schedule ticks: find the walker core, enforce the one
     * proxy per walker slot, check need, and only then scan adjacent containers.
     */
    public static void serverTick(Level level, BlockPos pos, CombatWalkerEnergyProxyBlockEntity proxy) {
        if (!(level instanceof ServerLevel server) || proxy == null || proxy.isRemoved()) {
            return;
        }
        if (!isCheckTick(server.getGameTime())) {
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
        if (!claimProxySlot(server, pos, core, state)) {
            return;
        }
        if (!needsFluid(state)) {
            return;
        }
        List<IFluidHandler> handlers = adjacentFluidHandlers(server, pos);
        if (handlers.isEmpty()) {
            return;
        }
        supplyFromFluidHandlers(state, handlers);
    }

    /**
     * Enforces one energy proxy per combat walker. The first proxy to evaluate
     * binds its position on the walker state; any other proxy on the same walker
     * keeps returning false while the bound proxy still exists. If the bound
     * proxy was removed, the slot is released and the next proxy may claim it.
     */
    public static boolean claimProxySlot(ServerLevel level, BlockPos pos, WalkerCoreBlockEntity core,
                                         CombatWalkerState state) {
        if (level == null || pos == null || state == null) {
            return false;
        }
        BlockPos bound = state.energyProxyPos();
        if (bound != null && !bound.equals(pos)) {
            if (!level.isLoaded(bound)) {
                // Cannot prove the bound proxy is gone; never steal its slot.
                return false;
            }
            if (level.getBlockEntity(bound) instanceof CombatWalkerEnergyProxyBlockEntity) {
                return false;
            }
        }
        if (!pos.equals(bound)) {
            state.setEnergyProxyPos(pos);
            if (core != null) {
                core.setChanged();
            }
        }
        return true;
    }

    /**
     * @return true when the walker's bound proxy slot points at a live proxy
     * (or at a position that is not loaded yet and therefore cannot be released)
     */
    public static boolean hasActiveProxy(ServerLevel level, CombatWalkerState state) {
        if (level == null || state == null) {
            return false;
        }
        BlockPos bound = state.energyProxyPos();
        if (bound == null) {
            return false;
        }
        if (!level.isLoaded(bound)) {
            return true;
        }
        return level.getBlockEntity(bound) instanceof CombatWalkerEnergyProxyBlockEntity;
    }

    /**
     * A fluid is needed only when the walker actually has work for it and no
     * prepaid boosted ticks of that kind remain.
     */
    static boolean needsFluid(CombatWalkerState state) {
        boolean lava = state.needsCapacitorCharge() && !state.hasLavaBoostCredit();
        boolean water = state.hasHeatToDissipate() && !state.hasWaterBoostCredit();
        return lava || water;
    }

    /**
     * Drains the needed fluids from the supplied handlers and prepays the
     * matching boosted ticks on the walker state.
     *
     * <ul>
     *     <li>Lava is drained only while the capacitor is below maximum and no
     *     lava boosted tick is banked.</li>
     *     <li>Water is drained only while heat is above zero and no water boosted
     *     tick is banked.</li>
     * </ul>
     * At most {@link #FLUID_PER_CHECK} mB of each kind is pulled per call. A
     * partial supply prepays only the ticks it actually paid for.
     */
    public static void supplyFromFluidHandlers(CombatWalkerState state, List<IFluidHandler> handlers) {
        if (state == null || state.isDestroyed() || handlers == null || handlers.isEmpty()) {
            return;
        }
        if (state.needsCapacitorCharge() && !state.hasLavaBoostCredit()) {
            int drained = drainFluid(handlers, Fluids.LAVA, FLUID_PER_CHECK);
            int boostedTicks = drained / FLUID_PER_BOOSTED_TICK;
            if (boostedTicks > 0) {
                state.grantLavaBoost(boostedTicks);
            }
        }
        if (state.hasHeatToDissipate() && !state.hasWaterBoostCredit()) {
            int drained = drainFluid(handlers, Fluids.WATER, FLUID_PER_CHECK);
            int boostedTicks = drained / FLUID_PER_BOOSTED_TICK;
            if (boostedTicks > 0) {
                state.grantWaterBoost(boostedTicks);
            }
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
     * Pulls up to {@code maxAmount} mB of the exact fluid across the supplied
     * handlers, moving on to the next handler for any remainder. Each handler is
     * simulated first so it is never asked for more than it really has. Other
     * fluids in the same handler are untouched.
     */
    private static int drainFluid(List<IFluidHandler> handlers, Fluid fluid, int maxAmount) {
        if (maxAmount <= 0) {
            return 0;
        }
        int remaining = maxAmount;
        int total = 0;
        for (IFluidHandler handler : handlers) {
            if (handler == null || remaining <= 0) {
                continue;
            }
            FluidStack simulated = handler.drain(new FluidStack(fluid, remaining), IFluidHandler.FluidAction.SIMULATE);
            if (simulated == null || simulated.isEmpty() || !simulated.is(fluid)) {
                continue;
            }
            int available = Math.min(remaining, simulated.getAmount());
            if (available <= 0) {
                continue;
            }
            FluidStack drained = handler.drain(new FluidStack(fluid, available), IFluidHandler.FluidAction.EXECUTE);
            if (drained == null || drained.isEmpty() || !drained.is(fluid)) {
                continue;
            }
            int moved = Math.min(available, drained.getAmount());
            total += moved;
            remaining -= moved;
        }
        return total;
    }
}
