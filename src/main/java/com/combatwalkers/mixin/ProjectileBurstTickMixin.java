package com.combatwalkers.mixin;

import com.combatwalkers.content.CombatWalkerShotOwnership;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;

import java.util.UUID;

/**
 * Ritchies ProjectileBurst (CBC shrapnel, grapeshot and flak fragments) is an
 * independent entity whose sub-projectiles apply damage directly with a
 * CannonDamageSource carrying no entity. Its tick therefore runs under the
 * owning walker's context inherited from the parent projectile at spawn.
 */
@Mixin(targets = "rbasamoyai.ritchiesprojectilelib.projectile_burst.ProjectileBurst")
public abstract class ProjectileBurstTickMixin {
    @WrapMethod(method = "tick")
    private void combatwalkers$withShotOwner(Operation<Void> original) {
        UUID owner = CombatWalkerShotOwnership.ownerOf((Entity) (Object) this);
        CombatWalkerShotOwnership.pushContext(owner);
        try {
            original.call();
        } finally {
            CombatWalkerShotOwnership.popContext();
        }
    }
}
