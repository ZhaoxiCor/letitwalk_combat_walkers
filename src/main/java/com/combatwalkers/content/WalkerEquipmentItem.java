package com.combatwalkers.content;

import com.combatwalkers.armament.contract.LoadRequirement;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * An installable combat-walker controller. It fits only its dedicated slot on
 * the combat walker controller's Equipment page and reserves CPU / power-grid
 * capacity while installed.
 */
public class WalkerEquipmentItem extends Item {
    public static final String TOOLTIP_PREFIX = "tooltip.letitwalk_combat_walkers.equipment.";

    private final WalkerEquipmentSlot slot;

    public WalkerEquipmentItem(Properties properties, WalkerEquipmentSlot slot) {
        super(properties);
        this.slot = slot;
    }

    public WalkerEquipmentSlot slot() {
        return slot;
    }

    public LoadRequirement loadRequirement() {
        return slot.loadRequirement();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        String base = TOOLTIP_PREFIX + slot.serializedName() + ".";
        tooltip.add(Component.translatable(base + "summary").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable(base + "function").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable(TOOLTIP_PREFIX + "load",
                        CombatWalkerCoreItem.fmt(WalkerEquipmentSlot.CPU_LOAD),
                        CombatWalkerCoreItem.fmt(WalkerEquipmentSlot.POWER_GRID_LOAD))
                .withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable(base + "missing").withStyle(ChatFormatting.RED));
        tooltip.add(Component.translatable(base + "hint").withStyle(ChatFormatting.DARK_GRAY));
    }
}
