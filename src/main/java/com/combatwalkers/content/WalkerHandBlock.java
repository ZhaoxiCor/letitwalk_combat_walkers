package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.BuiltLegAssembler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Walker Hand: a limb-end block for walker arms, analogous to Let it Walk's
 * four foot blocks. It can only be placed on the open end of an arm chain
 * (see {@link WalkerHandPlacement}). {@code FACING} points outward from the
 * arm and is the hand's aim axis: when a weapon is gripped later, its muzzle
 * points along this axis. {@code OPEN} lets the fist model open its fingers.
 */
public class WalkerHandBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = DirectionalBlock.FACING;
    /** Horizontal direction the back of the hand faces (outward from the walker). */
    public static final DirectionProperty OUTWARD = DirectionProperty.create(
            "outward", direction -> direction.getAxis().isHorizontal());
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;

    private static final VoxelShape SHAPE = Shapes.block();

    public WalkerHandBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.DOWN)
                .setValue(OUTWARD, Direction.NORTH)
                .setValue(OPEN, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, OUTWARD, OPEN);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                                  CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)))
                .setValue(OUTWARD, rotation.rotate(state.getValue(OUTWARD)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)))
                .setValue(OUTWARD, mirror.mirror(state.getValue(OUTWARD)));
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        if (context.replacingClickedOnBlock()) {
            return null;
        }
        Direction facing = context.getClickedFace();
        BlockState candidate = defaultBlockState().setValue(FACING, facing);
        if (!WalkerHandPlacement.canPlace(context.getLevel(), context.getClickedPos(), candidate)) {
            return null;
        }
        Direction outward = WalkerHandPlacement.resolveOutward(context.getLevel(), context.getClickedPos(), facing);
        return outward != null ? candidate.setValue(OUTWARD, outward) : candidate;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide && !movedByPiston) {
            BuiltLegAssembler.markEdited();
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (!level.isClientSide && !movedByPiston && !state.is(newState.getBlock())) {
            BuiltLegAssembler.markEdited();
            // The ammo filter mark belongs to this physical hand. A player
            // break still refunds the weapon and live rounds afterwards
            // through onDestroyedByPlayer; clearing only the mark here keeps
            // that recovery path intact.
            WalkerWeaponConfigCleanup.clearHandAmmoFilterAt(level, pos);
        }
    }

    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player,
                                       boolean willHarvest, FluidState fluid) {
        // Resolve the owner before the arm is edited. Only a successful player
        // removal can refund items. Sable moving a plot must not mint a copy.
        WalkerCoreBlockEntity core = level instanceof ServerLevel
                ? CombatWalkerControllerBlock.findWalkerCore(level, pos) : null;
        boolean removed = super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
        if (removed && level instanceof ServerLevel server && player instanceof ServerPlayer recipient
                && core instanceof CombatWalkerAccess access && access.isCombatWalker()) {
            WalkerWeaponState weapons = access.getWeaponState();
            if (weapons != null && weapons.handEntry(pos) != null) {
                BlockPos proxy = WalkerWeaponSystem.resolveSupplyProxy(server, core, weapons);
                WalkerWeaponRefund.returnHand(recipient, server, core, weapons, pos, proxy);
            }
        }
        return removed;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WalkerHandBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                  BlockEntityType<T> type) {
        if (!level.isClientSide) {
            return null;
        }
        return (lvl, pos, st, be) -> {
            if (be instanceof WalkerHandBlockEntity hand) {
                hand.tickClient(st);
            }
        };
    }
}
