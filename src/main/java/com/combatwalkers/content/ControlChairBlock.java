package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.entity.ControlChairSeatEntity;
import dev.letitwalk.content.PilotControlsBlock;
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
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Combat Walker Control Chair.
 *
 * Appearance is based on Create: Interiors' kelp_chair. The block entity extends
 * let_it_walk's PilotControlsBlockEntity, so the stock pilot_controls screens,
 * frequency slots, redstone keys and WalkerControlPayload server handling all work
 * unchanged. Sitting on the chair starts piloting automatically client-side.
 */
public class ControlChairBlock extends PilotControlsBlock {
    private static final VoxelShape SHAPE_NS = Shapes.or(
            Block.box(0.0, 5.0, 0.0, 16.0, 13.0, 16.0),
            Block.box(0.0, 0.0, 4.0, 16.0, 5.0, 12.0));
    private static final VoxelShape SHAPE_EW = Shapes.or(
            Block.box(0.0, 5.0, 0.0, 16.0, 13.0, 16.0),
            Block.box(4.0, 0.0, 0.0, 12.0, 5.0, 16.0));

    public ControlChairBlock(Properties properties) {
        super(properties);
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
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapeOf(state);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapeOf(state);
    }

    private static VoxelShape shapeOf(BlockState state) {
        return state.getValue(FACING).getAxis() == Direction.Axis.Z ? SHAPE_NS : SHAPE_EW;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ControlChairBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return interact(level, pos, player);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        InteractionResult result = interact(level, pos, player);
        return result == InteractionResult.PASS
                ? ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
                : ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    private static InteractionResult interact(Level level, BlockPos pos, Player player) {
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide && player instanceof ServerPlayer serverPlayer
                    && level.getBlockEntity(pos) instanceof ControlChairBlockEntity chair) {
                serverPlayer.openMenu(chair, buf -> {
                    buf.writeBlockPos(pos);
                    buf.writeBoolean(chair.isTorsoHeightStabilization());
                });
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }

        if (!(level instanceof ServerLevel serverLevel) || player.isPassenger()) {
            return InteractionResult.CONSUME;
        }

        AABB search = new AABB(pos).inflate(1.0);
        List<ControlChairSeatEntity> seats = serverLevel.getEntitiesOfClass(
                ControlChairSeatEntity.class, search, seat -> pos.equals(seat.chairPos()));
        for (ControlChairSeatEntity existing : seats) {
            if (!existing.getPassengers().isEmpty()) {
                return InteractionResult.CONSUME;
            }
            existing.discard();
        }

        ControlChairSeatEntity seat = new ControlChairSeatEntity(ModRegistry.CONTROL_CHAIR_SEAT.get(), serverLevel);
        seat.setChairPos(pos);
        seat.setPos(pos.getX() + 0.5, pos.getY() + ControlChairSeatEntity.SEAT_Y_OFFSET, pos.getZ() + 0.5);
        serverLevel.addFreshEntity(seat);
        player.startRiding(seat, true);
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel) {
            ChairFaceSignals.clearChair(serverLevel, pos);
            ChairRedstoneChannels.clearChair(serverLevel, pos);
            AABB search = new AABB(pos).inflate(1.0);
            List<ControlChairSeatEntity> seats = serverLevel.getEntitiesOfClass(
                    ControlChairSeatEntity.class, search, seat -> pos.equals(seat.chairPos()));
            for (ControlChairSeatEntity seat : seats) {
                seat.ejectPassengers();
                seat.discard();
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
