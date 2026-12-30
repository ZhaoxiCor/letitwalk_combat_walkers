package com.combatwalkers.mixin;

import com.combatwalkers.armament.compat.createbigcannons.CbcProjectileBallistics;
import com.combatwalkers.content.CombatWalkerShotOwnership;
import com.combatwalkers.missile.MissileGuidance;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.config.components.BallisticPropertiesComponent;

import java.util.UUID;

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

    /**
     * While a CBC projectile resolves its tick collisions, every damage or
     * block-change channel it triggers runs under the firing walker's context,
     * so the universal settlement gate can reject self-inflicted effects.
     */
    @WrapMethod(method = "clipAndDamage")
    private void combatwalkers$withShotOwner(Operation<Void> original) {
        UUID owner = CombatWalkerShotOwnership.ownerOf((Entity) (Object) this);
        CombatWalkerShotOwnership.pushContext(owner);
        try {
            original.call();
        } finally {
            CombatWalkerShotOwnership.popContext();
        }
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
