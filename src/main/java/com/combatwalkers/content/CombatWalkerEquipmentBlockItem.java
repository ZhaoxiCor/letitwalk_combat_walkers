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
 * Block item for installed combat-walker equipment. Refuses placement off a
 * converted combat walker and allows at most one matching equipment block per
 * walker.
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
                sendMessage(player, alreadyInstalledMessage(), true);
            }
            return InteractionResult.FAIL;
        }
        InteractionResult result = super.useOn(context);
        if (!level.isClientSide && result.consumesAction()) {
            BlockPos placedPos = context.getClickedPos().relative(context.getClickedFace());
            if (level.getBlockState(placedPos).getBlock() == this.getBlock()) {
                WalkerEquipmentRules.bindPlaced(level, placedPos, slot);
                if (player != null) {
                    sendMessage(player, installedMessage(), true);
                }
            }
        }
        return result;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        if (slot.isHealthEquipment()) {
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "health.summary").withStyle(ChatFormatting.GRAY));
            if (slot.isShieldRecharger()) {
                tooltip.add(Component.translatable(TOOLTIP_PREFIX + "health.shield",
                                CombatWalkerCoreItem.fmt(slot.energyCost()),
                                CombatWalkerCoreItem.fmt(slot.restoreAmount()),
                                CombatWalkerCoreItem.fmt(WalkerHealthEquipment.COOLDOWN_SECONDS))
                        .withStyle(ChatFormatting.AQUA));
            } else {
                tooltip.add(Component.translatable(TOOLTIP_PREFIX + "health.armor",
                                CombatWalkerCoreItem.fmt(WalkerHealthEquipment.COOLDOWN_SECONDS),
                                CombatWalkerCoreItem.fmt(slot.energyCost()),
                                CombatWalkerCoreItem.fmt(slot.restoreAmount()))
                        .withStyle(ChatFormatting.AQUA));
            }
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "health.load",
                            CombatWalkerCoreItem.fmt(slot.cpuLoad()),
                            CombatWalkerCoreItem.fmt(slot.powerGridLoad()))
                    .withStyle(ChatFormatting.GOLD));
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "health.standby").withStyle(ChatFormatting.DARK_GRAY));
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "health.placement").withStyle(ChatFormatting.DARK_GRAY));
            return;
        }
        if (slot.isAmplifier()) {
            String pool = slot.isShieldAmplifier() ? "shield" : "armor";
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "amplifier.summary")
                    .withStyle(ChatFormatting.GRAY));
            if (slot.isRedstoneAmplifier()) {
                tooltip.add(Component.translatable(TOOLTIP_PREFIX + "amplifier.redstone." + pool,
                                CombatWalkerCoreItem.fmt(slot.energyCost()),
                                percent(slot.damageReduction()),
                                CombatWalkerCoreItem.fmt(slot.durationTicks() / 20.0D))
                        .withStyle(ChatFormatting.AQUA));
                tooltip.add(Component.translatable(TOOLTIP_PREFIX + "amplifier.redstone.cycle")
                        .withStyle(ChatFormatting.AQUA));
            } else {
                tooltip.add(Component.translatable(TOOLTIP_PREFIX + "amplifier.passive." + pool,
                                percent(slot.damageReduction()))
                        .withStyle(ChatFormatting.AQUA));
            }
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "amplifier.load",
                            CombatWalkerCoreItem.fmt(slot.cpuLoad()),
                            CombatWalkerCoreItem.fmt(slot.powerGridLoad()))
                    .withStyle(ChatFormatting.GOLD));
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "amplifier.stack")
                    .withStyle(ChatFormatting.DARK_GRAY));
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "health.placement")
                    .withStyle(ChatFormatting.DARK_GRAY));
            return;
        }
        if (slot.isMiner()) {
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "miner.summary")
                    .withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "miner.trigger",
                            CombatWalkerCoreItem.fmt(slot.energyCost()))
                    .withStyle(ChatFormatting.AQUA));
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "miner.stats",
                            CombatWalkerCoreItem.fmt(slot.minerRange()),
                            slot.filterSlotCount(),
                            slot.maxConcurrentBlocks(),
                            CombatWalkerCoreItem.fmt(slot.toolSpeed()))
                    .withStyle(ChatFormatting.AQUA));
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "miner.load",
                            CombatWalkerCoreItem.fmt(slot.cpuLoad()),
                            CombatWalkerCoreItem.fmt(slot.powerGridLoad()))
                    .withStyle(ChatFormatting.GOLD));
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "miner.filter",
                            slot.filterSlotCount()).withStyle(ChatFormatting.DARK_GRAY));
            tooltip.add(Component.translatable(TOOLTIP_PREFIX + "miner.placement")
                    .withStyle(ChatFormatting.DARK_GRAY));
            return;
        }
        String base = TOOLTIP_PREFIX + slot.serializedName() + ".";
        tooltip.add(Component.translatable(base + "summary").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable(base + "function").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable(base + "load",
                        CombatWalkerCoreItem.fmt(slot.cpuLoad()),
                        CombatWalkerCoreItem.fmt(slot.powerGridLoad()))
                .withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable(base + "missing").withStyle(ChatFormatting.RED));
        tooltip.add(Component.translatable(base + "placement").withStyle(ChatFormatting.DARK_GRAY));
    }

    private String installedKey() {
        if (slot == WalkerEquipmentSlot.RADAR_CONTROLLER) {
            return "message.letitwalk_combat_walkers.radar_controller_installed";
        }
        if (slot == WalkerEquipmentSlot.MISSILE_RADAR_CONTROLLER) {
            return "message.letitwalk_combat_walkers.missile_radar_controller_installed";
        }
        if (slot == WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER) {
            return "message.letitwalk_combat_walkers.auxiliary_lock_controller_installed";
        }
        return "message.letitwalk_combat_walkers.health_equipment_installed";
    }

    private String alreadyInstalledKey() {
        if (slot == WalkerEquipmentSlot.RADAR_CONTROLLER) {
            return "message.letitwalk_combat_walkers.radar_controller_already_installed";
        }
        if (slot == WalkerEquipmentSlot.MISSILE_RADAR_CONTROLLER) {
            return "message.letitwalk_combat_walkers.missile_radar_controller_already_installed";
        }
        if (slot == WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER) {
            return "message.letitwalk_combat_walkers.auxiliary_lock_controller_already_installed";
        }
        return "message.letitwalk_combat_walkers.health_equipment_already_installed";
    }

    private Component installedMessage() {
        return namesEquipment()
                ? Component.translatable(installedKey(), Component.translatable(this.getDescriptionId()))
                : Component.translatable(installedKey());
    }

    private Component alreadyInstalledMessage() {
        return namesEquipment()
                ? Component.translatable(alreadyInstalledKey(), Component.translatable(this.getDescriptionId()))
                : Component.translatable(alreadyInstalledKey());
    }

    private boolean namesEquipment() {
        return slot.isHealthEquipment() || slot.isAmplifier() || slot.isMiner();
    }

    private static String percent(double fraction) {
        double pct = fraction * 100.0D;
        return Math.abs(pct - Math.rint(pct)) < 1.0E-9D
                ? Long.toString(Math.round(pct))
                : CombatWalkerCoreItem.fmt(pct);
    }

    private static void sendMessage(Player player, Component message, boolean actionBar) {
        if (player instanceof ServerPlayer serverPlayer && serverPlayer.connection == null) {
            return;
        }
        player.displayClientMessage(message, actionBar);
    }
}
