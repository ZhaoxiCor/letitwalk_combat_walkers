package com.combatwalkers.mixin;

import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;

/** Seated/player fire requests are refused once the walker owns the mount. */
@Mixin(PitchOrientedContraptionEntity.class)
public abstract class PitchOrientedContraptionEntityMixin {
    @Inject(method = "tryFiringShot", at = @At("HEAD"), cancellable = true)
    private void combatwalkers$gatePlayerFire(CallbackInfo ci) {
        PitchOrientedContraptionEntity self = (PitchOrientedContraptionEntity) (Object) this;
        if (self.getController() instanceof CbcFireControlMount mount && mount.cbw$isFireControlTakeover()) {
            ci.cancel();
        }
    }
}
