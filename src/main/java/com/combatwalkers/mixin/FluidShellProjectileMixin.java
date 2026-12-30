package com.combatwalkers.mixin;

import com.combatwalkers.content.CombatWalkerShotOwnership;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.Position;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import rbasamoyai.createbigcannons.munitions.big_cannon.fluid_shell.FluidShellProjectile;

/** Gives CBC's null-source fluid explosion and its burst the firing walker's ownership context. */
@Mixin(FluidShellProjectile.class)
public abstract class FluidShellProjectileMixin {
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
