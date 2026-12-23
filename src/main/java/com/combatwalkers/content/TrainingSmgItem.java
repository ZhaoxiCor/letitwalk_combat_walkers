package com.combatwalkers.content;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * 训练用 冲锋枪: iron nugget ammo, 30-round magazine, 1 damage per shot,
 * 3 tick fire interval, 30 tick reload.
 */
public class TrainingSmgItem extends TrainingHandWeaponItem {
    public TrainingSmgItem(Item.Properties properties) {
        super(properties, Items.IRON_NUGGET, 30, 3, 30, 1.0F, 0.0F, 0.0F, 0.80D);
    }
}
