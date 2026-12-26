package com.combatwalkers.content;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 训练用 机炮: iron ingot ammo, 10-round magazine, 3 direct damage,
 * 10 tick fire interval, 30 tick reload, and a radius-1 explosion
 * dealing 2 damage to nearby entities.
 */
public class TrainingAutocannonItem extends TrainingHandWeaponItem {
    public static final double PROJECTILE_SPEED = 6.0D;
    public static final WeaponDispersion DISPERSION = new WeaponDispersion(
            0.40D, 0.85D, 0.22D, 1.50D, 0.65D, 3.90D, 10, 0.24D);

    public TrainingAutocannonItem(Item.Properties properties) {
        super(properties, Items.IRON_INGOT, 10, 10, 30, 3.0F, 1.0F, 2.0F, 0.80D, DISPERSION);
    }

    @Override
    public double projectileSpeed(ItemStack stack) {
        return PROJECTILE_SPEED;
    }
}
