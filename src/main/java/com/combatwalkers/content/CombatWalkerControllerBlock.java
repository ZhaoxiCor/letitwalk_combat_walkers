package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Combat Walker Controller.
 *
 * Placing this block onto a Let it Walk walker (i.e. into its Sable sub-level
 * structure) converts that walker into a combat walker. The combat stats live
 * on the walker core so they persist and sync with the walker itself.
 */
public class CombatWalkerControllerBlock extends Block {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    public CombatWalkerControllerBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        // Fallback for placements that bypass the item (e.g. /setblock).
        if (!level.isClientSide && !state.is(oldState.getBlock())) {
            WalkerCoreBlockEntity core = findWalkerCore(level, pos);
            if (core instanceof CombatWalkerAccess access) {
                access.convertToCombatWalker();
            }
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (!level.isClientSide) {
            WalkerCoreBlockEntity core = findWalkerCore(level, pos);
            CombatWalkerState combat = core instanceof CombatWalkerAccess access
                    ? access.getCombatWalkerState() : null;
            if (combat == null) {
                player.displayClientMessage(
                        Component.translatable("message.letitwalk_combat_walkers.controller_not_bound"), true);
            } else {
                player.displayClientMessage(statusMessage(combat), false);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static Component statusMessage(CombatWalkerState state) {
        Component message = Component.translatable("message.letitwalk_combat_walkers.combat_status",
                format(state.armor()), format(state.maxArmor()),
                format(state.shield()), format(state.maxShield()),
                format(state.capacitance()), format(state.maxCapacitance()),
                format(state.cpu()), format(state.maxCpu()),
                format(state.powerGrid()), format(state.maxPowerGrid()));
        if (state.isDestroyed()) {
            return message.copy().append(Component.translatable(
                    "message.letitwalk_combat_walkers.combat_status.destroyed"));
        }
        return message;
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    /**
     * Finds the walker core in the Sable sub-level containing {@code pos}.
     * Works on both server and client levels.
     */
    @Nullable
    public static WalkerCoreBlockEntity findWalkerCore(Level level, BlockPos pos) {
        SubLevel root = Sable.HELPER.getContaining(level, pos);
        if (root == null) {
            for (Direction direction : Direction.values()) {
                root = Sable.HELPER.getContaining(level, pos.relative(direction));
                if (root != null) {
                    break;
                }
            }
        }
        if (root == null) {
            return null;
        }
        Set<SubLevel> candidates = new LinkedHashSet<>();
        candidates.add(root);
        candidates.addAll(SubLevelHelper.getConnectedChain(root));
        ArrayDeque<SubLevel> queue = new ArrayDeque<>(candidates);
        while (!queue.isEmpty()) {
            SubLevel current = queue.poll();
            Iterable<BlockEntitySubLevelActor> actors = current.getPlot().getBlockEntityActors();
            if (actors == null) {
                continue;
            }
            for (BlockEntitySubLevelActor actor : actors) {
                Iterable<SubLevel> dependencies = actor.sable$getLoadingDependencies();
                if (dependencies == null) {
                    continue;
                }
                for (SubLevel dependency : dependencies) {
                    if (dependency != null && candidates.add(dependency)) {
                        queue.add(dependency);
                    }
                }
            }
        }
        for (SubLevel sub : candidates) {
            if (sub.isRemoved()) {
                continue;
            }
            BlockPos tracked = WalkerTracker.coreOf(sub);
            if (tracked != null) {
                WalkerCoreBlockEntity core = WalkerCoreBlockEntity.at(level, tracked);
                if (core != null && !core.isRemoved()) {
                    return core;
                }
            }
            for (PlotChunkHolder holder : sub.getPlot().getLoadedChunks()) {
                for (BlockEntity blockEntity : List.copyOf(holder.getChunk().getBlockEntities().values())) {
                    WalkerCoreBlockEntity core = WalkerCoreBlockEntity.of(blockEntity);
                    if (core != null && !core.isRemoved()) {
                        return core;
                    }
                }
            }
        }
        return null;
    }
}
