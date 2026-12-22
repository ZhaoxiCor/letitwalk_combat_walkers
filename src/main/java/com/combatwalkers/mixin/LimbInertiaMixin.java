package com.combatwalkers.mixin;

import com.combatwalkers.content.WalkerArmAim;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LimbInertia;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fire-control aimed arms must stay on target between WalkerBrain ticks:
 * drop the cosmetic free-arm inertia/wobble for those arms after each
 * LimbInertia step (BuiltLegDriver.substep runs afterwards).
 */
@Mixin(LimbInertia.class)
public abstract class LimbInertiaMixin {
    @Inject(method = "step", at = @At("RETURN"))
    private static void cbw$steadyAimedArms(WalkerCoreBlockEntity be, ServerSubLevel body, double dt,
                                            CallbackInfo ci) {
        WalkerArmAim.steadyAimedArms(be);
    }
}
