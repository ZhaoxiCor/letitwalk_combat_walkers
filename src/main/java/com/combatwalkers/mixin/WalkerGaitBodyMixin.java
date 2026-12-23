package com.combatwalkers.mixin;

import com.combatwalkers.content.WalkerPoseAccess;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.WalkerGaitBody;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Adds a modest smooth forward torso lean (max 3.5 degrees, 5 degrees in gear 5) at high
 * biped walking speed when the chair's torso height stabilization is off. Does nothing
 * when stabilization is on.
 */
@Mixin(WalkerGaitBody.class)
public abstract class WalkerGaitBodyMixin {
    @Unique
    private static final double CBW_LEAN_START_SPEED = 3.5;
    @Unique
    private static final double CBW_LEAN_FULL_SPEED = 7.0;
    @Unique
    private static final double CBW_MAX_FORWARD_LEAN = Math.toRadians(3.5);
    @Unique
    private static final double CBW_GEAR5_MAX_FORWARD_LEAN = Math.toRadians(5.0);
    @Unique
    private static final double CBW_TURN_YAW_DAMP = 0.65;
    @Unique
    private static final double CBW_TURN_ROLL_DAMP = 0.45;

    @Inject(method = "update", at = @At("RETURN"))
    private static void cbw$addHighSpeedForwardLean(WalkerCoreBlockEntity be, List<LegRuntime> legs,
                                                    Pose3dc pose, BlockPos core, Vec3 fwd, double minStand,
                                                    boolean footed, double bank, long time, CallbackInfo ci) {
        if (WalkerPoseAccess.torsoHeightStabilized(be)) {
            return;
        }
        List<LegRuntime> walking = be.walking();
        if (walking.isEmpty() || !walking.get(0).biped()) {
            return;
        }
        if (!footed || !be.upright() || be.parked || be.flying) {
            return;
        }
        double forwardSpeed = be.targetVelocity.x * fwd.x + be.targetVelocity.z * fwd.z;
        if (forwardSpeed <= CBW_LEAN_START_SPEED) {
            return;
        }
        double leanFactor = Math.max(0.0, Math.min(1.0,
                (forwardSpeed - CBW_LEAN_START_SPEED) / (CBW_LEAN_FULL_SPEED - CBW_LEAN_START_SPEED)));
        // Negative pitch rotates the local up vector toward the facing direction (forward lean).
        double maxLean = be.gear >= 4 ? CBW_GEAR5_MAX_FORWARD_LEAN : CBW_MAX_FORWARD_LEAN;
        be.motionPitch -= leanFactor * maxLean;
    }

    /**
     * While turning, stock body twist and roll make hanging arms/forearms sweep sideways.
     * Damp those components smoothly in off mode for all gears while keeping normal walk sway.
     */
    @Inject(method = "update", at = @At("RETURN"))
    private static void cbw$dampTurnForearmSway(WalkerCoreBlockEntity be, List<LegRuntime> legs,
                                               Pose3dc pose, BlockPos core, Vec3 fwd, double minStand,
                                               boolean footed, double bank, long time, CallbackInfo ci) {
        if (WalkerPoseAccess.torsoHeightStabilized(be) || be.parked || be.flying || !be.upright()) {
            return;
        }
        double turn = Math.min(1.0, Math.abs(be.yawRate) / 0.35);
        if (turn <= 0.02) {
            return;
        }
        boolean hasArm = false;
        for (LegRuntime leg : be.legs) {
            if (leg.arm) {
                hasArm = true;
                break;
            }
        }
        if (!hasArm) {
            return;
        }
        be.motionYaw *= 1.0 - CBW_TURN_YAW_DAMP * turn;
        be.motionRoll *= 1.0 - CBW_TURN_ROLL_DAMP * turn;
    }
}
