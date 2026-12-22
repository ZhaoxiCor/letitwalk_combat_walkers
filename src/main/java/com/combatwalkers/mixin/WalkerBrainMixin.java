package com.combatwalkers.mixin;

import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.FlightControlFlags;
import com.combatwalkers.content.WalkerArmAim;
import com.combatwalkers.content.WalkerJetEnhancements;
import com.combatwalkers.content.WalkerPoseAccess;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.core.LegGait;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.WalkerBrain;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Optional "walking torso height self-stabilization" off mode.
 *
 * When on (default), every injection is a no-op and let_it_walk's logic is untouched.
 * When off, the torso height target follows each planted leg's geometric vault more
 * freely and the footfall body bob is amplified, so the torso rises at mid-stance and
 * dips between steps like an inverted pendulum. Biped legs also get longer, slower
 * strides and a modest gait speed boost, producing a more natural, weightier gait with
 * faster forward travel.
 */
@Mixin(WalkerBrain.class)
public abstract class WalkerBrainMixin {
    @Unique
    private static final double CBW_OFF_MIN_HEIGHT_RATIO = 0.72;
    @Unique
    private static final double CBW_OFF_MAX_HEIGHT_RATIO = 1.05;
    @Unique
    private static final double CBW_OFF_BOB_GAIN = 0.8;
    @Unique
    private static final double CBW_LOW_GEAR_DROP_MIN_SCALE = 0.10;
    @Unique
    private static final double CBW_LOW_GEAR_DROP_MAX_SCALE = 0.55;
    @Unique
    private static final double CBW_GEAR5_ARM_SWING_RUN_SCALE = 1.3;
    @Unique
    private static final double CBW_HIGH_GEAR_ARM_AMP_SCALE = 0.85;
    @Unique
    private static final double CBW_GEAR35_ARM_AMP_TRIM = 0.95;
    @Unique
    private static final double CBW_GEAR35_ELBOW_SCALE = 0.82;
    @Unique
    private static final double CBW_GEAR35_ELBOW_AHEAD_SCALE = 0.45;
    @Unique
    private static final double CBW_GEAR5_STRIDE_TRIGGER_SCALE = 2.0;
    @Unique
    private static final double CBW_GEAR5_HALF_STRIDE_SCALE = 1.12;
    @Unique
    private static final double CBW_GEAR5_SPEED_TRIM = 0.92;
    @Unique
    private static final double CBW_TURN_ARM_DECOUPLE_RATE = 0.35;
    @Unique
    private static final double CBW_TURN_ARM_DECOUPLE_MIN = 0.12;
    @Unique
    private static final ThreadLocal<WalkerCoreBlockEntity> CBW_PLAN_WALKER = new ThreadLocal<>();
    @Unique
    private static final ThreadLocal<double[]> CBW_FLIGHT_HEIGHT_OFFSET =
            ThreadLocal.withInitial(() -> new double[]{Double.NaN});
    @Unique
    private static final double CBW_BIPED_SPEED_SCALE = 1.12;
    @Unique
    private static final double CBW_BIPED_STRIDE_SCALE = 1.2;
    @Unique
    private static final double CBW_BIPED_STRIDE_TRIGGER_SCALE = 1.35;
    @Unique
    private static final double CBW_STOCK_MIN_RATIO = 0.85;
    @Unique
    private static final double CBW_STOCK_MAX_RATIO = 1.05;
    @Unique
    private static final double CBW_STOCK_VAULT_GAIN = 0.7;
    @Unique
    private static final double CBW_ARM_SYNC_OMEGA = 50.0;
    @Unique
    private static final double CBW_ARM_SYNC_DT = 0.05;
    @Unique
    private static final double CBW_ARM_WAVE_FADE_STEP = 0.14;

    @Shadow
    private static int[] armInput(WalkerCoreBlockEntity be, LegRuntime arm) {
        throw new AssertionError();
    }

    @Unique
    private static double cbw$clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    @Inject(method = "plan",
            at = @At(value = "FIELD", target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;grabKeyHeld:Z",
                    opcode = org.objectweb.asm.Opcodes.PUTFIELD, ordinal = 0, shift = At.Shift.AFTER))
    private static void cbw$updateJetEnhancements(WalkerCoreBlockEntity be, ServerSubLevel sub, Pose3dc pose, CallbackInfo ci) {
        WalkerJetEnhancements.updatePrePlan(be, sub);
    }

    @Redirect(method = "plan", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;flying:Z",
            opcode = org.objectweb.asm.Opcodes.GETFIELD, ordinal = 6))
    private static boolean cbw$useJetFlightBranch(WalkerCoreBlockEntity be) {
        return WalkerJetEnhancements.isFlying(be);
    }

    /**
     * Stock plan builds its local keys from be.input in two ternary branches.
     * While in jet-foot flight mode, remap Space (JUMP) to flight ascent and the
     * Alt flight-descend bit to suspension descent before jump logic, drive and
     * WalkerFlight.tick consume the keys. This keeps jump suppressed in flight
     * and lets WalkerFlight's own 2.0 minimum / raised maximum hoverHeight clamp handle the altitude.
     */
    @Redirect(method = "plan", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;input:I",
            opcode = org.objectweb.asm.Opcodes.GETFIELD, ordinal = 0))
    private static int cbw$flightKeysPowered(WalkerCoreBlockEntity be) {
        return FlightControlFlags.transformForFlight(be.input, be.flying);
    }

    @Redirect(method = "plan", at = @At(value = "FIELD",
            target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;input:I",
            opcode = org.objectweb.asm.Opcodes.GETFIELD, ordinal = 1))
    private static int cbw$flightKeysUnpowered(WalkerCoreBlockEntity be) {
        return FlightControlFlags.transformForFlight(be.input, be.flying);
    }

    @Inject(method = "launchJump", at = @At("HEAD"))
    private static void cbw$jumpHeat(WalkerCoreBlockEntity be, Level level, int keys, Vec3 fwd,
                                     double minStand, boolean jets, CallbackInfo ci) {
        if (be instanceof CombatWalkerAccess access && access.isCombatWalker()) {
            CombatWalkerState state = access.getCombatWalkerState();
            if (state != null) {
                state.addBurstHeat(be.jumpCharge);
            }
        }
    }

    @Inject(method = "plan", at = @At("HEAD"))
    private static void cbw$enterPlan(WalkerCoreBlockEntity be, ServerSubLevel sub, Pose3dc pose, CallbackInfo ci) {
        // Flight altitude controls (Space/Alt and stock suspension keys) must not
        // change the walking torso suspension heightOffset. Stock plan modifies it
        // from the same keys before flight logic, so snapshot and restore it.
        double[] savedHeightOffset = CBW_FLIGHT_HEIGHT_OFFSET.get();
        savedHeightOffset[0] = be.flying ? be.heightOffset : Double.NaN;
        if (!WalkerPoseAccess.torsoHeightStabilized(be)) {
            CBW_PLAN_WALKER.set(be);
        } else {
            CBW_PLAN_WALKER.remove();
        }
    }

    @Inject(method = "plan", at = @At("RETURN"))
    private static void cbw$exitPlan(WalkerCoreBlockEntity be, ServerSubLevel sub, Pose3dc pose, CallbackInfo ci) {
        double[] savedHeightOffset = CBW_FLIGHT_HEIGHT_OFFSET.get();
        if (!Double.isNaN(savedHeightOffset[0])) {
            be.heightOffset = savedHeightOffset[0];
            savedHeightOffset[0] = Double.NaN;
        }
        CBW_PLAN_WALKER.remove();
    }

    /**
     * Runs right after the stock base heightError assignment and before the stock reachCap
     * and hull-clearance clamps, so those safety limits still apply to the modified target.
     */
    @Inject(method = "plan",
            at = @At(value = "FIELD",
                    target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;heightError:D",
                    opcode = org.objectweb.asm.Opcodes.PUTFIELD,
                    ordinal = 0,
                    shift = At.Shift.AFTER))
    private static void cbw$unstableTorsoHeight(WalkerCoreBlockEntity be, ServerSubLevel sub, Pose3dc pose, CallbackInfo ci) {
        if (WalkerPoseAccess.torsoHeightStabilized(be)) {
            return;
        }
        cbw$modifyHeightError(be, pose);
    }

    @Unique
    private static boolean cbw$isBiped(WalkerCoreBlockEntity be) {
        List<LegRuntime> legs = be.walking();
        return !legs.isEmpty() && legs.get(0).biped();
    }

    @Unique
    private static void cbw$modifyHeightError(WalkerCoreBlockEntity be, Pose3dc pose) {
        BlockPos core = be.getBlockPos();
        List<LegRuntime> legs = be.walking();
        if (legs.isEmpty()) {
            return;
        }
        double stockVault = 0.0;
        double freeVault = 0.0;
        int stance = 0;
        for (LegRuntime leg : legs) {
            if (leg.state != LegRuntime.State.STANCE || !leg.grounded) {
                continue;
            }
            double stand = leg.gait().standHeight();
            if (stand <= 1.0E-6) {
                continue;
            }
            Vec3 hip = pose.transformPosition(leg.hipLocal(core));
            Vec3 neutral = pose.transformPosition(leg.neutralLocal(core));
            double h0 = Math.hypot(hip.x - neutral.x, hip.z - neutral.z);
            double d = Math.hypot(hip.x - leg.anchor.x, hip.z - leg.anchor.z);
            double r2 = stand * stand + h0 * h0;
            double stockHeight = Math.sqrt(Math.max(0.25 * r2, r2 - d * d));
            double stockRatio = cbw$clamp(stockHeight / stand, CBW_STOCK_MIN_RATIO, CBW_STOCK_MAX_RATIO);
            stockVault += stand * (1.0 + CBW_STOCK_VAULT_GAIN * (stockRatio - 1.0));

            double length = Math.sqrt(r2);
            double freeHeight = Math.sqrt(Math.max(0.0, length * length - d * d));
            double freeRatio = cbw$clamp(freeHeight / stand, CBW_OFF_MIN_HEIGHT_RATIO, CBW_OFF_MAX_HEIGHT_RATIO);
            freeVault += stand * freeRatio;
            stance++;
        }
        if (stance == 0) {
            return;
        }
        double dropScale = cbw$torsoDropScale(be);
        double vaultDelta = (freeVault - stockVault) / stance;
        if (vaultDelta < 0.0) {
            vaultDelta *= dropScale;
        }
        be.heightError += vaultDelta;
        if (cbw$isBiped(be)) {
            double extraBob = be.motionBob * CBW_OFF_BOB_GAIN;
            if (extraBob < 0.0) {
                extraBob *= dropScale;
            }
            be.heightError += extraBob;
        }
        if (dropScale < 1.0 && be.motionBob < 0.0) {
            // Low gears should not sink as deeply between steps; cancel part of the
            // stock downward bob so the torso keeps its height while still rising freely.
            be.heightError -= be.motionBob * (1.0 - dropScale);
        }
    }

    /**
     * Low gears (HUD 1-3, gear index 0-2) get a smaller extra torso drop, scaled by their
     * configured gear speed. Gears 4 and 5 keep the full off-mode motion.
     */
    @Unique
    private static double cbw$torsoDropScale(WalkerCoreBlockEntity be) {
        int gear = Math.max(0, Math.min(be.gear, WalkerBrain.GEAR_SPEED.length - 1));
        if (gear >= 3) {
            return 1.0;
        }
        double speed = WalkerBrain.GEAR_SPEED[gear];
        double t = cbw$clamp(
                (speed - WalkerBrain.GEAR_SPEED[0]) / (WalkerBrain.GEAR_SPEED[2] - WalkerBrain.GEAR_SPEED[0]),
                0.0, 1.0);
        return CBW_LOW_GEAR_DROP_MIN_SCALE + (CBW_LOW_GEAR_DROP_MAX_SCALE - CBW_LOW_GEAR_DROP_MIN_SCALE) * t;
    }

    @Unique
    private static boolean cbw$isGear3Or5ArmTuning(WalkerCoreBlockEntity be) {
        return be.gear == 2 || be.gear >= 4;
    }

    @Unique
    private static double cbw$highGearArmAmpScale(WalkerCoreBlockEntity be) {
        double scale = CBW_HIGH_GEAR_ARM_AMP_SCALE;
        if (cbw$isGear3Or5ArmTuning(be)) {
            scale *= CBW_GEAR35_ARM_AMP_TRIM;
        }
        return scale;
    }

    /**
     * Gears 3-5 (gear index 2-4) run a slightly tighter arm swing than stock; gear 5 also
     * gets its own stride-scaled target before the common high-gear reduction. Gears 3 and 5
     * take a small extra trim focused on reducing forearm lift.
     */
    @ModifyVariable(method = "swingArms", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static double cbw$highGearArmSwingRun(double run) {
        WalkerCoreBlockEntity be = CBW_PLAN_WALKER.get();
        if (be != null && !WalkerJetEnhancements.isFlying(be) && be.gear >= 2) {
            double totalRun = run;
            if (be.gear >= 4) {
                totalRun *= CBW_GEAR5_ARM_SWING_RUN_SCALE;
            }
            double scale = cbw$highGearArmAmpScale(be);
            double scaled = totalRun * scale + (scale - 1.0);
            return Math.max(0.0, scaled);
        }
        return run;
    }

    @Unique
    private static void cbw$trackArmLegCycles(WalkerPoseAccess access, List<LegRuntime> legs) {
        boolean seenPos = false;
        boolean seenNeg = false;
        for (LegRuntime leg : legs) {
            if (leg.arm) {
                continue;
            }
            if (leg.side > 0 && !seenPos) {
                seenPos = true;
                cbw$trackArmLegCycle(access, 1, leg.swingStart);
            } else if (leg.side <= 0 && !seenNeg) {
                seenNeg = true;
                cbw$trackArmLegCycle(access, -1, leg.swingStart);
            }
            if (seenPos && seenNeg) {
                break;
            }
        }
    }

    @Unique
    private static void cbw$trackArmLegCycle(WalkerPoseAccess access, int side, long swingStart) {
        if (swingStart <= 0) {
            return;
        }
        long last = access.getArmLegSwingStart(side);
        if (last != Long.MIN_VALUE && swingStart <= last) {
            return;
        }
        if (last != Long.MIN_VALUE && last > 0) {
            long interval = swingStart - last;
            if (interval >= 4 && interval <= 160) {
                access.setArmLegCycleTicks(side, interval);
            } else if (interval > 160) {
                access.setArmLegCycleTicks(side, 0.0);
            }
        } else if (access.getArmLegCycleTicks(side) < 4.0) {
            long otherLast = access.getArmLegSwingStart(-side);
            if (otherLast != Long.MIN_VALUE && otherLast > 0) {
                long halfCycle = Math.abs(swingStart - otherLast);
                if (halfCycle >= 2 && halfCycle <= 80) {
                    double estimate = halfCycle * 2.0;
                    access.setArmLegCycleTicks(side, estimate);
                    if (access.getArmLegCycleTicks(-side) < 4.0) {
                        access.setArmLegCycleTicks(-side, estimate);
                    }
                }
            }
        }
        access.setArmLegSwingStart(side, swingStart);
    }

    @Unique
    private static void cbw$applyElbowSwing(LegRuntime arm, double effectiveRun, double amp,
                                            double moving, double elbowScale, double elbowAheadScale,
                                            double omega, double dt, double decay) {
        int elbow = arm.elbow;
        if (elbow < 0 || elbow >= arm.built.angles.length || elbow >= arm.armBase.length
                || (arm.stillJoints != null && elbow < arm.stillJoints.length && arm.stillJoints[elbow])) {
            return;
        }
        double ahead = cbw$clamp(arm.armSwing * arm.armForwardSign / Math.max(0.15, amp), 0.0, 1.0);
        double bendTarget = arm.elbowForwardSign * cbw$clamp(moving, 0.0, 1.0) * elbowScale
                * (Math.toRadians(12.0) + Math.toRadians(25.0) * effectiveRun
                + Math.toRadians(25.0) * ahead * elbowAheadScale);
        double bendError = arm.elbowBend - bendTarget;
        double bendTerm = arm.elbowBendVel + omega * bendError;
        arm.elbowBend = bendTarget + (bendError + bendTerm * dt) * decay;
        arm.elbowBendVel = (arm.elbowBendVel - omega * bendTerm * dt) * decay;
        arm.built.angles[elbow] = arm.armBase[elbow] + arm.elbowBend;
    }

    /**
     * Stock shoulder swing uses a fixed low-frequency critical spring, so at high cadence it
     * lags far behind the legs and can flip into same-side arm/leg motion. In off mode at
     * high gears, drive the arm from the same-side leg's swing cycle through a fast critical
     * spring so swing frequency and side phase stay locked to the gait. The target is a smooth
     * cosine over the whole leg cycle instead of the raw foot sawtooth, so the arm does not
     * have to snap backwards at the end of the leg swing.
     */
    @Inject(method = "swingArms", at = @At("RETURN"))
    private static void cbw$phaseLockHighGearArmSwing(WalkerCoreBlockEntity be, List<LegRuntime> legs,
                                                      Pose3dc pose, BlockPos core, Vec3 fwd, Direction facing,
                                                      long time, double run, CallbackInfo ci) {
        cbw$phaseLockHighGearArmSwingInternal(be, legs, pose, core, fwd, facing, time, run);
        WalkerArmAim.apply(be, pose, core, facing, time);
    }

    @Unique
    private static void cbw$phaseLockHighGearArmSwingInternal(WalkerCoreBlockEntity be, List<LegRuntime> legs,
                                                              Pose3dc pose, BlockPos core, Vec3 fwd, Direction facing,
                                                              long time, double run) {
        if (WalkerPoseAccess.torsoHeightStabilized(be) || be.gear < 2
                || be.parked || WalkerJetEnhancements.isFlying(be) || !be.upright()) {
            return;
        }
        WalkerPoseAccess access = be instanceof WalkerPoseAccess a ? a : null;
        if (access != null) {
            cbw$trackArmLegCycles(access, legs);
        }
        // Turning raises the stepping cadence (turn-in-place steps are shorter and more
        // frequent). Keeping the fast phase-locked spring here would force the arms to
        // follow every turning step and flap too quickly. Fall back to stock's soft,
        // low-frequency arm spring during turns so arm cadence may lag the legs.
        double turn = Math.min(1.0, Math.abs(be.yawRate) / CBW_TURN_ARM_DECOUPLE_RATE);
        boolean turnDecoupled = turn > CBW_TURN_ARM_DECOUPLE_MIN;
        double speed = Math.hypot(be.targetVelocity.x, be.targetVelocity.z);
        if (speed < 0.5 && Math.abs(be.yawRate) < 0.1) {
            if (access != null) {
                access.setArmWaveBlend(1, 0.0);
                access.setArmWaveBlend(-1, 0.0);
            }
            return;
        }
        // run already carries the high-gear / fine-tune amplitude scaling from the HEAD modifier.
        double effectiveRun = run;
        double amp = Math.toRadians(30.0) + Math.toRadians(30.0) * effectiveRun;
        boolean fineTune = cbw$isGear3Or5ArmTuning(be);
        double elbowScale = fineTune ? CBW_GEAR35_ELBOW_SCALE : 1.0;
        double elbowAheadScale = fineTune ? CBW_GEAR35_ELBOW_AHEAD_SCALE : 1.0;
        double omega = CBW_ARM_SYNC_OMEGA;
        double dt = CBW_ARM_SYNC_DT;
        double decay = Math.exp(-omega * dt);
        if (turnDecoupled && access != null) {
            access.setArmWaveBlend(1, 0.0);
            access.setArmWaveBlend(-1, 0.0);
        }
        for (LegRuntime arm : be.legs) {
            if (!arm.arm || arm.armBase == null || arm.built.angles.length == 0 || arm.heldElsewhere()) {
                continue;
            }
            if (armInput(be, arm) != null) {
                continue;
            }
            if (access == null) {
                continue;
            }
            if (turnDecoupled) {
                double activity = cbw$clamp(
                        Math.abs(arm.armSwing * arm.armForwardSign) / Math.max(0.15, amp), 0.0, 1.0);
                cbw$applyElbowSwing(arm, effectiveRun, amp,
                        cbw$clamp(effectiveRun + activity * 0.5, 0.0, 1.0),
                        elbowScale, elbowAheadScale, omega, dt, decay);
                continue;
            }
            long lastSwing = access.getArmLegSwingStart(arm.side);
            double cycleTicks = access.getArmLegCycleTicks(arm.side);
            if (lastSwing <= 0 || cycleTicks < 4.0) {
                // Cycle timing is not known yet (first step); leave stock's soft arm shoulder
                // motion in place, but still suppress forearm lift for fine-tuned gears.
                access.setArmWaveBlend(arm.side, 0.0);
                double activity = cbw$clamp(
                        Math.abs(arm.armSwing * arm.armForwardSign) / Math.max(0.15, amp), 0.0, 1.0);
                cbw$applyElbowSwing(arm, effectiveRun, amp,
                        cbw$clamp(effectiveRun + activity * 0.5, 0.0, 1.0),
                        elbowScale, elbowAheadScale, omega, dt, decay);
                continue;
            }
            double elapsed = Math.max(0.0, time - lastSwing);
            double phase = Math.PI * 2.0 * elapsed / cycleTicks;
            // At same-side leg swing start the arm is at its forward extreme.
            double stride = -Math.cos(phase);
            // stride selects the same-side leg, so negate to swing opposite that leg.
            double targetArm = -stride * amp * arm.armForwardSign;
            double blend = Math.min(1.0, access.getArmWaveBlend(arm.side) + CBW_ARM_WAVE_FADE_STEP);
            access.setArmWaveBlend(arm.side, blend);
            targetArm = arm.armSwing * (1.0 - blend) + targetArm * blend;
            double error = arm.armSwing - targetArm;
            double term = arm.armSwingVel + omega * error;
            arm.armSwing = targetArm + (error + term * dt) * decay;
            arm.armSwingVel = (arm.armSwingVel - omega * term * dt) * decay;
            int shoulder = arm.shoulder;
            if (shoulder >= 0 && shoulder < arm.built.angles.length && shoulder < arm.armBase.length
                    && !(arm.stillJoints != null && shoulder < arm.stillJoints.length && arm.stillJoints[shoulder])) {
                arm.built.angles[shoulder] = arm.armBase[shoulder] + arm.armSwing;
            }
            cbw$applyElbowSwing(arm, effectiveRun, amp,
                    Math.abs(stride) * blend * 3.0 + effectiveRun,
                    elbowScale, elbowAheadScale, omega, dt, decay);
        }
    }

    @Redirect(method = "plan",
            at = @At(value = "INVOKE",
                    target = "Ldev/letitwalk/core/LegGait;speed()D",
                    ordinal = 0))
    private static double cbw$bipedGaitSpeed(LegGait gait) {
        double speed = gait.speed();
        WalkerCoreBlockEntity be = CBW_PLAN_WALKER.get();
        if (be != null && cbw$isBiped(be)) {
            double scale = CBW_BIPED_SPEED_SCALE;
            if (be.gear >= 4) {
                scale *= CBW_GEAR5_SPEED_TRIM;
            }
            return speed * scale;
        }
        return speed;
    }

    @Redirect(method = "plan",
            at = @At(value = "INVOKE",
                    target = "Ldev/letitwalk/core/LegGait;stride()D"))
    private static double cbw$bipedStrideTrigger(LegGait gait) {
        double stride = gait.stride();
        WalkerCoreBlockEntity be = CBW_PLAN_WALKER.get();
        if (be != null && cbw$isBiped(be)) {
            double scale = CBW_BIPED_STRIDE_TRIGGER_SCALE;
            if (be.gear >= 4) {
                scale *= CBW_GEAR5_STRIDE_TRIGGER_SCALE;
            }
            return stride * scale;
        }
        return stride;
    }

    @Redirect(method = "plan",
            at = @At(value = "INVOKE",
                    target = "Ldev/letitwalk/walker/LegRuntime;maxHalfStride()D",
                    ordinal = 0))
    private static double cbw$bipedHalfStrideFirst(LegRuntime leg) {
        double stride = leg.maxHalfStride();
        WalkerCoreBlockEntity be = CBW_PLAN_WALKER.get();
        if (be != null && leg.biped() && cbw$isBiped(be)) {
            double scale = CBW_BIPED_STRIDE_SCALE;
            if (be.gear >= 4) {
                scale *= CBW_GEAR5_HALF_STRIDE_SCALE;
            }
            return stride * scale;
        }
        return stride;
    }

    @Redirect(method = "plan",
            at = @At(value = "INVOKE",
                    target = "Ldev/letitwalk/walker/LegRuntime;maxHalfStride()D",
                    ordinal = 1))
    private static double cbw$bipedHalfStrideAhead(LegRuntime leg) {
        double stride = leg.maxHalfStride();
        WalkerCoreBlockEntity be = CBW_PLAN_WALKER.get();
        if (be != null && leg.biped() && cbw$isBiped(be)) {
            double scale = CBW_BIPED_STRIDE_SCALE;
            if (be.gear >= 4) {
                scale *= CBW_GEAR5_HALF_STRIDE_SCALE;
            }
            return stride * scale;
        }
        return stride;
    }
}
