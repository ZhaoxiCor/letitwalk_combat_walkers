package com.combatwalkers.mixin;

import com.combatwalkers.missile.PhysicalLinks;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline", remap = false)
public abstract class PhysicalLinksMixin {
    @Shadow @Final private ServerLevel level;

    @Inject(method = "addConstraint(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;Ldev/ryanhcode/sable/api/physics/constraint/PhysicsConstraintConfiguration;)Ldev/ryanhcode/sable/api/physics/constraint/PhysicsConstraintHandle;",
            at = @At("RETURN"), remap = false)
    private <T extends PhysicsConstraintHandle> void cbw$trackConstraint(
            PhysicsPipelineBody body1, PhysicsPipelineBody body2, PhysicsConstraintConfiguration<T> configuration,
            CallbackInfoReturnable<T> cir) {
        PhysicalLinks.record(level, body1, body2, configuration, cir.getReturnValue());
    }

    @Inject(method = "remove(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;)V", at = @At("HEAD"), remap = false)
    private void cbw$removeBodyLinks(ServerSubLevel body, CallbackInfo ci) {
        PhysicalLinks.removeBody(level, body.getUniqueId());
    }

    @Inject(method = "dispose()V", at = @At("HEAD"), remap = false)
    private void cbw$clearBeforeSceneDispose(CallbackInfo ci) {
        PhysicalLinks.clear(level);
    }
}
