package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import net.createmod.catnip.math.VoxelShaper;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

public final class LavaMotorBlock extends HorizontalKineticBlock implements IBE<LavaMotorBlockEntity> {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShaper SHAPE = VoxelShaper.forHorizontal(Shapes.or(
            box(1, 0, 2, 15, 3, 14), box(2, 2, 4, 14, 14, 15),
            box(4, 14, 5, 12, 15, 12), box(4, 4, 3, 12, 12, 4),
            box(0, 4, 4, 16, 12, 12), box(3, 3, 15, 13, 13, 16),
            box(6, 6, 0, 10, 10, 4)), Direction.NORTH);

    public LavaMotorBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.lava_motor.ports")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.lava_motor.pilot")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.lava_motor.output",
                LavaMotorBlockEntity.STRESS_PER_RPM, LavaMotorBlockEntity.REFERENCE_RPM,
                (double) LavaMotorBlockEntity.REFERENCE_RPM / LavaMotorBlockEntity.RPM_TICKS_PER_MB)
                .withStyle(ChatFormatting.DARK_GRAY));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        if (context.getPlayer() != null && context.getPlayer().isShiftKeyDown())
            return defaultBlockState().setValue(FACING, context.getHorizontalDirection());
        Direction shaft = getPreferredHorizontalFacing(context);
        return shaft == null ? super.getStateForPlacement(context) : defaultBlockState().setValue(FACING, shaft);
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
        super.onPlace(state, level, pos, oldState, moving);
        if (oldState.is(this) && getRotationAxis(oldState) != getRotationAxis(state))
            level.invalidateCapabilities(pos);
    }

    @Override
    protected boolean areStatesKineticallyEquivalent(BlockState oldState, BlockState newState) {
        return oldState.is(this) && newState.is(this) && oldState.getValue(FACING) == newState.getValue(FACING);
    }

    @Override
    public boolean hasShaftTowards(LevelReader level, BlockPos pos, BlockState state, Direction face) {
        return face == state.getValue(FACING);
    }

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(FACING).getAxis();
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE.get(state.getValue(FACING));
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    public Class<LavaMotorBlockEntity> getBlockEntityClass() {
        return LavaMotorBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends LavaMotorBlockEntity> getBlockEntityType() {
        return ModRegistry.LAVA_MOTOR_BLOCK_ENTITY.get();
    }
}
