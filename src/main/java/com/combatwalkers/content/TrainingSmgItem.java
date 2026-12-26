package com.combatwalkers.content;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * 训练用 冲锋枪: iron nugget ammo, 30-round magazine, 1 damage per shot,
 * 3 tick fire interval, 30 tick reload.
 */
public class TrainingSmgItem extends TrainingHandWeaponItem {
    public static final WeaponDispersion DISPERSION = new WeaponDispersion(
            1.00D, 1.00D, 0.175D, 2.25D, 0.35D, 3.00D, 8, 0.20D);

    public TrainingSmgItem(Item.Properties properties) {
        super(properties, Items.IRON_NUGGET, 30, 3, 30, 1.0F, 0.0F, 0.0F, 0.80D, DISPERSION);
    }
}
