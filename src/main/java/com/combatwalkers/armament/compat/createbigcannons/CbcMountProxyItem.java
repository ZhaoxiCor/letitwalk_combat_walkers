package com.combatwalkers.armament.compat.createbigcannons;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

import java.util.List;

/** Block item for the CBC cannon mount proxy, carrying usage tooltips. */
public class CbcMountProxyItem extends BlockItem {
    private static final String TOOLTIP_PREFIX = "tooltip.letitwalk_combat_walkers.cbc_mount_proxy.";

    public CbcMountProxyItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable(TOOLTIP_PREFIX + "summary").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable(TOOLTIP_PREFIX + "bind").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable(TOOLTIP_PREFIX + "unbind").withStyle(ChatFormatting.DARK_GRAY));
    }
}
