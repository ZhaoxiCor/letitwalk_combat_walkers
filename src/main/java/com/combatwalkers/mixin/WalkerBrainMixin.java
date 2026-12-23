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
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
    private static final ThreadLocal<Map<LegRuntime, double[]>> CBW_ARM_SNAPSHOT =
            ThreadLocal.withInitial(HashMap::new);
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
    private static final double CBW_TURN_STRIDE_BLEND_RATE = 0.30;
    @Unique
    private static final double CBW_TURN_STRIDE_TRIGGER_SCALE = 1.083;
    @Unique
    private static final double CBW_TURN_HALF_STRIDE_SCALE = 0.65;
    @Unique
    private static final double CBW_TURN_GRIP_ACCEL = 6.5;
    @Unique
    private static final double CBW_STOCK_MIN_RATIO = 0.85;
    @Unique
    private static final double CBW_STOCK_MAX_RATIO = 1.05;
    @Unique
    private static final double CBW_STOCK_VAULT_GAIN = 0.7;
    @Unique
    private static final double CBW_ARM_SYNC_OMEGA = 30.0;
    @Unique
    private static final double CBW_ARM_SYNC_DT = 0.05;
    @Unique
    private static final double CBW_ARM_MAX_VEL = 5.5;
    @Unique
    private static final double CBW_ARM_WAVE_FADE_STEP = 0.12;
    @Unique
    private static final double CBW_ARM_STEP_PERIOD_MIN = 3.0;
    @Unique
    private static final double CBW_ARM_STEP_PERIOD_MAX = 120.0;
    @Unique
    private static final double CBW_ARM_STEP_PERIOD_SMOOTH = 0.45;
    @Unique
    private static final double CBW_ARM_PHASE_CORRECT_GAIN = 0.25;
    @Unique
    private static final double CBW_ARM_MIN_SWAY_PERIOD = 12.0;
    @Unique
    private static final double CBW_TURN_SLIP_RATE = 0.35;
    @Unique
    private static final double CBW_TURN_SLIP_DAMP = 1.0;

    @Shadow
    private static int[] armInput(WalkerCoreBlockEntity be, LegRuntime arm) {
        throw new AssertionError();
    }

    @Shadow
    private static Vec3 updateUrgency(WalkerCoreBlockEntity be, Pose3dc pose, Vector3d velocity,
                                      double fallSpeed, Vec3 fwd, boolean driving) {
        throw new AssertionError();
    }

    /**
     * High-speed turns require more lateral friction than the legs can provide, so the hull
     * velocity lags the rotating facing direction and every planted planar leg slides across
     * its plane. Cap the commanded yaw rate to the traction-limited centripetal acceleration
     * in off mode; the walker then carves a wider, grip-consistent arc with planted feet.
     */
    @Inject(method = "plan",
            at = @At(value = "FIELD",
                    target = "Ldev/letitwalk/content/WalkerCoreBlockEntity;yawRate:D",
                    opcode = org.objectweb.asm.Opcodes.PUTFIELD, ordinal = 0, shift = At.Shift.AFTER))
    private static void cbw$limitTurnForGrip(WalkerCoreBlockEntity be, ServerSubLevel sub, Pose3dc pose, CallbackInfo ci) {
        if (WalkerPoseAccess.torsoHeightStabilized(be) || be.parked || be.flying || !cbw$isBiped(be)) {
            return;
        }
        double speed = Math.hypot(be.targetVelocity.x, be.targetVelocity.z);
        if (speed <= 1.0 || be.yawRate == 0.0) {
            return;
        }
        double grip = cbw$clamp(be.friction, 0.2, 1.5);
        double cap = CBW_TURN_GRIP_ACCEL * grip / speed;
        if (Math.abs(be.yawRate) > cap) {
            double capped = Math.copySign(cap, be.yawRate);
            be.yawRate = capped;
            if (Math.abs(be.turnRate) > cap) {
                be.turnRate = Math.copySign(cap, be.turnRate);
            }
        }
    }

    /**
     * A high-speed turn makes the hull velocity lag behind the rotating facing direction.
     * Stock updateUrgency treats that normal lateral velocity as an external shove, which
     * flips the walker into scramble mode (min 2-tick swings, boosted foot speed, no pacing).
     * In off mode, damp the lateral shove component proportionally to the turn rate so a
     * normal turn keeps a calm, natural gait while abrupt sideways impacts still register.
     */
    @Redirect(method = "plan",
            at = @At(value = "INVOKE",
                    target = "Ldev/letitwalk/walker/WalkerBrain;updateUrgency(Ldev/letitwalk/content/WalkerCoreBlockEntity;Ldev/ryanhcode/sable/companion/math/Pose3dc;Lorg/joml/Vector3d;DLnet/minecraft/world/phys/Vec3;Z)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 cbw$turnAwareUrgency(WalkerCoreBlockEntity be, Pose3dc pose, Vector3d velocity,
                                             double fallSpeed, Vec3 fwd, boolean driving) {
        if (driving && !WalkerPoseAccess.torsoHeightStabilized(be)) {
            double turn = Math.min(1.0, Math.abs(be.yawRate) / CBW_TURN_SLIP_RATE);
            if (turn > 0.0) {
                double len = Math.hypot(fwd.x, fwd.z);
                if (len > 1.0E-6) {
                    double fx = fwd.x / len;
                    double fz = fwd.z / len;
                    double rx = velocity.x - be.targetVelocity.x;
                    double rz = velocity.z - be.targetVelocity.z;
                    double along = rx * fx + rz * fz;
                    double latX = rx - along * fx;
                    double latZ = rz - along * fz;
                    double drop = CBW_TURN_SLIP_DAMP * turn;
                    Vector3d adjusted = new Vector3d(
                            velocity.x - latX * drop,
                            velocity.y,
                            velocity.z - latZ * drop);
                    return updateUrgency(be, pose, adjusted, fallSpeed, fwd, driving);
                }
            }
        }
        return updateUrgency(be, pose, velocity, fallSpeed, fwd, driving);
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
        int walking = 0;
        for (LegRuntime leg : be.legs) {
            if (!leg.arm && ++walking > 2) {
                return false;
            }
        }
        return walking > 0;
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

    /**
     * Tracks the latest step (swing start) across all walking legs and smooths the
     * half-cycle duration between consecutive steps. Arms are driven from this global
     * step anchor instead of a per-side same-side cycle, so every step re-anchors the
     * wave and the period converges without ever wrapping past an extreme.
     */
    @Unique
    private static LegRuntime cbw$trackArmSteps(WalkerPoseAccess access, List<LegRuntime> legs) {
        LegRuntime latest = null;
        for (LegRuntime leg : legs) {
            if (leg.arm || leg.swingStart <= 0L) {
                continue;
            }
            if (latest == null || leg.swingStart > latest.swingStart) {
                latest = leg;
            }
        }
        if (latest == null) {
            return null;
        }
        long stored = access.getArmStepStart();
        if (latest.swingStart > stored) {
            double desiredPhase = latest.side > 0 ? 0.0 : Math.PI;
            if (stored != Long.MIN_VALUE && stored > 0L) {
                long interval = latest.swingStart - stored;
                if (interval >= (long) CBW_ARM_STEP_PERIOD_MIN
                        && interval <= (long) CBW_ARM_STEP_PERIOD_MAX) {
                    double period = access.getArmStepPeriod();
                    if (period < CBW_ARM_STEP_PERIOD_MIN) {
                        period = (double) interval;
                        access.setArmWavePhase(desiredPhase);
                        access.setArmWaveCorrection(0.0);
                    } else {
                        period += ((double) interval - period) * CBW_ARM_STEP_PERIOD_SMOOTH;
                        double phase = cbw$wrapPhase(access.getArmWavePhase());
                        double error = cbw$wrapPi(desiredPhase - phase);
                        access.setArmWaveCorrection(access.getArmWaveCorrection() + error);
                    }
                    access.setArmStepPeriod(cbw$clamp(period, CBW_ARM_STEP_PERIOD_MIN, CBW_ARM_STEP_PERIOD_MAX));
                }
            } else {
                access.setArmWavePhase(desiredPhase);
                access.setArmWaveCorrection(0.0);
            }
            access.setArmStepStart(latest.swingStart);
        }
        return latest;
    }

    @Unique
    private static double cbw$wrapPhase(double phase) {
        double twoPi = Math.PI * 2.0;
        double wrapped = phase % twoPi;
        return wrapped < 0.0 ? wrapped + twoPi : wrapped;
    }

    @Unique
    private static double cbw$wrapPi(double angle) {
        double twoPi = Math.PI * 2.0;
        double wrapped = angle % twoPi;
        if (wrapped > Math.PI) {
            wrapped -= twoPi;
        } else if (wrapped <= -Math.PI) {
            wrapped += twoPi;
        }
        return wrapped;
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
     * Stock swingArms runs its own arm spring every tick before our RETURN hook. Snapshot
     * our arm/lower-joint spring state up front so the phase-locked driver integrates from
     * its own previous state instead of being re-excited by stock's slower spring each tick.
     */
    @Inject(method = "swingArms", at = @At("HEAD"))
    private static void cbw$captureArmState(WalkerCoreBlockEntity be, List<LegRuntime> legs,
                                            Pose3dc pose, BlockPos core, Vec3 fwd, Direction facing,
                                            long time, double run, CallbackInfo ci) {
        Map<LegRuntime, double[]> snapshot = CBW_ARM_SNAPSHOT.get();
        snapshot.clear();
        if (WalkerPoseAccess.torsoHeightStabilized(be) || be.gear < 2 || !cbw$isBiped(be)) {
            return;
        }
        for (LegRuntime arm : be.legs) {
            if (!arm.arm) {
                continue;
            }
            double[] state = snapshot.get(arm);
            if (state == null) {
                state = new double[4];
                snapshot.put(arm, state);
            }
            state[0] = arm.armSwing;
            state[1] = arm.armSwingVel;
            state[2] = arm.elbowBend;
            state[3] = arm.elbowBendVel;
        }
    }

    /**
     * Stock shoulder swing uses a fixed low-frequency critical spring, so at high cadence it
     * lags far behind the legs and can flip into same-side arm/leg motion. In off mode at
     * high gears, drive the arms from a continuous phase oscillator anchored to each step
     * start (stepping-side arm forward at the fresh step, opposite arm back), advanced half
     * a cycle per step period and smoothly corrected as cadence changes. The phase never
     * wraps past an extreme, so startup or irregular cadence cannot produce high-frequency
     * flaps or snaps, while the arms stay opposite the same-side leg.
     */
    @Inject(method = "swingArms", at = @At("RETURN"))
    private static void cbw$phaseLockHighGearArmSwing(WalkerCoreBlockEntity be, List<LegRuntime> legs,
                                                      Pose3dc pose, BlockPos core, Vec3 fwd, Direction facing,
                                                      long time, double run, CallbackInfo ci) {
        cbw$phaseLockHighGearArmSwingInternal(be, legs, pose, core, fwd, facing, time, run);
        WalkerArmAim.apply(be, pose, core, facing, time);
        CBW_ARM_SNAPSHOT.get().clear();
    }

    @Unique
    private static void cbw$phaseLockHighGearArmSwingInternal(WalkerCoreBlockEntity be, List<LegRuntime> legs,
                                                              Pose3dc pose, BlockPos core, Vec3 fwd, Direction facing,
                                                              long time, double run) {
        if (WalkerPoseAccess.torsoHeightStabilized(be) || be.gear < 2
                || be.parked || WalkerJetEnhancements.isFlying(be) || !be.upright()
                || !cbw$isBiped(be)) {
            return;
        }
        WalkerPoseAccess access = be instanceof WalkerPoseAccess a ? a : null;
        if (access == null) {
            return;
        }
        LegRuntime latestStep = cbw$trackArmSteps(access, legs);
        // Turning raises the stepping cadence (turn-in-place steps are shorter and more
        // frequent). Keeping the fast phase-locked spring here would force the arms to
        // follow every turning step and flap too quickly. Fall back to stock's soft,
        // low-frequency arm spring during turns so arm cadence may lag the legs.
        double turn = Math.min(1.0, Math.abs(be.yawRate) / CBW_TURN_ARM_DECOUPLE_RATE);
        boolean turnDecoupled = turn > CBW_TURN_ARM_DECOUPLE_MIN;
        double speed = Math.hypot(be.targetVelocity.x, be.targetVelocity.z);
        if (speed < 0.5 && Math.abs(be.yawRate) < 0.1) {
            access.setArmWaveBlend(1, 0.0);
            access.setArmWaveBlend(-1, 0.0);
            long idleStepStart = access.getArmStepStart();
            if (idleStepStart > 0L && time - idleStepStart > 20L) {
                access.setArmStepPeriod(0.0);
                access.setArmWavePhase(0.0);
                access.setArmWaveCorrection(0.0);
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
        long stepStart = access.getArmStepStart();
        double stepPeriod = access.getArmStepPeriod();
        boolean tracking = latestStep != null
                && stepPeriod >= CBW_ARM_STEP_PERIOD_MIN && stepStart > 0L
                && (double) (time - stepStart) <= Math.max(30.0, stepPeriod * 2.5 + 6.0);
        double wave = 0.0;
        if (tracking) {
            // Continuous oscillator: phase advances half a cycle per step period and each new
            // step corrects the accumulated phase error gradually instead of snapping the arm.
            double swayPeriod = Math.max(stepPeriod, CBW_ARM_MIN_SWAY_PERIOD);
            double phase = cbw$wrapPhase(access.getArmWavePhase() + Math.PI / swayPeriod);
            double correction = access.getArmWaveCorrection();
            if (correction != 0.0) {
                double adjust = correction * CBW_ARM_PHASE_CORRECT_GAIN;
                phase = cbw$wrapPhase(phase + adjust);
                correction -= adjust;
                if (Math.abs(correction) < 1.0E-4) {
                    correction = 0.0;
                }
                access.setArmWaveCorrection(correction);
            }
            access.setArmWavePhase(phase);
            wave = Math.cos(phase);
        }
        boolean phaseReady = tracking && !turnDecoupled;
        if (turnDecoupled) {
            access.setArmWaveBlend(1, 0.0);
            access.setArmWaveBlend(-1, 0.0);
        }
        Map<LegRuntime, double[]> snapshot = CBW_ARM_SNAPSHOT.get();
        for (LegRuntime arm : be.legs) {
            if (!arm.arm || arm.armBase == null || arm.built.angles.length == 0 || arm.heldElsewhere()) {
                continue;
            }
            if (armInput(be, arm) != null) {
                continue;
            }
            double[] saved = snapshot.get(arm);
            if (turnDecoupled) {
                if (saved != null) {
                    arm.elbowBend = saved[2];
                    arm.elbowBendVel = saved[3];
                }
                double activity = cbw$clamp(
                        Math.abs(arm.armSwing * arm.armForwardSign) / Math.max(0.15, amp), 0.0, 1.0);
                cbw$applyElbowSwing(arm, effectiveRun, amp,
                        cbw$clamp(effectiveRun + activity * 0.5, 0.0, 1.0),
                        elbowScale, elbowAheadScale, omega, dt, decay);
                continue;
            }
            if (!phaseReady) {
                // No fresh step timing yet (first steps or idle restart); leave stock's soft
                // arm shoulder motion in place, but still suppress forearm lift for fine-tuned gears.
                access.setArmWaveBlend(arm.side, 0.0);
                if (saved != null) {
                    arm.elbowBend = saved[2];
                    arm.elbowBendVel = saved[3];
                }
                double activity = cbw$clamp(
                        Math.abs(arm.armSwing * arm.armForwardSign) / Math.max(0.15, amp), 0.0, 1.0);
                cbw$applyElbowSwing(arm, effectiveRun, amp,
                        cbw$clamp(effectiveRun + activity * 0.5, 0.0, 1.0),
                        elbowScale, elbowAheadScale, omega, dt, decay);
                continue;
            }
            if (saved != null) {
                arm.armSwing = saved[0];
                arm.armSwingVel = saved[1];
                arm.elbowBend = saved[2];
                arm.elbowBendVel = saved[3];
            }
            // Phase 0 puts the positive-side arm at the forward extreme and the negative-side
            // arm at the back extreme; half a cycle later the arms have swapped extremes.
            double sideSign = arm.side > 0 ? 1.0 : -1.0;
            double targetArm = sideSign * wave * amp * arm.armForwardSign;
            double blend = Math.min(1.0, access.getArmWaveBlend(arm.side) + CBW_ARM_WAVE_FADE_STEP);
            access.setArmWaveBlend(arm.side, blend);
            targetArm = arm.armSwing * (1.0 - blend) + targetArm * blend;
            double error = arm.armSwing - targetArm;
            double term = arm.armSwingVel + omega * error;
            arm.armSwing = targetArm + (error + term * dt) * decay;
            arm.armSwingVel = cbw$clamp((arm.armSwingVel - omega * term * dt) * decay,
                    -CBW_ARM_MAX_VEL, CBW_ARM_MAX_VEL);
            int shoulder = arm.shoulder;
            if (shoulder >= 0 && shoulder < arm.built.angles.length && shoulder < arm.armBase.length
                    && !(arm.stillJoints != null && shoulder < arm.stillJoints.length && arm.stillJoints[shoulder])) {
                arm.built.angles[shoulder] = arm.armBase[shoulder] + arm.armSwing;
            }
            cbw$applyElbowSwing(arm, effectiveRun, amp,
                    Math.abs(wave) * blend * 3.0 + effectiveRun,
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
            return stride * cbw$strideTriggerScale(be);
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
            return stride * cbw$halfStrideScale(be);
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
            return stride * cbw$halfStrideScale(be);
        }
        return stride;
    }

    /**
     * Off-mode normally lengthens biped strides, which works while walking straight but
     * makes a turning walker swing huge arcs with planar legs; the planted foot drifts far
     * out of its leg plane and is dragged around. During turns, shorten both the stride
     * trigger and half-stride lead toward stock-like values so the legs take compact,
     * rhythmic steps around the curve instead of long scraping ones.
     */
    @Unique
    private static double cbw$turnStrideBlend(WalkerCoreBlockEntity be) {
        return cbw$clamp(Math.abs(be.yawRate) / CBW_TURN_STRIDE_BLEND_RATE, 0.0, 1.0);
    }

    @Unique
    private static double cbw$strideTriggerScale(WalkerCoreBlockEntity be) {
        double scale = CBW_BIPED_STRIDE_TRIGGER_SCALE;
        if (be.gear >= 4) {
            scale *= CBW_GEAR5_STRIDE_TRIGGER_SCALE;
        }
        double turn = cbw$turnStrideBlend(be);
        return scale + (CBW_TURN_STRIDE_TRIGGER_SCALE - scale) * turn;
    }

    @Unique
    private static double cbw$halfStrideScale(WalkerCoreBlockEntity be) {
        double scale = CBW_BIPED_STRIDE_SCALE;
        if (be.gear >= 4) {
            scale *= CBW_GEAR5_HALF_STRIDE_SCALE;
        }
        double turn = cbw$turnStrideBlend(be);
        return scale + (CBW_TURN_HALF_STRIDE_SCALE - scale) * turn;
    }
}
