package com.combatwalkers.armament.compat.createbigcannons;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * CBC cannon mount proxy block.
 *
 * <ul>
 *     <li>Placed next to exactly one free CBC cannon mount: binds automatically.</li>
 *     <li>Empty-hand right-click: cycles the binding through adjacent CBC mounts.</li>
 *     <li>Sneak + empty-hand right-click: unbinds; an actively controlled mount
 *     first returns to its default pose and then resumes native control.</li>
 * </ul>
 */
public class CbcMountProxyBlock extends Block implements EntityBlock {
    private static final String MESSAGE_PREFIX = "message.letitwalk_combat_walkers.cbc_mount_proxy.";

    public CbcMountProxyBlock(Properties properties) {
        super(properties);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CbcMountProxyBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                  BlockEntityType<T> type) {
        if (level.isClientSide) {
            return null;
        }
        return (tickLevel, pos, tickState, blockEntity) -> {
            if (blockEntity instanceof CbcMountProxyBlockEntity proxy) {
                proxy.serverTick();
            }
        };
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer,
                            ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof CbcMountProxyBlockEntity proxy) {
            proxy.autoBindOnPlacement();
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(level.getBlockEntity(pos) instanceof CbcMountProxyBlockEntity proxy)) {
            return InteractionResult.PASS;
        }
        if (player.isShiftKeyDown()) {
            message(player, proxy.unbind() ? "unbound" : "nothing_to_unbind");
        } else {
            BlockPos bound = proxy.cycleBinding();
            message(player, bound != null ? "bound" : "no_candidates");
        }
        return InteractionResult.CONSUME;
    }

    private static void message(Player player, String suffix) {
        if (player instanceof ServerPlayer serverPlayer) {
            serverPlayer.displayClientMessage(Component.translatable(MESSAGE_PREFIX + suffix)
                    .withStyle(ChatFormatting.GRAY), true);
        }
    }
}
