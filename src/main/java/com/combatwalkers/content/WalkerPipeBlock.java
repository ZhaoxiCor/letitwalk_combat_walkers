package com.combatwalkers.content;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.content.decoration.encasing.EncasableBlock;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.UnaryOperator;

/** Six independent connections. The proxy handles fluid transfer, so pipes need no ticker or tank. */
public final class WalkerPipeBlock extends PipeBlock implements EncasableBlock, IWrenchable {
    public static final MapCodec<WalkerPipeBlock> CODEC = simpleCodec(WalkerPipeBlock::new);

    public WalkerPipeBlock(Properties properties) {
        super(3.0F / 16.0F, properties);
        registerDefaultState(stateDefinition.any()
                .setValue(DOWN, false).setValue(UP, false)
                .setValue(NORTH, false).setValue(SOUTH, false)
                .setValue(WEST, false).setValue(EAST, false));

        // Add the wider hub and end collars to vanilla's cached six-pixel pipe shapes.
        VoxelShape hub = box(4, 4, 4, 12, 12, 12);
        VoxelShape[] collars = {
                box(4, 0, 4, 12, 2, 12), box(4, 14, 4, 12, 16, 12),
                box(4, 4, 0, 12, 12, 2), box(4, 4, 14, 12, 12, 16),
                box(0, 4, 4, 2, 12, 12), box(14, 4, 4, 16, 12, 12)
        };
        for (int mask = 0; mask < shapeByIndex.length; mask++) {
            VoxelShape shape = Shapes.or(shapeByIndex[mask], hub);
            for (int i = 0; i < collars.length; i++) {
                if ((mask & (1 << i)) != 0) shape = Shapes.or(shape, collars[i]);
            }
            shapeByIndex[mask] = shape;
        }
    }

    @Override
    protected MapCodec<WalkerPipeBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(DOWN, UP, NORTH, SOUTH, WEST, EAST);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        return tryEncase(state, level, pos, stack, player, hand, hit);
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.PASS;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = defaultBlockState();
        BlockPos pos = context.getClickedPos();
        for (Direction side : Direction.values()) {
            state = state.setValue(PROPERTY_BY_DIRECTION.get(side),
                    WalkerPipeNetwork.canConnect(context.getLevel(), pos.relative(side), side.getOpposite()));
        }
        return state;
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction side, BlockState neighbor, LevelAccessor level,
                                     BlockPos pos, BlockPos neighborPos) {
        boolean connected = level instanceof Level world
                ? WalkerPipeNetwork.canConnect(world, neighborPos, side.getOpposite())
                : neighbor.getBlock() instanceof CombatWalkerEnergyProxyBlock
                        || WalkerPipeNetwork.isPipe(neighbor) && !EncasedWalkerPipeBlock.isSealed(neighbor, side.getOpposite());
        return state.setValue(PROPERTY_BY_DIRECTION.get(side), connected);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        // Unlike tanks, pipes have no block entity to invalidate the watched position automatically.
        if (!level.isClientSide && !oldState.is(this)) level.invalidateCapabilities(pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!level.isClientSide && !newState.is(this)) level.invalidateCapabilities(pos);
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return transform(state, rotation::rotate);
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return transform(state, mirror::mirror);
    }

    private static BlockState transform(BlockState state, UnaryOperator<Direction> operation) {
        BlockState result = state;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            result = result.setValue(PROPERTY_BY_DIRECTION.get(operation.apply(side)),
                    state.getValue(PROPERTY_BY_DIRECTION.get(side)));
        }
        return result;
    }
}
