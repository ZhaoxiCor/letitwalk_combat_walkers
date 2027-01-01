package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import com.simibubi.create.content.fluids.tank.CreativeFluidTankBlockEntity.CreativeSmartFluidTank;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.WalkerFuel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.ICapabilityInvalidationListener;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** A proxy's connected faces. NeoForge holds only weak references to the network listener. */
final class WalkerPipeNetwork {
    private static final Direction[] SIDES = Direction.values();
    // A machine's input buffer also implements IFluidHandler. Only storage blocks supply the network.
    private static final TagKey<Block> FLUID_TANKS =
            TagKey.create(Registries.BLOCK, ModRegistry.id("walker_fluid_tanks"));

    private record Port(BlockPos pos, Direction face) {}

    private final List<Port> ports = new ArrayList<>();
    private final boolean hasRearTank;
    private boolean topologyDirty;
    private boolean handlersDirty;
    // Invalidation can occur mid-edit or during chunk unload. Never query the world in these callbacks.
    private final ICapabilityInvalidationListener boundaryChanged = () -> {
        topologyDirty = true;
        return true;
    };
    private final ICapabilityInvalidationListener portChanged = () -> {
        handlersDirty = true;
        return true;
    };
    final BlockPos corePos;
    final List<IFluidHandler> sources = new ArrayList<>(6);
    final List<IFluidHandler> outputs = new ArrayList<>();
    // Create exposes the same controller inventory on every part of a multiblock tank.
    private final Set<IFluidHandler> tanks = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<IFluidHandler> receivers = Collections.newSetFromMap(new IdentityHashMap<>());

    static boolean canConnect(Level level, BlockPos target, Direction face) {
        if (!level.hasChunkAt(target)) return false;
        BlockState state = level.getBlockState(target);
        if (isPipe(state)) return !EncasedWalkerPipeBlock.isSealed(state, face);
        return state.getBlock() instanceof CombatWalkerEnergyProxyBlock || handler(level, target, face) != null;
    }

    static boolean isPipe(BlockState state) {
        return state.getBlock() instanceof WalkerPipeBlock || state.getBlock() instanceof EncasedWalkerPipeBlock;
    }

    @Nullable
    private static IFluidHandler handler(Level level, BlockPos pos, Direction face) {
        IFluidHandler sided = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, face);
        if (sided != null) return sided;
        // Also support older tanks that directly implement the interface.
        return level.getBlockEntity(pos) instanceof IFluidHandler direct ? direct : null;
    }

    /** Watch the boundary too, so a newly placed tank or pipe can extend a previously empty branch. */
    WalkerPipeNetwork(ServerLevel level, BlockPos proxy, WalkerCoreBlockEntity core) {
        corePos = core.getBlockPos();
        Set<BlockPos> watched = new HashSet<>();
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(proxy);
        visited.add(proxy);
        while (!queue.isEmpty()) {
            BlockPos from = queue.removeFirst();
            BlockState fromState = level.getBlockState(from);
            for (Direction side : SIDES) {
                if (EncasedWalkerPipeBlock.isSealed(fromState, side)) continue;
                BlockPos pos = from.relative(side);
                if (visited.contains(pos)) continue;
                if (watched.add(pos)) level.registerCapabilityListener(pos, boundaryChanged);
                if (!level.hasChunkAt(pos)) continue;
                BlockState target = level.getBlockState(pos);
                Direction face = side.getOpposite();
                if (isPipe(target)) {
                    if (EncasedWalkerPipeBlock.isSealed(target, face)) continue;
                    visited.add(pos);
                    queue.addLast(pos);
                } else if (!(target.getBlock() instanceof CombatWalkerEnergyProxyBlock) && !pos.equals(corePos)) {
                    // Check every reachable face. The first one may be a motor's shaft or panel.
                    IFluidHandler endpoint = handler(level, pos, face);
                    if (endpoint != null) {
                        ports.add(new Port(pos, face));
                        level.registerCapabilityListener(pos, portChanged);
                        bind(level, pos, endpoint);
                    }
                }
            }
        }
        level.registerCapabilityListener(corePos, portChanged);
        BlockPos rearPos = WalkerFuel.tankPos(core);
        level.registerCapabilityListener(rearPos, boundaryChanged);
        hasRearTank = level.hasChunkAt(rearPos) && level.getBlockState(rearPos).is(FLUID_TANKS);
        if (hasRearTank) level.registerCapabilityListener(rearPos, portChanged);
        bindWalkerFuel(level, core);
    }

    private void bind(ServerLevel level, BlockPos pos, IFluidHandler endpoint) {
        if (level.getBlockState(pos).is(FLUID_TANKS)) {
            addSource(endpoint);
        } else if (receivers.add(endpoint)) {
            outputs.add(endpoint);
        }
    }

    private void addSource(IFluidHandler tank) {
        if (!tanks.add(tank)) return;
        if (tank instanceof CreativeSmartFluidTank) sources.addFirst(tank);
        else sources.add(tank);
    }

    private void bindWalkerFuel(ServerLevel level, WalkerCoreBlockEntity core) {
        // WalkerFuel.tank accepts any fluid capability, including a machine touching the core's rear.
        BlockPos rear = WalkerFuel.tankPos(core);
        if (hasRearTank && level.hasChunkAt(rear) && level.getBlockState(rear).is(FLUID_TANKS)) {
            IFluidHandler tank = WalkerFuel.tank(core);
            if (tank != null) addSource(tank);
        }
        // Draw from the walker's own fuel last, after external storage.
        addSource(core.lavaTank);
    }

    boolean needsScan() {
        return topologyDirty;
    }

    /** In combat only rebind existing faces if their capabilities were invalidated. Never walk pipes here. */
    void refreshHandlers(ServerLevel level, WalkerCoreBlockEntity core) {
        if (!handlersDirty) return;
        handlersDirty = false;
        sources.clear();
        outputs.clear();
        tanks.clear();
        receivers.clear();
        for (Port port : ports) {
            if (!level.hasChunkAt(port.pos())) continue;
            IFluidHandler endpoint = handler(level, port.pos(), port.face());
            if (endpoint != null) bind(level, port.pos(), endpoint);
        }
        bindWalkerFuel(level, core);
    }

    WalkerLavaStorage lavaStorage() {
        return WalkerLavaStorage.measure(tanks);
    }
}
