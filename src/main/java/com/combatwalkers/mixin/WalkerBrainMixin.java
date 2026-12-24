package com.combatwalkers.mixin;

import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.FlightControlFlags;
import com.combatwalkers.content.StructuralGait;
import com.combatwalkers.content.WalkerArmAim;
import com.combatwalkers.content.WalkerJetEnhancements;
import com.combatwalkers.content.WalkerPoseAccess;
import dev.letitwalk.WalkersConfig;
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
 * strides and a modest gait speed boost. The per-gear stride targets remain tuning
 * wishes, but the lead and trigger travel of every walking leg are capped by the
 * reachable forward/rear envelope of that leg's real joint chain (see
 * {@link StructuralGait}). Torso vault/drop and forward lean are unchanged.
 * High-gear arm swing is driven from same-side foot position through a responsive
 * wave and fast, acceleration-limited spring so arms stay opposite their own leg
 * without startup twitches; turns damp the swing amplitude instead of falling back
 * to the slow stock spring, whose phase lag could flip the arms into same-side motion.
 * Gear 3 uses a slightly tighter shoulder sweep shifted a little further behind
 * neutral, without changing the other gears.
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
    private static final double CBW_GEAR3_ARM_AMP_TRIM = 0.90;
    @Unique
    private static final double CBW_GEAR5_ARM_AMP_TRIM = 0.95;
    @Unique
    private static final double CBW_GEAR35_ELBOW_SCALE = 0.82;
    @Unique
    private static final double CBW_GEAR35_ELBOW_AHEAD_SCALE = 0.45;
    @Unique
    private static final double CBW_GEAR3_HALF_STRIDE_SCALE = 0.82;
    @Unique
    private static final double CBW_GEAR4_STRIDE_TRIGGER_SCALE = 1.8;
    @Unique
    private static final double CBW_GEAR4_HALF_STRIDE_SCALE = 1.26;
    @Unique
    private static final double CBW_GEAR5_STRIDE_TRIGGER_SCALE = 2.7;
    @Unique
    private static final double CBW_GEAR5_HALF_STRIDE_SCALE = 1.5;
    @Unique
    private static final double CBW_GEAR5_SPEED_TRIM = 0.92;
    @Unique
    private static final double CBW_GEAR4_FOOT_SPEED_SCALE = 1.2;
    @Unique
    private static final double CBW_GEAR5_FOOT_SPEED_SCALE = 1.0;
    @Unique
    private static final double CBW_TURN_ARM_DAMP_RATE = 0.35;
    @Unique
    private static final double CBW_TURN_ARM_AMP_DAMP = 0.55;
    @Unique
    private static final ThreadLocal<WalkerCoreBlockEntity> CBW_PLAN_WALKER = new ThreadLocal<>();
    @Unique
    private static final ThreadLocal<WalkerCoreBlockEntity> CBW_GEAR_PLAN_WALKER = new ThreadLocal<>();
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
    private static final double CBW_GEAR4_TURN_STRIDE_TRIGGER_SCALE = 1.55;
    @Unique
    private static final double CBW_GEAR4_TURN_HALF_STRIDE_SCALE = 1.08;
    @Unique
    private static final double CBW_GEAR5_TURN_STRIDE_TRIGGER_SCALE = 1.7;
    @Unique
    private static final double CBW_GEAR5_TURN_HALF_STRIDE_SCALE = 1.15;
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
    private static final double CBW_ARM_MAX_ACCEL = 4.0;
    @Unique
    private static final double CBW_ARM_WAVE_FADE_STEP = 0.12;
    @Unique
    private static final double CBW_ARM_WAVE_SMOOTH = 0.70;
    @Unique
    private static final double CBW_ARM_BACK_BIAS = Math.toRadians(6.0);
    @Unique
    private static final double CBW_GEAR3_ARM_BACK_BIAS = Math.toRadians(9.0);
    @Unique
    private static final double CBW_TURN_SLIP_RATE = 0.35;
    @Unique
    private static final double CBW_TURN_SLIP_DAMP = 1.0;
    @Unique
    private static final double CBW_STOCK_TRIGGER_FACTOR = 0.7;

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
        CBW_GEAR_PLAN_WALKER.set(be);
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
        CBW_GEAR_PLAN_WALKER.remove();
        double[] savedHeightOffset = CBW_FLIGHT_HEIGHT_OFFSET.get();
        if (!Double.isNaN(savedHeightOffset[0])) {
            be.heightOffset = savedHeightOffset[0];
            savedHeightOffset[0] = Double.NaN;
        }
        CBW_PLAN_WALKER.remove();
    }

    /**
     * Stock plan derives its top speed gear from RPM and the global config, then
     * assigns that top to be.gear and the energy load. Cap that top for combat
     * walkers at the controller/core ceiling (displayed gear 1..5 maps to stock
     * index 0..4). Non-combat walkers keep the untouched stock value.
     */
    @Redirect(method = "plan", at = @At(value = "INVOKE",
            target = "Ldev/letitwalk/WalkersConfig;maxGear()I"))
    private static int cbw$capCombatWalkerSpeedGear() {
        int configured = WalkersConfig.maxGear();
        WalkerCoreBlockEntity be = CBW_GEAR_PLAN_WALKER.get();
        if (be instanceof CombatWalkerAccess access) {
            CombatWalkerState state = access.getCombatWalkerState();
            if (state != null) {
                return Math.min(configured, state.maxSpeedGear() - 1);
            }
        }
        return configured;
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
        if (be.gear == 2) {
            scale *= CBW_GEAR3_ARM_AMP_TRIM;
        } else if (be.gear >= 4) {
            scale *= CBW_GEAR5_ARM_AMP_TRIM;
        }
        return scale;
    }

    /**
     * Gears 3-5 (gear index 2-4) run a slightly tighter arm swing than stock; gear 5 also
     * gets its own stride-scaled target before the common high-gear reduction. Gear 3 trims
     * the shoulder run a little further than the shared high-gear scale. Gears 3 and 5 also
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
     * our arm/lower-joint spring state up front so the foot-driven driver integrates from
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
     * high gears, drive each arm from its same-side foot's fore/aft position through a
     * smoothed wave and fast critical spring: same-side foot ahead puts that arm back, foot
     * behind puts it forward. Because the target follows foot position instead of an
     * estimated step period, arms stay opposite the leg through rapid, uneven, or starting
     * steps without phase wraps or high-frequency twitches.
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
        // Turning raises the stepping cadence (turn-in-place steps are shorter and more
        // frequent). Never hand the shoulders back to stock's slow spring here: its phase
        // lag is exactly what flips high-cadence arm swing into same-side motion. Keep the
        // fast, phase-correct foot-driven spring and fade the swing amplitude during turns
        // instead, so the arms calm down without losing their opposite-leg phase.
        double turn = Math.min(1.0, Math.abs(be.yawRate) / CBW_TURN_ARM_DAMP_RATE);
        double turnAmp = 1.0 - CBW_TURN_ARM_AMP_DAMP * turn;
        double speed = Math.hypot(be.targetVelocity.x, be.targetVelocity.z);
        if (speed < 0.5 && Math.abs(be.yawRate) < 0.1) {
            access.setArmWaveBlend(1, 0.0);
            access.setArmWaveBlend(-1, 0.0);
            access.setArmWave(1, 0.0);
            access.setArmWave(-1, 0.0);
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
        Map<LegRuntime, double[]> snapshot = CBW_ARM_SNAPSHOT.get();
        for (LegRuntime arm : be.legs) {
            if (!arm.arm || arm.armBase == null || arm.built.angles.length == 0 || arm.heldElsewhere()) {
                continue;
            }
            if (armInput(be, arm) != null) {
                continue;
            }
            double[] saved = snapshot.get(arm);
            double sum = 0.0;
            int count = 0;
            for (LegRuntime leg : legs) {
                if (leg.arm || leg.side != arm.side) {
                    continue;
                }
                Vec3 neutral = pose.transformPosition(leg.neutralLocal(core));
                Vec3 foot = leg.footWorld((double) time);
                double along = (foot.x - neutral.x) * fwd.x + (foot.z - neutral.z) * fwd.z;
                // Arm phase follows the same foot position relative to the actual
                // structure-bounded lead. Normalizing by the old, larger wish would
                // silently shrink the swing whenever the structural cap is active.
                double half = Math.max(0.15, cbw$structuralHalfStride(leg));
                sum += cbw$clamp(along / half, -1.0, 1.0);
                count++;
            }
            if (count == 0) {
                continue;
            }
            double rawWave = sum / (double) count;
            double wave = access.getArmWave(arm.side);
            wave += (rawWave - wave) * CBW_ARM_WAVE_SMOOTH;
            access.setArmWave(arm.side, wave);
            if (saved != null) {
                arm.armSwing = saved[0];
                arm.armSwingVel = saved[1];
                arm.elbowBend = saved[2];
                arm.elbowBendVel = saved[3];
            }
            // Same-side foot ahead puts its arm back, matching natural opposite arm/leg swing
            // without depending on step timing or estimated leg cycles. Gears 3-5 sit slightly
            // behind the neutral center so the arm swing reads more pulled back; gear 3 adds
            // another 3 degrees behind neutral while sharing the same phase and smoothing.
            double backBias = be.gear == 2 ? CBW_GEAR3_ARM_BACK_BIAS : CBW_ARM_BACK_BIAS;
            double targetArm = (-wave * amp * turnAmp - backBias) * arm.armForwardSign;
            double blend = Math.min(1.0, access.getArmWaveBlend(arm.side) + CBW_ARM_WAVE_FADE_STEP);
            access.setArmWaveBlend(arm.side, blend);
            targetArm = arm.armSwing * (1.0 - blend) + targetArm * blend;
            double error = arm.armSwing - targetArm;
            double term = arm.armSwingVel + omega * error;
            arm.armSwing = targetArm + (error + term * dt) * decay;
            double previousVel = arm.armSwingVel;
            double nextVel = cbw$clamp((arm.armSwingVel - omega * term * dt) * decay,
                    -CBW_ARM_MAX_VEL, CBW_ARM_MAX_VEL);
            arm.armSwingVel = cbw$clamp(nextVel, previousVel - CBW_ARM_MAX_ACCEL,
                    previousVel + CBW_ARM_MAX_ACCEL);
            int shoulder = arm.shoulder;
            if (shoulder >= 0 && shoulder < arm.built.angles.length && shoulder < arm.armBase.length
                    && !(arm.stillJoints != null && shoulder < arm.stillJoints.length && arm.stillJoints[shoulder])) {
                arm.built.angles[shoulder] = arm.armBase[shoulder] + arm.armSwing;
            }
            cbw$applyElbowSwing(arm, effectiveRun, amp,
                    Math.abs(wave) * blend * 3.0 * turnAmp + effectiveRun,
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
                    target = "Ldev/letitwalk/core/LegGait;speed()D",
                    ordinal = 1))
    private static double cbw$bipedFootSpeed(LegGait gait) {
        double speed = gait.speed();
        WalkerCoreBlockEntity be = CBW_PLAN_WALKER.get();
        if (be != null && cbw$isBiped(be)) {
            double scale = 1.0;
            if (be.gear >= 4) {
                scale = CBW_GEAR5_FOOT_SPEED_SCALE;
            } else if (be.gear >= 3) {
                scale = CBW_GEAR4_FOOT_SPEED_SCALE;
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
            double desired = stride * cbw$strideTriggerScale(be) * CBW_STOCK_TRIGGER_FACTOR;
            double effective = Math.min(desired, cbw$structuralTriggerCap(be));
            return effective / CBW_STOCK_TRIGGER_FACTOR;
        }
        return stride;
    }

    @Redirect(method = "plan",
            at = @At(value = "INVOKE",
                    target = "Ldev/letitwalk/walker/LegRuntime;maxHalfStride()D",
                    ordinal = 0))
    private static double cbw$bipedHalfStrideFirst(LegRuntime leg) {
        return cbw$structuralHalfStride(leg);
    }

    @Redirect(method = "plan",
            at = @At(value = "INVOKE",
                    target = "Ldev/letitwalk/walker/LegRuntime;maxHalfStride()D",
                    ordinal = 1))
    private static double cbw$bipedHalfStrideAhead(LegRuntime leg) {
        return cbw$structuralHalfStride(leg);
    }

    /**
     * The gear-tuned half stride is a wish, not a reach guarantee. Clamp it to
     * the envelope of the actual joint chain measured by the real IK solver.
     * Invalid/unsupported chains retain the previous value rather than making
     * an arbitrary limb unable to walk.
     */
    @Unique
    private static double cbw$structuralHalfStride(LegRuntime leg) {
        double stock = leg.maxHalfStride();
        WalkerCoreBlockEntity be = CBW_PLAN_WALKER.get();
        if (be != null && leg.biped() && cbw$isBiped(be)) {
            double wish = stock * cbw$halfStrideScale(be);
            StructuralGait.Envelope envelope = StructuralGait.measure(be, leg);
            if (!envelope.valid()) {
                return wish;
            }
            // The stock planner asks for at least 1.5 * lead of ground travel.
            // Do not accept a lead whose rear budget cannot fund that travel.
            double limit = Math.min(envelope.forward(), 2.0 * envelope.rear());
            return Math.max(0.4, Math.min(wish, limit));
        }
        return stock;
    }

    /**
     * Maximum ground travel a planted foot can absorb while remaining inside
     * the forward/rear workspace of every walking leg.
     *
     * <p>A leg lands with its foot {@code lead} ahead of neutral. If the stock
     * trigger distance is {@code travel}, lift-off occurs at
     * {@code lead - travel} relative to neutral, so the rear budget requires
     * {@code travel <= lead + rear}.</p>
     */
    @Unique
    private static double cbw$structuralTriggerCap(WalkerCoreBlockEntity be) {
        double cap = Double.POSITIVE_INFINITY;
        for (LegRuntime leg : be.walking()) {
            if (!leg.biped()) {
                continue;
            }
            StructuralGait.Envelope envelope = StructuralGait.measure(be, leg);
            if (!envelope.valid()) {
                continue;
            }
            double wish = leg.maxHalfStride() * cbw$halfStrideScale(be);
            double leadLimit = Math.min(envelope.forward(), 2.0 * envelope.rear());
            double lead = Math.max(0.4, Math.min(wish, leadLimit));
            cap = Math.min(cap, lead + envelope.rear());
        }
        return cap;
    }

    /**
     * Desired turn tuning. The structural caps in {@link #cbw$structuralHalfStride} and
     * {@link #cbw$structuralTriggerCap} still apply afterwards, so these smaller wishes
     * cannot bypass joint reach either.
     */
    @Unique
    private static double cbw$turnStrideBlend(WalkerCoreBlockEntity be) {
        return cbw$clamp(Math.abs(be.yawRate) / CBW_TURN_STRIDE_BLEND_RATE, 0.0, 1.0);
    }

    @Unique
    private static double cbw$strideTriggerScale(WalkerCoreBlockEntity be) {
        double scale = CBW_BIPED_STRIDE_TRIGGER_SCALE;
        double turnFloor = CBW_TURN_STRIDE_TRIGGER_SCALE;
        if (be.gear >= 4) {
            scale *= CBW_GEAR5_STRIDE_TRIGGER_SCALE;
            turnFloor = CBW_GEAR5_TURN_STRIDE_TRIGGER_SCALE;
        } else if (be.gear >= 3) {
            scale *= CBW_GEAR4_STRIDE_TRIGGER_SCALE;
            turnFloor = CBW_GEAR4_TURN_STRIDE_TRIGGER_SCALE;
        }
        double turn = cbw$turnStrideBlend(be);
        return scale + (turnFloor - scale) * turn;
    }

    @Unique
    private static double cbw$halfStrideScale(WalkerCoreBlockEntity be) {
        double scale = CBW_BIPED_STRIDE_SCALE;
        double turnFloor = CBW_TURN_HALF_STRIDE_SCALE;
        if (be.gear >= 4) {
            scale *= CBW_GEAR5_HALF_STRIDE_SCALE;
            turnFloor = CBW_GEAR5_TURN_HALF_STRIDE_SCALE;
        } else if (be.gear >= 3) {
            scale *= CBW_GEAR4_HALF_STRIDE_SCALE;
            turnFloor = CBW_GEAR4_TURN_HALF_STRIDE_SCALE;
        } else if (be.gear == 2) {
            scale *= CBW_GEAR3_HALF_STRIDE_SCALE;
        }
        double turn = cbw$turnStrideBlend(be);
        return scale + (turnFloor - scale) * turn;
    }
}
