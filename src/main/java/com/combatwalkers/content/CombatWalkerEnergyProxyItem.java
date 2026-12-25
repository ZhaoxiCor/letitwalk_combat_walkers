package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.List;

/**
 * Block item for the energy proxy. Refuses placement off a combat walker,
 * mirroring the weapon proxy placement rules.
 */
public class CombatWalkerEnergyProxyItem extends BlockItem {
    public CombatWalkerEnergyProxyItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(level, context.getClickedPos());
        if (core == null) {
            if (player != null && !level.isClientSide) {
                player.displayClientMessage(
                        Component.translatable("message.letitwalk_combat_walkers.controller_only_on_walker"), true);
            }
            return InteractionResult.FAIL;
        }
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            if (player != null && !level.isClientSide) {
                player.displayClientMessage(
                        Component.translatable("message.letitwalk_combat_walkers.weapon_proxy_requires_combat_walker"),
                        true);
            }
            return InteractionResult.FAIL;
        }
        CombatWalkerState state = access.getCombatWalkerState();
        if (level instanceof ServerLevel server && CombatWalkerEnergyProxyBlockEntity.hasActiveProxy(server, state)) {
            if (player != null) {
                player.displayClientMessage(
                        Component.translatable(
                                "message.letitwalk_combat_walkers.energy_proxy_already_installed"), true);
            }
            return InteractionResult.FAIL;
        }
        InteractionResult result = super.useOn(context);
        if (!level.isClientSide && result.consumesAction() && state != null) {
            BlockPos placedPos = context.getClickedPos().relative(context.getClickedFace());
            if (level.getBlockEntity(placedPos) instanceof CombatWalkerEnergyProxyBlockEntity) {
                // Bind immediately so a second proxy cannot be placed before the next tick.
                state.setEnergyProxyPos(placedPos);
                core.setChanged();
            }
        }
        return result;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.combat_walker_energy_proxy.summary")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.combat_walker_energy_proxy.lava")
                .withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.combat_walker_energy_proxy.water")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
