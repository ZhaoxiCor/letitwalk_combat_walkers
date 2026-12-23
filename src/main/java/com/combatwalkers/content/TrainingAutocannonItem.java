package com.combatwalkers.content;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * 训练用 机炮: iron ingot ammo, 10-round magazine, 3 direct damage,
 * 10 tick fire interval, 30 tick reload, and a radius-1 explosion
 * dealing 2 damage to nearby entities.
 */
public class TrainingAutocannonItem extends TrainingHandWeaponItem {
    public TrainingAutocannonItem(Item.Properties properties) {
        super(properties, Items.IRON_INGOT, 10, 10, 30, 3.0F, 1.0F, 2.0F, 0.80D);
    }
}
