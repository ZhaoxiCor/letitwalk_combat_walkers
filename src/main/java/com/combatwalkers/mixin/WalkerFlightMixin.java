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
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(WalkerFlight.class)
public abstract class WalkerFlightMixin {
    /**
     * Stock toggle only resets hoverHeight if it is below 2.0, so a previously
     * left high target (persisted in NBT "hover") causes the walker to climb
     * back to that height on every new flight. Force the entry check to see a
     * low value so every flight starts at WalkerFlight.DEFAULT_HOVER (3.5).
     */
    @Redirect(method = "toggle", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;hoverHeight:D",
            opcode = org.objectweb.asm.Opcodes.GETFIELD, ordinal = 0))
    private static double cbw$resetHoverOnFlightEntry(WalkerCoreBlockEntity be) {
        return 0.0D;
    }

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

    /**
     * Replace the two stock hoverHeight writes (ascent/descent) so the step
     * scales with the current gear and ascent can reach 128 blocks. Descending
     * still stops at WalkerFlight.MIN_HOVER (2.0 blocks).
     */
    @Redirect(method = "tick", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;hoverHeight:D",
            opcode = org.objectweb.asm.Opcodes.PUTFIELD, ordinal = 0))
    private static void cbw$flightHoverUp(WalkerCoreBlockEntity be, double stockValue) {
        double step = WalkerJetEnhancements.flightHoverStep(be.gear);
        be.hoverHeight = Math.min(WalkerJetEnhancements.MAX_FLIGHT_HOVER, be.hoverHeight + step);
    }

    @Redirect(method = "tick", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;hoverHeight:D",
            opcode = org.objectweb.asm.Opcodes.PUTFIELD, ordinal = 1))
    private static void cbw$flightHoverDown(WalkerCoreBlockEntity be, double stockValue) {
        double step = WalkerJetEnhancements.flightHoverStep(be.gear);
        be.hoverHeight = Math.max(WalkerFlight.MIN_HOVER, be.hoverHeight - step);
    }

    /**
     * Stock WalkerFlight probes only reach + 96.0 blocks for ground. Raise the
     * probe so combat walkers can use the full 128 block hover range while still
     * targeting terrain height control.
     */
    @ModifyConstant(method = "tick", constant = @Constant(doubleValue = 96.0D))
    private static double cbw$flightGroundProbe(double original) {
        return WalkerJetEnhancements.FLIGHT_GROUND_PROBE;
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private static void cbw$afterFlightTick(WalkerCoreBlockEntity be, ServerSubLevel sub, List<LegRuntime> legs,
                                            Vec3 commandVel, Vector3d velocity, int keys, long time, CallbackInfo ci) {
        WalkerJetEnhancements.afterFlightTick(be, sub, legs, time);
    }
}
