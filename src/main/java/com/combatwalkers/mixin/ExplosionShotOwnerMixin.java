package com.combatwalkers.mixin;

import com.combatwalkers.content.CombatWalkerShotOwnership;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;

import java.util.UUID;

/**
 * Runs every explosion (including CBC custom explosions) under the owning
 * walker's context so its entity and block damage channels agree on whether
 * the blast belongs to the target walker itself.
 */
@Mixin(Explosion.class)
public abstract class ExplosionShotOwnerMixin {
    @WrapMethod(method = "explode")
    private void combatwalkers$withShotOwner(Operation<Void> original) {
        Explosion self = (Explosion) (Object) this;
        UUID owner = CombatWalkerShotOwnership.ownerOf(self);
        if (owner == null) {
            owner = CombatWalkerShotOwnership.currentContext();
        }
        CombatWalkerShotOwnership.pushContext(owner);
        try {
            original.call();
        } finally {
            CombatWalkerShotOwnership.popContext();
            CombatWalkerShotOwnership.forgetExplosion(self);
        }
    }
}
