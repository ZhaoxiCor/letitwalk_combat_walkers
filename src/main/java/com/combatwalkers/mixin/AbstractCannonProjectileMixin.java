package com.combatwalkers.mixin;

import com.combatwalkers.armament.compat.createbigcannons.CbcProjectileBallistics;
import com.combatwalkers.missile.MissileGuidance;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.config.components.BallisticPropertiesComponent;

/**
 * Exposes CBC ballistics and steers guided HE after CBC applies any queued
 * velocity, immediately before the native sweep and collision handling.
 */
@Mixin(AbstractCannonProjectile.class)
public abstract class AbstractCannonProjectileMixin implements CbcProjectileBallistics {
    @Inject(method = "clipAndDamage", at = @At("HEAD"))
    private void combatwalkers$steerGuidedMissile(CallbackInfo ci) {
        MissileGuidance.tick((Entity) (Object) this);
    }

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
