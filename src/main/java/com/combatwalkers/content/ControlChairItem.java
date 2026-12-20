package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import dev.letitwalk.content.WalkerLink;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Right-clicking a walker core with this item links the walker to the chair, exactly
 * like let_it_walk's Pilot Controls item. The link is stored in block entity data and
 * restored when the chair is placed.
 */
public class ControlChairItem extends BlockItem implements WalkerLink.Linkable {
    public ControlChairItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public void link(ItemStack stack, UUID walkerId) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID(WalkerLink.KEY, walkerId);
        BlockItem.setBlockEntityData(stack, ModRegistry.CONTROL_CHAIR_BE.get(), tag);
    }

    @Override
    @Nullable
    public UUID linked(ItemStack stack) {
        CustomData data = stack.get(DataComponents.BLOCK_ENTITY_DATA);
        return data == null ? null : WalkerLink.read(data.copyTag());
    }

    @Override
    public Component linkedMessage() {
        return Component.translatable("message.letitwalk_combat_walkers.chair_linked");
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        WalkerLink.tooltip(linked(stack), tooltip);
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.combat_walker_control_chair.summary")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.combat_walker_control_chair.sit")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.combat_walker_control_chair.esc")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.combat_walker_control_chair.configure")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
