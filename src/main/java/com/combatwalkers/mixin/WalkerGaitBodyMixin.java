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
 * Dampens stock torso twist/roll contribution to hanging arm sway while turning in
 * gait-optimization mode. Straight-line locomotion stays on stock's neutral torso path.
 */
@Mixin(WalkerGaitBody.class)
public abstract class WalkerGaitBodyMixin {
    @Unique
    private static final double CBW_TURN_YAW_DAMP = 0.65;
    @Unique
    private static final double CBW_TURN_ROLL_DAMP = 0.45;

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
