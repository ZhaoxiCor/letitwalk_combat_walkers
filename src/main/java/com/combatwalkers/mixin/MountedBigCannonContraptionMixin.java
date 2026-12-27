package com.combatwalkers.mixin;

import com.combatwalkers.armament.compat.createbigcannons.CbcNativeFireAttempt;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedBigCannonContraption;
import rbasamoyai.createbigcannons.munitions.big_cannon.AbstractBigCannonProjectile;

/**
 * Version-pinned CBC 5.11.7 observation point: {@code fireShot} is void, so a
 * big-cannon discharge is confirmed only when the projectile it creates is
 * actually accepted by the level during the station's armed call.
 */
@Mixin(MountedBigCannonContraption.class)
public abstract class MountedBigCannonContraptionMixin {
    @WrapOperation(method = "fireShot", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean combatwalkers$observeAuthorizedProjectile(ServerLevel level, Entity entity,
                                                               Operation<Boolean> original) {
        boolean accepted = original.call(level, entity);
        CbcNativeFireAttempt.observeEntityAdd(entity instanceof AbstractBigCannonProjectile, accepted);
        return accepted;
    }
}
