package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
 * Block item for a combat walker controller. Refuses placement off a converted
 * combat walker and allows at most one matching controller block per walker.
 */
public class CombatWalkerEquipmentBlockItem extends BlockItem {
    public static final String TOOLTIP_PREFIX = "tooltip.letitwalk_combat_walkers.";

    private final WalkerEquipmentSlot slot;

    public CombatWalkerEquipmentBlockItem(Block block, Properties properties, WalkerEquipmentSlot slot) {
        super(block, properties);
        this.slot = slot;
    }

    public WalkerEquipmentSlot slot() {
        return slot;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(level, context.getClickedPos());
        if (core == null) {
            if (player != null && !level.isClientSide) {
                sendMessage(player,
                        Component.translatable("message.letitwalk_combat_walkers.controller_only_on_walker"), true);
            }
            return InteractionResult.FAIL;
        }
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            if (player != null && !level.isClientSide) {
                sendMessage(player, Component.translatable(
                        "message.letitwalk_combat_walkers.equipment_requires_combat_walker"), true);
            }
            return InteractionResult.FAIL;
        }
        if (level instanceof ServerLevel && WalkerEquipmentRules.slotOccupied(core, slot)) {
            if (player != null) {
                sendMessage(player, Component.translatable(alreadyInstalledKey()), true);
            }
            return InteractionResult.FAIL;
        }
        InteractionResult result = super.useOn(context);
        if (!level.isClientSide && result.consumesAction()) {
            BlockPos placedPos = context.getClickedPos().relative(context.getClickedFace());
            if (level.getBlockState(placedPos).getBlock() == this.getBlock()) {
                WalkerEquipmentRules.bindPlaced(level, placedPos, slot);
                if (player != null) {
                    sendMessage(player, Component.translatable(installedKey()), true);
                }
            }
        }
        return result;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        String base = TOOLTIP_PREFIX + slot.serializedName() + ".";
        tooltip.add(Component.translatable(base + "summary").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable(base + "function").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable(base + "load",
                        CombatWalkerCoreItem.fmt(WalkerEquipmentSlot.CPU_LOAD),
                        CombatWalkerCoreItem.fmt(WalkerEquipmentSlot.POWER_GRID_LOAD))
                .withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable(base + "missing").withStyle(ChatFormatting.RED));
        tooltip.add(Component.translatable(base + "placement").withStyle(ChatFormatting.DARK_GRAY));
    }

    private String installedKey() {
        return "message.letitwalk_combat_walkers." + (slot == WalkerEquipmentSlot.RADAR_CONTROLLER
                ? "radar_controller_installed" : "auxiliary_lock_controller_installed");
    }

    private String alreadyInstalledKey() {
        return "message.letitwalk_combat_walkers." + (slot == WalkerEquipmentSlot.RADAR_CONTROLLER
                ? "radar_controller_already_installed" : "auxiliary_lock_controller_already_installed");
    }

    private static void sendMessage(Player player, Component message, boolean actionBar) {
        if (player instanceof ServerPlayer serverPlayer && serverPlayer.connection == null) {
            return;
        }
        player.displayClientMessage(message, actionBar);
    }
}
