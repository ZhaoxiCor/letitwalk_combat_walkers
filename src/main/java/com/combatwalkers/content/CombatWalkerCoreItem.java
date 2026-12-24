package com.combatwalkers.content;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;
import java.util.Locale;

/**
 * A combat walker core item. Each core carries a fixed {@link CombatWalkerCoreProfile};
 * inserting it into the controller's "Walker Core" page replaces the current combat
 * walker's attributes with the profile's values.
 */
public class CombatWalkerCoreItem extends Item {
    public static final String TOOLTIP_PREFIX = "tooltip.letitwalk_combat_walkers.combat_walker_core.";

    private final CombatWalkerCoreProfile profile;

    public CombatWalkerCoreItem(Properties properties, CombatWalkerCoreProfile profile) {
        super(properties);
        this.profile = profile;
    }

    public CombatWalkerCoreProfile profile() {
        return profile;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        CombatWalkerCoreProfile p = this.profile;
        tooltip.add(Component.translatable(TOOLTIP_PREFIX + "summary").withStyle(ChatFormatting.GRAY));
        tooltip.add(statLine("health", p.health(), p.maxHealth(), 0xE05A6B));
        tooltip.add(statLine("armor", p.armor(), p.maxArmor(), 0x6FA8FF));
        tooltip.add(statLine("capacitance", p.capacitance(), p.maxCapacitance(), 0x4FD6E8));
        tooltip.add(statLine("heat", p.heat(), p.maxHeat(), 0xFF9A4D));
        tooltip.add(statLine("power_grid", p.powerGrid(), p.maxPowerGrid(), 0xFFD166));
        tooltip.add(statLine("cpu", p.cpu(), p.maxCpu(), 0x7BE38B));
        tooltip.add(Component.translatable(TOOLTIP_PREFIX + "hint").withStyle(ChatFormatting.DARK_GRAY));
    }

    private static Component statLine(String key, double current, double max, int color) {
        return Component.translatable(TOOLTIP_PREFIX + "stat." + key, fmt(current), fmt(max))
                .withStyle(style -> style.withColor(TextColor.fromRgb(color)));
    }

    public static String fmt(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
