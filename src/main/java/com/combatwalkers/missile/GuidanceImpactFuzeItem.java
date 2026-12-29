package com.combatwalkers.missile;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.fuzes.FuzeItem;

/** Impact fuze variant; successful impacts detonate without CBC's random dud roll. */
public final class GuidanceImpactFuzeItem extends FuzeItem implements GuidanceFuzeItem {
    private final boolean highPerformance;

    public GuidanceImpactFuzeItem(Item.Properties properties, boolean highPerformance) {
        super(properties);
        this.highPerformance = highPerformance;
    }

    @Override
    public boolean highPerformance() {
        return highPerformance;
    }

    @Override
    public boolean onProjectileImpact(ItemStack fuze, AbstractCannonProjectile projectile, HitResult hit,
                                      AbstractCannonProjectile.ImpactResult impact, boolean baseFuze) {
        return true;
    }

    @Override
    public boolean onBlockImpact(ItemStack fuze, net.minecraft.world.level.Level level,
                                 net.minecraft.core.BlockPos pos,
                                 net.minecraft.world.level.block.state.BlockState state,
                                 HitResult hit,
                                 AbstractCannonProjectile.ImpactResult impact,
                                 net.minecraft.world.phys.Vec3 location) {
        return true;
    }
}
