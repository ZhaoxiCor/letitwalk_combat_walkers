package com.combatwalkers.mixin;

import com.combatwalkers.content.CombatWalkerProjectileSweep;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records each projectile's position at the start of its tick so the
 * fast-projectile sweep can test the segment it travelled this tick.
 */
@Mixin(Entity.class)
public abstract class ProjectileSweepStartMixin {
    @Inject(method = "baseTick", at = @At("HEAD"))
    private void cbw$recordProjectileStart(CallbackInfo ci) {
        if ((Object) this instanceof Projectile projectile) {
            CombatWalkerProjectileSweep.recordStart(projectile);
        }
    }
}
