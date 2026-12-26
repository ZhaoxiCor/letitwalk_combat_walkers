package com.combatwalkers.mixin;

import com.combatwalkers.armament.compat.createbigcannons.CbcFireControlMount;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;

/** While taken over, only the armament station may call native autocannon fire. */
@Mixin(MountedAutocannonContraption.class)
public abstract class MountedAutocannonContraptionMixin {
    @Redirect(method = "tick", at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/cannon_control/contraption/MountedAutocannonContraption;fireShot(Lnet/minecraft/server/level/ServerLevel;Lrbasamoyai/createbigcannons/cannon_control/contraption/PitchOrientedContraptionEntity;)V"))
    private void combatwalkers$gateNativeAutomaticFire(MountedAutocannonContraption self, ServerLevel level,
                                                       PitchOrientedContraptionEntity entity) {
        if (entity.getController() instanceof CbcFireControlMount mount && mount.cbw$isFireControlTakeover()) {
            return;
        }
        self.fireShot(level, entity);
    }
}
