package com.combatwalkers.mixin;

import com.combatwalkers.armament.compat.createbigcannons.CbcNativeFireAttempt;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.munitions.autocannon.AbstractAutocannonProjectile;

/**
 * CBC 5.11.7 {@code fireShot} is void. An accepted projectile entity added by
 * that method is the observable discharge fact; normal return alone is not.
 * Only a probe armed by the station's synchronous call is eligible.
 */
@Mixin(MountedAutocannonContraption.class)
public abstract class MountedAutocannonReceiptMixin {
    @WrapOperation(method = "fireShot", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z",
            ordinal = 1))
    private boolean combatwalkers$observeAuthorizedProjectile(ServerLevel level, Entity entity,
                                                               Operation<Boolean> original) {
        boolean accepted = original.call(level, entity);
        CbcNativeFireAttempt.observeEntityAdd(entity instanceof AbstractAutocannonProjectile, accepted);
        return accepted;
    }
}
