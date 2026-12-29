package com.combatwalkers.missile;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.ProjectileContext;
import rbasamoyai.createbigcannons.index.CBCDataComponents;
import rbasamoyai.createbigcannons.munitions.fuzes.ProximityFuzeItem;

/** Guided shots test their assigned aim point. Unassigned shots use CBC's proximity scan. */
public final class GuidanceProximityFuzeItem extends ProximityFuzeItem implements GuidanceFuzeItem {

    public GuidanceProximityFuzeItem(Item.Properties properties) {
        super(properties);
    }

    @Override
    public boolean onProjectileClip(ItemStack fuze, AbstractCannonProjectile projectile, Vec3 start, Vec3 end,
                                    ProjectileContext context, boolean baseFuze) {
        MissileTarget target = MissileGuidance.target(projectile);
        if (target != null) {
            if (!fuze.getOrDefault(CBCDataComponents.ARMED, false)) return false;
            double radius = Math.max(1, fuze.getOrDefault(CBCDataComponents.DETONATION_DISTANCE, 1));
            Vec3 center = target.center();
            Vec3 segment = end.subtract(start);
            Vec3 offset = start.subtract(center);
            double c = offset.lengthSqr() - radius * radius;
            if (c <= 0) {
                context.setDetonationPositionForClip(start);
                return true;
            }
            double a = segment.lengthSqr();
            if (a < 1.0e-12) return false;
            double halfB = offset.dot(segment);
            double discriminant = halfB * halfB - a * c;
            if (discriminant >= 0) {
                double t = (-halfB - Math.sqrt(discriminant)) / a;
                if (t < 0 || t > 1) return false;
                context.setDetonationPositionForClip(start.add(segment.scale(t)));
                return true;
            }
            return false;
        }
        if (MissileGuidance.hasBinding(projectile)) return false;
        return super.onProjectileClip(fuze, projectile, start, end, context, baseFuze);
    }
}
