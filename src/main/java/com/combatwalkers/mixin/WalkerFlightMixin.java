package com.combatwalkers.mixin;

import com.combatwalkers.content.WalkerJetEnhancements;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.WalkerFlight;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(WalkerFlight.class)
public abstract class WalkerFlightMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private static void cbw$beforeFlightTick(WalkerCoreBlockEntity be, ServerSubLevel sub, List<LegRuntime> legs,
                                             Vec3 commandVel, Vector3d velocity, int keys, long time, CallbackInfo ci) {
        WalkerJetEnhancements.beforeFlightTick(be);
    }

    @Redirect(method = "tick", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;hoverHeight:D",
            opcode = org.objectweb.asm.Opcodes.GETFIELD, ordinal = 2))
    private static double cbw$lowFlightHover(WalkerCoreBlockEntity be) {
        return WalkerJetEnhancements.hoverHeight(be, be.hoverHeight);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private static void cbw$afterFlightTick(WalkerCoreBlockEntity be, ServerSubLevel sub, List<LegRuntime> legs,
                                            Vec3 commandVel, Vector3d velocity, int keys, long time, CallbackInfo ci) {
        WalkerJetEnhancements.afterFlightTick(be, sub, legs, time);
    }
}
