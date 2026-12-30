package com.combatwalkers.mixin;

import com.combatwalkers.content.CombatWalkerHitbox;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla line of sight aims at the target's feet position, which for the big
 * walker proxy is the middle of the machine, so mobs standing right next to a
 * leg would never "see" it. For the hitbox proxy only, test the line to the
 * nearest point on its bounding box instead.
 */
@Mixin(LivingEntity.class)
public abstract class CombatWalkerHitboxSightMixin {
    @Inject(method = "hasLineOfSight(Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("RETURN"), cancellable = true)
    private void cbw$proxySurfaceSight(Entity target, CallbackInfoReturnable<Boolean> cir) {
        if (target instanceof CombatWalkerHitbox proxy) {
            cir.setReturnValue(proxy.hasSurfaceSightFrom((LivingEntity) (Object) this));
        }
    }
}
