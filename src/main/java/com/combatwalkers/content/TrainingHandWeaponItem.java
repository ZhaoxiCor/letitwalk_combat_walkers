package com.combatwalkers.content;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * Base item for training handheld firearms.
 */
public abstract class TrainingHandWeaponItem extends Item implements WalkerFirearm {
    /** Design draw per second at the weapon's full cyclic fire rate. */
    public static final double TARGET_ENERGY_PER_SECOND = 0.5D;
    /** Design heat per second at the weapon's full cyclic fire rate. */
    public static final double TARGET_HEAT_PER_SECOND = 0.5D;

    private final Item ammoItem;
    private final int magazineSize;
    private final int fireIntervalTicks;
    private final int reloadTicks;
    private final float damage;
    private final float explosionRadius;
    private final float explosionDamage;
    private final double muzzleOffset;
    private final WeaponDispersion dispersion;

    protected TrainingHandWeaponItem(Properties properties, Item ammoItem, int magazineSize,
                                     int fireIntervalTicks, int reloadTicks, float damage,
                                     float explosionRadius, float explosionDamage, double muzzleOffset,
                                     WeaponDispersion dispersion) {
        super(properties);
        this.ammoItem = ammoItem;
        this.magazineSize = magazineSize;
        this.fireIntervalTicks = fireIntervalTicks;
        this.reloadTicks = reloadTicks;
        this.damage = damage;
        this.explosionRadius = explosionRadius;
        this.explosionDamage = explosionDamage;
        this.muzzleOffset = muzzleOffset;
        this.dispersion = dispersion;
    }

    @Override
    public double muzzleOffset(ItemStack stack) {
        return muzzleOffset;
    }

    @Override
    public @Nullable Predicate<ItemStack> ammoMatcher(ItemStack stack) {
        return candidate -> candidate.is(ammoItem);
    }

    @Override
    public int magazineSize(ItemStack stack) {
        return magazineSize;
    }

    @Override
    public int fireIntervalTicks(ItemStack stack) {
        return fireIntervalTicks;
    }

    /**
     * Energy is charged per shot, scaled by the fire interval so sustained fire
     * draws {@link #TARGET_ENERGY_PER_SECOND}: SMG 0.075/shot at 3 ticks,
     * autocannon 0.25/shot at 10 ticks.
     */
    @Override
    public double energyPerShot(ItemStack stack) {
        return TARGET_ENERGY_PER_SECOND * fireIntervalTicks / CombatWalkerState.TICKS_PER_SECOND;
    }

    /**
     * Heat is added per shot, scaled by the fire interval so sustained fire
     * produces {@link #TARGET_HEAT_PER_SECOND}: SMG 0.075/shot at 3 ticks,
     * autocannon 0.25/shot at 10 ticks.
     */
    @Override
    public double heatPerShot(ItemStack stack) {
        return TARGET_HEAT_PER_SECOND * fireIntervalTicks / CombatWalkerState.TICKS_PER_SECOND;
    }

    @Override
    public int reloadTicks(ItemStack stack) {
        return reloadTicks;
    }

    @Override
    public float damage(ItemStack stack) {
        return damage;
    }

    @Override
    public float explosionRadius(ItemStack stack) {
        return explosionRadius;
    }

    @Override
    public float explosionDamage(ItemStack stack) {
        return explosionDamage;
    }

    @Override
    public WeaponDispersion dispersion(ItemStack stack) {
        return dispersion;
    }

    public Item ammoItem() {
        return ammoItem;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.training_weapon.ammo",
                ammoItem.getDescription()).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.training_weapon.stats",
                magazineSize, String.format("%.1f", damage),
                String.format("%.2f", fireIntervalTicks / 20.0D), reloadTicks).withStyle(ChatFormatting.DARK_GRAY));
        if (dispersion.hasDispersion()) {
            tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.training_weapon.dispersion",
                    fmt(dispersion.stableSpreadDegrees())).withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.training_weapon.bloom",
                    fmt(dispersion.bloomPerShotDegrees()), fmt(dispersion.maxBloomDegrees()),
                    fmt(dispersion.maxSpreadDegrees())).withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.training_weapon.recoil",
                    fmt(dispersion.recoilPerShotDegrees()), fmt(dispersion.maxRecoilDegrees()),
                    dispersion.recoveryDelayTicks(), fmt(dispersion.recoveryDegreesPerTick()))
                    .withStyle(ChatFormatting.GRAY));
        }
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.training_weapon.power",
                String.format("%.3f", energyPerShot(stack)), String.format("%.3f", heatPerShot(stack)))
                .withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("tooltip.letitwalk_combat_walkers.training_weapon.direction")
                .withStyle(ChatFormatting.DARK_GRAY));
    }

    private static String fmt(double value) {
        String text = String.format(Locale.ROOT, "%.3f", value);
        int dot = text.indexOf('.');
        while (dot >= 0 && text.length() - dot > 3 && text.endsWith("0")) {
            text = text.substring(0, text.length() - 1);
        }
        return text;
    }
}
