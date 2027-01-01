package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Pumps lava from connected storage and the walker into machine inputs, with no local buffer. */
public class CombatWalkerEnergyProxyBlockEntity extends BlockEntity {
    public static final int CHECK_INTERVAL_TICKS = 5;
    private int nextOutput;
    @Nullable private WalkerPipeNetwork network;

    public CombatWalkerEnergyProxyBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.COMBAT_WALKER_ENERGY_PROXY_BE.get(), pos, state);
    }

    /**
     * @return true on ticks when the proxy is allowed to evaluate fluid needs
     */
    public static boolean isCheckTick(long gameTime) {
        return gameTime % CHECK_INTERVAL_TICKS == 0L;
    }

    public static void serverTick(Level level, BlockPos pos, CombatWalkerEnergyProxyBlockEntity proxy) {
        if (!(level instanceof ServerLevel server) || proxy == null || proxy.isRemoved()) {
            return;
        }
        if (!isCheckTick(server.getGameTime())) {
            return;
        }
        WalkerCoreBlockEntity core = proxy.resolveCore(server);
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
        WalkerPipeNetwork network = proxy.networkFor(server, core, state.isConstructionMode());
        network.refreshHandlers(server, core);
        if (!network.sources.isEmpty() && !network.outputs.isEmpty()) {
            proxy.nextOutput = distribute(network.sources, network.outputs, proxy.nextOutput);
        }
        // Only reusable storage contributes to the fuel gauge, not machine input buffers.
        state.updateLavaStorage(network.lavaStorage(), server.getGameTime() + CHECK_INTERVAL_TICKS);
    }

    @Nullable
    private WalkerCoreBlockEntity resolveCore(ServerLevel level) {
        if (network != null && level.hasChunkAt(network.corePos)) {
            WalkerCoreBlockEntity core = WalkerCoreBlockEntity.at(level, network.corePos);
            if (core != null && !core.isRemoved()) return core;
        }
        return CombatWalkerControllerBlock.findWalkerCore(level, worldPosition);
    }

    private WalkerPipeNetwork networkFor(ServerLevel level, WalkerCoreBlockEntity core, boolean building) {
        // Bootstrap once on load. A live, locked walker keeps its last set of connected ports.
        if (network == null || !network.corePos.equals(core.getBlockPos()) || (building && network.needsScan())) {
            network = new WalkerPipeNetwork(level, worldPosition, core);
        }
        return network;
    }

    /** Commit any edits made since the last pump tick before closing construction mode. */
    public static void finishConstruction(WalkerCoreBlockEntity core, CombatWalkerState state) {
        BlockPos pos = state.energyProxyPos();
        if (pos != null && core.getLevel() instanceof ServerLevel level && level.hasChunkAt(pos)
                && level.getBlockEntity(pos) instanceof CombatWalkerEnergyProxyBlockEntity proxy) {
            proxy.networkFor(level, core, true);
        }
    }

    @Override
    public void setRemoved() {
        network = null;
        super.setRemoved();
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

    /** Share one bucket per evaluation across all branches, rotating the first served endpoint. */
    public static int distribute(List<IFluidHandler> sources, List<IFluidHandler> outputs, int cursor) {
        if (outputs.isEmpty()) return 0;
        int start = Math.floorMod(cursor, outputs.size());
        int remaining = FluidType.BUCKET_VOLUME;
        for (int i = 0; i < outputs.size(); i++) {
            int index = (start + i) % outputs.size();
            IFluidHandler output = outputs.get(index);
            // Skip full machines before walking the source list.
            int demand = output.fill(new FluidStack(Fluids.LAVA, remaining), IFluidHandler.FluidAction.SIMULATE);
            if (demand <= 0) continue;
            for (IFluidHandler source : sources) {
                if (demand <= 0) break;
                if (source == output) continue;
                for (int tank = 0; tank < source.getTanks(); tank++) {
                    FluidStack stored = source.getFluidInTank(tank);
                    if (stored.isEmpty() || !stored.is(Fluids.LAVA)) continue;
                    // Simulate both drain and fill for this exact fluid and its components before extracting.
                    FluidStack offer = stored.copyWithAmount(Math.min(demand, stored.getAmount()));
                    int moved = FluidUtil.tryFluidTransfer(output, source, offer, true).getAmount();
                    demand -= moved;
                    remaining -= moved;
                    if (remaining <= 0) return (index + 1) % outputs.size();
                    if (demand <= 0) break;
                }
            }
        }
        return (start + 1) % outputs.size();
    }
}
