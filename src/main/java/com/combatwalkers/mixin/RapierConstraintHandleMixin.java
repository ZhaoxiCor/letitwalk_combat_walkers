package com.combatwalkers.mixin;

import com.combatwalkers.missile.PhysicalLinks;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintHandle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.impl.rapier.constraint.RapierConstraintHandle", remap = false)
public abstract class RapierConstraintHandleMixin {
    @Inject(method = "remove()V", at = @At("HEAD"), remap = false)
    private void cbw$forgetRemovedConstraint(CallbackInfo ci) {
        if ((Object) this instanceof PhysicsConstraintHandle handle) PhysicalLinks.remove(handle);
    }
}
