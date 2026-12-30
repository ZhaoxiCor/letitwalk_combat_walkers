package com.combatwalkers.mixin;

import com.combatwalkers.content.CombatWalkerShotOwnership;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.Position;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import rbasamoyai.createbigcannons.munitions.autocannon.flak.FlakAutocannonProjectile;

/** Gives the flak explosion and its fragment burst the firing walker's ownership context. */
@Mixin(FlakAutocannonProjectile.class)
public abstract class FlakAutocannonProjectileMixin {
    @WrapMethod(method = "detonate")
    private void combatwalkers$withShotOwner(Position position, Operation<Void> original) {
        CombatWalkerShotOwnership.pushContext(CombatWalkerShotOwnership.ownerOf((Entity) (Object) this));
        try {
            original.call(position);
        } finally {
            CombatWalkerShotOwnership.popContext();
        }
    }
}
