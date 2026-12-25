package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import org.jetbrains.annotations.Nullable;

/**
 * Combat Walker Energy Proxy.
 *
 * Placed on a combat walker like the weapon proxy. Only one energy proxy may
 * serve a given walker. Every 5 server ticks it looks for the combat walker
 * core in the containing Sable sub-level, checks whether a boost is needed,
 * and only then pulls lava / water from fluid containers adjacent to this block:
 * <ul>
 *     <li>Lava accelerates capacitor recharge from 0.1/s to 1/s, and is only
 *     drawn while the capacitor is not full.</li>
 *     <li>Water accelerates heat dissipation from 0.1/s to 1/s, and is only
 *     drawn while the walker has heat to dissipate.</li>
 * </ul>
 * A supply pulls up to 5 mB at once and prepays 5 boosted walker ticks
 * (1 mB per boosted tick). The proxy holds no fluid buffer of its own.
 */
public class CombatWalkerEnergyProxyBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    public CombatWalkerEnergyProxyBlock(Properties properties) {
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

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CombatWalkerEnergyProxyBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                  BlockEntityType<T> type) {
        if (level.isClientSide) {
            return null;
        }
        return (tickLevel, pos, tickState, blockEntity) -> {
            if (blockEntity instanceof CombatWalkerEnergyProxyBlockEntity proxy) {
                CombatWalkerEnergyProxyBlockEntity.serverTick(tickLevel, pos, proxy);
            }
        };
    }
}
