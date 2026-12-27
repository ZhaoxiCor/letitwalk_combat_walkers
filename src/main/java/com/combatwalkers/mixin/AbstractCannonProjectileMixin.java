package com.combatwalkers.mixin;

import com.combatwalkers.armament.compat.createbigcannons.CbcProjectileBallistics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.config.components.BallisticPropertiesComponent;

/**
 * Read-only probe of CBC's data-driven projectile ballistics (CBC 5.11.7).
 * Both shadowed methods are protected on the target; no field is written and
 * no projectile is spawned by this mixin.
 */
@Mixin(AbstractCannonProjectile.class)
public abstract class AbstractCannonProjectileMixin implements CbcProjectileBallistics {
    @Shadow
    protected abstract BallisticPropertiesComponent getBallisticProperties();

    @Shadow
    protected abstract double getDefaultGravity();

    @Override
    public BallisticPropertiesComponent cbw$ballisticProperties() {
        return getBallisticProperties();
    }

    @Override
    public double cbw$defaultGravity() {
        return getDefaultGravity();
    }
}
