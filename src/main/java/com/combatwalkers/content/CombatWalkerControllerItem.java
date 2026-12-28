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
 * Combat Walker Controller item. Refuses placement off a Let it Walk walker;
 * placing it on a walker converts that walker into a combat walker.
 */
public class CombatWalkerControllerItem extends BlockItem {
    public CombatWalkerControllerItem(Block block, Properties properties) {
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
        boolean wasCombatWalker = core instanceof CombatWalkerAccess access && access.isCombatWalker();
        if (wasCombatWalker && CombatWalkerControllerBlock.hasMainController(level, core)) {
            if (player != null && !level.isClientSide) {
                player.displayClientMessage(
                        Component.translatable("message.letitwalk_combat_walkers.controller_already_combat"), true);
            }
            return InteractionResult.FAIL;
        }

        InteractionResult result = super.useOn(context);
        if (result.consumesAction() && core instanceof CombatWalkerAccess access) {
            // onPlace may already have converted; convertToCombatWalker is idempotent.
            access.convertToCombatWalker();
            if (!wasCombatWalker && player != null && !level.isClientSide && access.isCombatWalker()) {
                player.displayClientMessage(
                        Component.translatable("message.letitwalk_combat_walkers.controller_converted"), false);
            }
        }
        return result;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.combat_walker_controller.summary")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.combat_walker_controller.status")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
