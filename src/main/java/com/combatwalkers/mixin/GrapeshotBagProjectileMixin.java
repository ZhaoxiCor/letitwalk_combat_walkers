package com.combatwalkers.mixin;

import com.combatwalkers.content.CombatWalkerShotOwnership;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import rbasamoyai.createbigcannons.munitions.big_cannon.grapeshot.GrapeshotBagProjectile;

/** Gives the grapeshot burst spawned on disintegration the firing walker's ownership context. */
@Mixin(GrapeshotBagProjectile.class)
public abstract class GrapeshotBagProjectileMixin {
    @WrapMethod(method = "disintegrate")
    private void combatwalkers$withShotOwner(Operation<Void> original) {
        CombatWalkerShotOwnership.pushContext(CombatWalkerShotOwnership.ownerOf((Entity) (Object) this));
        try {
            original.call();
        } finally {
            CombatWalkerShotOwnership.popContext();
        }
    }
}
