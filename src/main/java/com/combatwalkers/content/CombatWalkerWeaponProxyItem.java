package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Block item for the weapon proxy. Refuses placement off a combat walker.
 */
public class CombatWalkerWeaponProxyItem extends BlockItem {
    public CombatWalkerWeaponProxyItem(Block block, Properties properties) {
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
        return super.useOn(context);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.combat_walker_weapon_proxy.summary")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.combat_walker_weapon_proxy.ammo")
                .withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.combat_walker_weapon_proxy.recover")
                .withStyle(ChatFormatting.GRAY));
    }
}
