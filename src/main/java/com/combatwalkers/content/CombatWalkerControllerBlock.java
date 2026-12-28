package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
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
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Combat Walker Controller.
 *
 * Placing this block onto a Let it Walk walker (i.e. into its Sable sub-level
 * structure) converts that walker into a combat walker. Right-click opens the
 * controller GUI (construction mode toggle + pose config). All combat stats
 * live on the walker core so they persist and sync with the walker itself.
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
        return openController(level, pos, player);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        return openController(level, pos, player) == InteractionResult.PASS
                ? ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
                : ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    private static InteractionResult openController(Level level, BlockPos pos, Player player) {
        if (!level.isClientSide && level instanceof ServerLevel server && player instanceof ServerPlayer serverPlayer) {
            CombatWalkerControllerMenu.open(server, serverPlayer, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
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
        return root == null ? null : findWalkerCoreInSubLevel(level, root);
    }

    /**
     * Finds the walker core owning the given sub-level. Handles both the main
     * hull sub-level (containing the core) and leg/carried sub-levels.
     */
    @Nullable
    public static WalkerCoreBlockEntity findWalkerCoreInSubLevel(Level level, SubLevel root) {
        if (root == null || root.isRemoved()) {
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
            WalkerCoreBlockEntity direct = coreInSubLevel(level, sub);
            if (direct != null) {
                return direct;
            }
        }

        // Placed on a leg/carried sub-level: locate the walker core that owns this sub-level.
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return null;
        }
        UUID rootId = root.getUniqueId();
        for (SubLevel sub : container.getAllSubLevels()) {
            if (sub.isRemoved()) {
                continue;
            }
            WalkerCoreBlockEntity core = coreInSubLevel(level, sub);
            if (core != null && ownsSubLevel(level, core, rootId)) {
                return core;
            }
        }
        return null;
    }

    @Nullable
    private static WalkerCoreBlockEntity coreInSubLevel(Level level, SubLevel sub) {
        if (sub.isRemoved()) {
            return null;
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
        return null;
    }

    private static boolean ownsSubLevel(Level level, WalkerCoreBlockEntity core, UUID subLevelId) {
        SubLevel hull = Sable.HELPER.getContaining(level, core.getBlockPos());
        if (hull != null && hull.getUniqueId().equals(subLevelId)) {
            return true;
        }
        for (LegRuntime leg : core.legs) {
            if (leg.built != null && leg.built.segments.contains(subLevelId)) {
                return true;
            }
        }
        return core.carried.containsKey(subLevelId);
    }

    /**
     * Checks the loaded sub-levels owned by this walker for its main controller.
     * This is only used during item placement, so legacy saves without an
     * installation marker are handled without adding a per-tick structure scan.
     */
    public static boolean hasMainController(Level level, WalkerCoreBlockEntity core) {
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        Set<SubLevel> owned = WalkerWeaponSystem.walkerSubLevels(core, level);
        if (container != null) {
            for (UUID id : core.carried.keySet()) {
                SubLevel sub = container.getSubLevel(id);
                if (sub != null && !sub.isRemoved()) {
                    owned.add(sub);
                }
            }
        }
        for (SubLevel sub : owned) {
            if (containsController(sub)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsController(SubLevel sub) {
        for (PlotChunkHolder holder : sub.getPlot().getLoadedChunks()) {
            for (LevelChunkSection section : holder.getChunk().getSections()) {
                if (!section.maybeHas(state -> state.getBlock() instanceof CombatWalkerControllerBlock)) {
                    continue;
                }
                // A palette can retain entries for blocks already removed.
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            if (section.getBlockState(x, y, z).getBlock() instanceof CombatWalkerControllerBlock) {
                                return true;
                            }
                        }
                    }
                }
            }
        }
        return false;
    }
}
