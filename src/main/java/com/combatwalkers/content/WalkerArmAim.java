package com.combatwalkers.content;

import com.combatwalkers.firecontrol.model.AssistAimState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.core.JointChain;
import dev.letitwalk.walker.BuiltLeg;
import dev.letitwalk.walker.LegRuntime;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Server-side aiming for walker arms that end in a {@link WalkerHandBlock}.
 *
 * When a combat walker has fire control lock OFF and a fresh pilot crosshair
 * target, each hand-bearing arm is posed so the hand's aim axis (the hand
 * block's FACING) points from the hand toward the target. A future weapon
 * gripped by the hand can use the same aim axis for its muzzle.
 *
 * The solver works directly on the arm's rest pivots/axes and applies a
 * damped least-squares step for both muzzle travel and aim direction, then
 * limits the per-tick joint change so the arm tracks the crosshair smoothly.
 */
public final class WalkerArmAim {
    /** Maximum joint change per server tick (radians). */
    private static final double MAX_STEP = Math.toRadians(13.0D);
    private static final int ITERATIONS = 10;
    private static final double DAMPING2 = 0.012D;
    private static final double POSTURE_GAIN = 0.06D;
    private static final double ITERATION_DELTA_LIMIT = 0.5D;
    private static final double ANGLE_EPSILON = Math.toRadians(0.2D);
    private static final double ARM_LIMIT = Math.toRadians(170.0D);
    private static final double ELBOW_LIMIT = Math.toRadians(150.0D);
    private static final double ELBOW_NEAR_REST = Math.toRadians(0.05D);
    /** Solved orientation residual above this means the target is in an arm dead zone. */
    private static final double SOLVED_AIM_LIMIT = Math.toRadians(15.0D);
    /** Extra pose-only grace after both the direct point and assist lock expire. */
    private static final int POSE_HOLD_TICKS = 10;
    private static final double AIM_DIRECTION_CHANGE_COS = Math.cos(Math.toRadians(3.0D));
    private static final double AIM_DIRECTION_EPSILON = 1.0E-6D;

    private static final Map<LegRuntime, HandInfo> HAND_CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());
    private record HandMiss(long structureSignature, long tick) {}
    private static final Map<LegRuntime, HandMiss> NO_HAND =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Set<LegRuntime> ACTIVE_AIMED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    /** Borehead tool hands currently within pressing range of the crosshair. */
    private static final Set<LegRuntime> TOOL_ENGAGED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final Map<LegRuntime, AimState> AIM_STATES =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static final class AimState {
        /** Persistent commanded joint angles; independent of stock swing overrides. */
        double[] angles;
        long lastTargetTick = Long.MIN_VALUE;
        long poseTick = Long.MIN_VALUE;
        /** Best reachable angles for a dead-zone direction. Never authorizes a shot. */
        double[] limitedAngles;
        double deadX;
        double deadY;
        double deadZ;
        double deadRange;
        double deadMuzzle;
        /** Latched engagement for tool-hand reach hysteresis. */
        boolean toolEngaged;
    }

    private WalkerArmAim() {
    }

    /**
     * Core-local hand pose: position and normalized aim direction.
     */
    public record HandPose(Vec3 position, Vec3 direction) {
    }

    private record HandInfo(BlockPos plotPos, double[] restCenter, Direction facing, Direction outward) {
        double[] aimRest(double muzzle) {
            if (muzzle == 0.0D) return restCenter;
            // The barrel rides on the hand. Rotate its full offset with the terminal segment.
            Vec3 tip = WalkerWeaponRules.heldWeaponMuzzle(
                    new Vec3(restCenter[0], restCenter[1], restCenter[2]),
                    Vec3.atLowerCornerOf(facing.getNormal()), Vec3.atLowerCornerOf(outward.getNormal()), muzzle);
            return new double[]{tip.x, tip.y, tip.z};
        }
    }

    /**
     * Called from WalkerBrain.swingArms after stock arm animation for the tick.
     */
    public static void apply(WalkerCoreBlockEntity be, Pose3dc pose, BlockPos core, Direction facing, long time) {
        if (be == null || be.getLevel() == null || be.parkFrozen || pose == null || core == null) {
            clearAimTracking(be);
            return;
        }
        if (!(be instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            clearAimTracking(be);
            return;
        }
        CombatWalkerState state = access.getCombatWalkerState();
        if (state == null || state.isDestroyed() || state.isOverheated()) {
            clearAimTracking(be);
            return;
        }
        Vec3 directWorld = access.getAimTarget(time);
        AssistAimState assistState = access.isAssistAimEnabled()
                ? access.getAssistAimState(time) : null;
        if (directWorld == null && assistState == null && !access.isFireControlArmed()) {
            clearAimTracking(be);
            return;
        }
        Vec3 fwdPlot = Vec3.atLowerCornerOf(facing.getNormal());
        // Note: swingArms receives only walking legs; arms live in be.legs.
        for (LegRuntime leg : be.legs) {
            if (leg == null) {
                continue;
            }
            ACTIVE_AIMED.remove(leg);
            TOOL_ENGAGED.remove(leg);
            if (!leg.arm || leg.heldElsewhere()) {
                continue;
            }
            BuiltLeg built = leg.built;
            if (built == null || built.angles.length == 0 || built.angles.length != built.joints.size()) {
                continue;
            }
            HandInfo info = handInfo(be, leg);
            if (info == null) {
                continue;
            }
            if (leg.armBase == null) {
                findArmJoints(leg, fwdPlot);
            }
            if (leg.armChain == null && leg.armBase != null) {
                leg.armChain = JointChain.forArm(built.chain, leg.armBase, leg.shoulder,
                        leg.armForwardSign, leg.elbow, leg.elbowForwardSign);
            }
            if (leg.armBase == null || leg.armBase.length != built.angles.length) {
                continue;
            }
            AimState aim = AIM_STATES.computeIfAbsent(leg, key -> new AimState());
            // A borehead mining hand only takes over the arm when its cutter
            // fronts can actually press against the crosshair target (or a
            // neighbouring block). Otherwise it lets the stock hanging/swing
            // motion run instead of stretching straight toward a distant point.
            boolean toolHand = WalkerMiningRules.isBorehead(be.getLevel().getBlockState(info.plotPos));
            Vec3 targetWorld = toolHand ? directWorld : assistWorldForHand(access, info.plotPos, assistState);
            if (targetWorld == null) {
                targetWorld = directWorld;
            }
            if (targetWorld == null) {
                if (!toolHand && aim.lastTargetTick != Long.MIN_VALUE && time >= aim.lastTargetTick
                        && time - aim.lastTargetTick <= POSE_HOLD_TICKS) {
                    holdPose(built, aim, time);
                } else {
                    AIM_STATES.remove(leg);
                }
                continue;
            }
            Vec3 targetLocalVec = pose.transformPositionInverse(targetWorld)
                    .subtract(Vec3.atLowerCornerOf(core));
            if (!finite(targetLocalVec)) {
                if (!toolHand) {
                    holdPose(built, aim, time);
                }
                continue;
            }
            double[] target = {targetLocalVec.x, targetLocalVec.y, targetLocalVec.z};
            double targetLen = targetLocalVec.length();
            double dirX = targetLen > AIM_DIRECTION_EPSILON ? targetLocalVec.x / targetLen : 0.0D;
            double dirY = targetLen > AIM_DIRECTION_EPSILON ? targetLocalVec.y / targetLen : 0.0D;
            double dirZ = targetLen > AIM_DIRECTION_EPSILON ? targetLocalVec.z / targetLen : 0.0D;
            boolean hasDir = targetLen > AIM_DIRECTION_EPSILON;
            if (toolHand) {
                aim.limitedAngles = null;
                aim.lastTargetTick = Long.MIN_VALUE;
                List<double[]> toolPoints = toolRestPoints(be, leg);
                if (!toolPoints.isEmpty()) {
                    // Solve first, then decide from the solved cutter-front
                    // positions whether the target is genuinely reachable.
                    double[] solved = solveTool(built, leg, toolPoints, target, leg.armBase, aim.angles);
                    boolean engaged = false;
                    if (solved != null && allFinite(solved)) {
                        double nearestSq = toolNearestDistanceSq(built, toolPoints, solved, target);
                        engaged = WalkerMiningRules.toolReach(nearestSq, aim.toolEngaged);
                    }
                    if (!engaged) {
                        // Out of reach: give the arm back to Let it Walk's normal
                        // hanging and swinging motion.
                        aim.toolEngaged = false;
                        aim.angles = null;
                        continue;
                    }
                    aim.toolEngaged = true;
                    approachPose(built, aim, solved, time);
                    ACTIVE_AIMED.add(leg);
                    TOOL_ENGAGED.add(leg);
                    continue;
                }
            }
            aim.lastTargetTick = time;
            double muzzle = muzzleOffset(be, info.plotPos);
            if (aim.limitedAngles != null) {
                // The same bearing can become reachable as the target closes or the weapon changes.
                if (!hasDir || aim.limitedAngles.length != built.angles.length || muzzle != aim.deadMuzzle
                        || Math.abs(targetLen - aim.deadRange) > Math.max(0.25D, aim.deadRange * 0.05D)
                        || aim.deadX * dirX + aim.deadY * dirY + aim.deadZ * dirZ < AIM_DIRECTION_CHANGE_COS) {
                    aim.limitedAngles = null;
                } else {
                    approachPose(built, aim, aim.limitedAngles, time);
                    continue;
                }
            }
            double[] facingRest = {info.facing.getStepX(), info.facing.getStepY(), info.facing.getStepZ()};
            double[] aimRest = info.aimRest(muzzle);
            AimSolution solution = solve(built, leg, aimRest, facingRest, target, leg.armBase, aim.angles);
            if (solution == null || !Double.isFinite(solution.error()) || !allFinite(solution.angles())) {
                // No usable angles. Keep the last command and retry on the next tick.
                holdPose(built, aim, time);
                continue;
            }
            approachPose(built, aim, solution.angles(), time);
            if (solution.error() > SOLVED_AIM_LIMIT) {
                aim.limitedAngles = hasDir ? solution.angles() : null;
                aim.deadX = dirX;
                aim.deadY = dirY;
                aim.deadZ = dirZ;
                aim.deadRange = targetLen;
                aim.deadMuzzle = muzzle;
                continue;
            }
            ACTIVE_AIMED.add(leg);
        }
    }

    private static void approachPose(BuiltLeg built, AimState aim, double[] solved, long time) {
        // Stock swingArms overwrites built.angles, so keep a separate command accumulator.
        if (aim.angles == null || aim.angles.length != solved.length) {
            aim.angles = built.angles.clone();
        }
        for (int i = 0; i < solved.length; i++) {
            aim.angles[i] += clamp(solved[i] - aim.angles[i], -MAX_STEP, MAX_STEP);
        }
        holdPose(built, aim, time);
    }

    private static void holdPose(BuiltLeg built, AimState aim, long time) {
        if (aim.angles == null || aim.angles.length != built.angles.length) {
            return;
        }
        System.arraycopy(aim.angles, 0, built.angles, 0, aim.angles.length);
        aim.poseTick = time;
        steady(built);
    }

    private static void steady(BuiltLeg built) {
        if (built.wobble != null) Arrays.fill(built.wobble, 0.0D);
        if (built.wobbleRate != null) Arrays.fill(built.wobbleRate, 0.0D);
        built.freedom = 0.0D;
    }

    /**
     * Removes cosmetic free-arm inertia from aimed arms so the hand stays on
     * target while physics substeps run. Called from LimbInertia.step RETURN.
     * A limited or briefly held pose also needs stabilization.
     */
    public static void steadyAimedArms(WalkerCoreBlockEntity be) {
        if (be == null || be.getLevel() == null || be.legs.isEmpty()) {
            return;
        }
        if (!(be instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            return;
        }
        CombatWalkerState state = access.getCombatWalkerState();
        if (state == null || state.isDestroyed()) {
            return;
        }
        long now = be.getLevel().getGameTime();
        for (LegRuntime leg : be.legs) {
            AimState aim = leg == null ? null : AIM_STATES.get(leg);
            if (aim != null && aim.poseTick == now && leg.built != null) {
                steady(leg.built);
            }
        }
    }

    /** Only a successful weapon-hand solve this tick can authorize assisted fire. */
    public static boolean hasFireSolution(@Nullable LegRuntime leg, long time) {
        AimState aim = leg == null ? null : AIM_STATES.get(leg);
        return aim != null && aim.poseTick == time && isActivelyAiming(leg) && !isToolEngaged(leg);
    }

    /**
     * @return true when the arm was successfully aimed during the latest tick
     */
    public static boolean isActivelyAiming(LegRuntime leg) {
        return leg != null && ACTIVE_AIMED.contains(leg);
    }

    /**
     * @return true when a borehead tool hand is currently within pressing range
     *         of the crosshair and the positional IK has taken over its arm
     */
    public static boolean isToolEngaged(LegRuntime leg) {
        return leg != null && TOOL_ENGAGED.contains(leg);
    }

    /**
     * @return plot position of the hand block in the arm's last segment, or null
     */
    @Nullable
    public static BlockPos handPlot(WalkerCoreBlockEntity core, LegRuntime leg) {
        HandInfo info = handInfo(core, leg);
        return info == null ? null : info.plotPos;
    }

    /**
     * Current hand pose in core-local rest-frame coordinates (same frame as
     * LegRuntime/JointChain rest points, before hull pose).
     */
    @Nullable
    public static HandPose currentHandPose(WalkerCoreBlockEntity core, LegRuntime leg) {
        if (core == null || leg == null || leg.built == null) {
            return null;
        }
        HandInfo info = handInfo(core, leg);
        if (info == null || leg.built.angles.length != leg.built.joints.size()) {
            return null;
        }
        BuiltLeg built = leg.built;
        int n = built.angles.length;
        double[][] pts = new double[n][3];
        double[][] axes = new double[n][3];
        double[] p = new double[3];
        double[] d = new double[3];
        double[] facing = {info.facing.getStepX(), info.facing.getStepY(), info.facing.getStepZ()};
        kinematics(built, built.angles, info.restCenter, facing, p, d, pts, axes);
        Vec3 dir = new Vec3(d[0], d[1], d[2]);
        if (dir.lengthSqr() < 1.0E-12D) {
            return null;
        }
        return new HandPose(new Vec3(p[0], p[1], p[2]), dir.normalize());
    }

    /**
     * Current fire-control lock origin in core-local rest-frame coordinates:
     * the hand centre when empty, or the held weapon's rendered muzzle when a
     * weapon is gripped. The muzzle includes both the weapon's forward offset
     * and its dorsal centreline offset used by the hand renderer, so tracers
     * and projectiles start exactly at the visible barrel tip.
     */
    @Nullable
    public static HandPose currentAimPose(WalkerCoreBlockEntity core, LegRuntime leg) {
        HandPose hand = currentHandPose(core, leg);
        if (hand == null) {
            return null;
        }
        BlockPos handPlot = handPlot(core, leg);
        double offset = handPlot == null ? 0.0D : muzzleOffset(core, handPlot);
        if (offset == 0.0D) {
            return hand;
        }
        Vec3 rotatedOutward = currentRotatedOutward(core, leg);
        Vec3 muzzle = rotatedOutward == null
                ? hand.position().add(hand.direction().scale(offset))
                : WalkerWeaponRules.heldWeaponMuzzle(hand.position(), hand.direction(), rotatedOutward, offset);
        return new HandPose(muzzle, hand.direction());
    }

    /**
     * Transforms a point that rests on the arm's last segment (in the walker's
     * plot coordinates, e.g. a mounted cutter wheel's front centre) by the
     * arm's current joint angles. The result is in the same core-local frame
     * as {@link #currentHandPose}.
     */
    @Nullable
    public static Vec3 currentPlotPoint(WalkerCoreBlockEntity core, LegRuntime leg, Vec3 restPoint) {
        if (core == null || leg == null || leg.built == null || restPoint == null) {
            return null;
        }
        BuiltLeg built = leg.built;
        if (built.angles.length == 0 || built.angles.length != built.joints.size()) {
            return null;
        }
        int n = built.angles.length;
        double[][] pts = new double[n][3];
        double[][] axes = new double[n][3];
        double[] p = new double[3];
        double[] d = new double[3];
        kinematics(built, built.angles,
                new double[]{restPoint.x, restPoint.y, restPoint.z},
                new double[]{1.0D, 0.0D, 0.0D}, p, d, pts, axes);
        Vec3 result = new Vec3(p[0], p[1], p[2]);
        return finite(result) ? result : null;
    }

    /**
     * The hand block's rest-frame OUTWARD direction rotated by the same joint
     * angles as the hand aim axis. Used to reproduce the renderer's dorsal
     * offset for the gripped weapon.
     */
    @Nullable
    private static Vec3 currentRotatedOutward(WalkerCoreBlockEntity core, LegRuntime leg) {
        if (core == null || leg == null || leg.built == null) {
            return null;
        }
        HandInfo info = handInfo(core, leg);
        if (info == null || leg.built.angles.length != leg.built.joints.size()) {
            return null;
        }
        BuiltLeg built = leg.built;
        int n = built.angles.length;
        double[][] pts = new double[n][3];
        double[][] axes = new double[n][3];
        double[] p = new double[3];
        double[] d = new double[3];
        double[] outward = {info.outward.getStepX(), info.outward.getStepY(), info.outward.getStepZ()};
        kinematics(built, built.angles, info.restCenter, outward, p, d, pts, axes);
        Vec3 vec = new Vec3(d[0], d[1], d[2]);
        return vec.lengthSqr() < 1.0E-12D ? null : vec.normalize();
    }

    private static double muzzleOffset(WalkerCoreBlockEntity core, BlockPos handPlot) {
        if (core instanceof CombatWalkerAccess access) {
            if (core.getLevel() != null
                    && !(core.getLevel().getBlockState(handPlot).getBlock() instanceof WalkerHandBlock)) {
                // A borehead/tool hand is not a fist gripping a firearm.
                return 0.0D;
            }
            WalkerWeaponState weapons = access.getWeaponState();
            if (weapons != null) {
                return WalkerWeaponRules.muzzleOffset(weapons.weapon(handPlot));
            }
        }
        return 0.0D;
    }

    @Nullable
    private static Vec3 assistWorldForHand(CombatWalkerAccess access, BlockPos handPlot,
                                            @Nullable AssistAimState assist) {
        if (assist == null) {
            return null;
        }
        double projectileSpeed = 0.0D;
        WalkerWeaponState weapons = access.getWeaponState();
        if (weapons != null) {
            net.minecraft.world.item.ItemStack stack = weapons.weapon(handPlot);
            if (!stack.isEmpty() && stack.getItem() instanceof WalkerFirearm firearm) {
                projectileSpeed = firearm.projectileSpeed(stack);
            }
        }
        return assist.aimPointFor(projectileSpeed);
    }

    record AimSolution(double[] angles, double error) {}

    @Nullable
    static AimSolution solve(BuiltLeg built, LegRuntime leg, double[] aimRest, double[] facingRest,
                             double[] target, double[] base, @Nullable double[] initialAngles) {
        int n = built.joints.size();
        if (n == 0 || aimRest.length < 3 || facingRest.length < 3) {
            return null;
        }
        double[] lo = new double[n];
        double[] hi = new double[n];
        double[] pref = new double[n];
        for (int i = 0; i < n; i++) {
            double b = i < base.length ? base[i] : 0.0D;
            lo[i] = b - ARM_LIMIT;
            hi[i] = b + ARM_LIMIT;
            pref[i] = b;
        }
        int elbow = leg.elbow;
        if (elbow >= 0 && elbow < n) {
            double s = leg.elbowForwardSign >= 0.0D ? 1.0D : -1.0D;
            if (s > 0.0D) {
                lo[elbow] = base[elbow] - ELBOW_NEAR_REST;
                hi[elbow] = base[elbow] + ELBOW_LIMIT;
            } else {
                lo[elbow] = base[elbow] - ELBOW_LIMIT;
                hi[elbow] = base[elbow] + ELBOW_NEAR_REST;
            }
            pref[elbow] = base[elbow] + s * 0.5D;
        }
        int shoulder = leg.shoulder;
        if (shoulder >= 0 && shoulder < n && leg.armForwardSign != 0.0D) {
            pref[shoulder] = base[shoulder] + Math.signum(leg.armForwardSign) * 0.4D;
        }

        double[] seed = initialAngles != null && initialAngles.length == n ? initialAngles : built.angles;
        double[] best = new double[n];
        double bestError = refine(built, aimRest, facingRest, target, seed, lo, hi, pref, best, Double.POSITIVE_INFINITY);
        if (bestError > SOLVED_AIM_LIMIT && n > 1) {
            // A straight arm can hide a swivel's effect until a downstream hinge bends.
            // Try both sides of that singularity before latching a dead zone.
            double[][] axes = new double[n][];
            built.chain.forward(base, axes);
            for (int i = 0; i < n - 1; i++) {
                double[] a = axes[i], b = axes[i + 1];
                if (Math.abs(a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) > 0.999D) continue;
                double[] trial = pref.clone();
                for (int sign = -1; sign <= 1; sign += 2) {
                    trial[i] = base[i] + sign * Math.toRadians(60);
                    bestError = refine(built, aimRest, facingRest, target, trial, lo, hi, pref, best, bestError);
                }
                break;
            }
        }
        return Double.isFinite(bestError) ? new AimSolution(best, bestError) : null;
    }

    private static double refine(BuiltLeg built, double[] aimRest, double[] facingRest, double[] target,
                                 double[] seed, double[] lo, double[] hi, double[] pref,
                                 double[] best, double bestError) {
        int n = seed.length;
        double[] angles = new double[n];
        double[][] pts = new double[n][3];
        double[][] axes = new double[n][3];
        double[] p = new double[3];
        double[] d = new double[3];
        double[] u = new double[3];
        double[] rotation = new double[3];
        double[] m = new double[9];
        double[] y = new double[3];
        double[] z = new double[n];
        double[] jz = new double[3];
        double[] yz = new double[3];

        for (int i = 0; i < n; i++) angles[i] = clamp(seed[i], lo[i], hi[i]);
        for (int it = 0; it <= ITERATIONS; it++) {
            kinematics(built, angles, aimRest, facingRest, p, d, pts, axes);
            double dx = target[0] - p[0];
            double dy = target[1] - p[1];
            double dz = target[2] - p[2];
            double targetLen = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (targetLen < 1.0E-6D) {
                System.arraycopy(angles, 0, best, 0, n);
                return 0.0D;
            }
            u[0] = dx / targetLen;
            u[1] = dy / targetLen;
            u[2] = dz / targetLen;

            double dot = clamp(d[0] * u[0] + d[1] * u[1] + d[2] * u[2], -1.0D, 1.0D);
            double cx = d[1] * u[2] - d[2] * u[1];
            double cy = d[2] * u[0] - d[0] * u[2];
            double cz = d[0] * u[1] - d[1] * u[0];
            double sin = Math.sqrt(cx * cx + cy * cy + cz * cz);
            double angle = Math.atan2(sin, dot);
            if (angle < bestError) {
                bestError = angle;
                System.arraycopy(angles, 0, best, 0, n);
            }
            if (angle < ANGLE_EPSILON || it == ITERATIONS) {
                break;
            }
            if (sin > 1.0E-5D) {
                double scale = angle / sin;
                rotation[0] = cx * scale;
                rotation[1] = cy * scale;
                rotation[2] = cz * scale;
            } else if (dot < 0.0D) {
                // Anti-parallel: rotate half a turn around a joint axis perpendicular to d.
                double[] bestAxis = null;
                double bestPerp = 0.0D;
                for (int i = 0; i < n; i++) {
                    double da = axes[i][0] * d[0] + axes[i][1] * d[1] + axes[i][2] * d[2];
                    double perp = Math.max(0.0D, 1.0D - da * da);
                    if (perp > bestPerp) {
                        bestPerp = perp;
                        bestAxis = axes[i];
                    }
                }
                if (bestAxis == null || bestPerp < 1.0E-6D) {
                    break;
                }
                double da = bestAxis[0] * d[0] + bestAxis[1] * d[1] + bestAxis[2] * d[2];
                double ax = bestAxis[0] - d[0] * da;
                double ay = bestAxis[1] - d[1] * da;
                double az = bestAxis[2] - d[2] * da;
                double al = Math.sqrt(ax * ax + ay * ay + az * az);
                if (al < 1.0E-6D) {
                    break;
                }
                double k = Math.PI / al;
                rotation[0] = ax * k;
                rotation[1] = ay * k;
                rotation[2] = az * k;
            } else {
                break;
            }

            // A joint can move the muzzle sideways without turning the barrel.
            // Replace the raw axes with relative pointing velocities for both
            // the aim step and the posture projection. FK rebuilds them next pass.
            for (int i = 0; i < n; i++) {
                pointingColumn(axes[i], pts[i], p, d, u, targetLen);
            }
            double m00 = DAMPING2;
            double m01 = 0.0D;
            double m02 = 0.0D;
            double m11 = DAMPING2;
            double m12 = 0.0D;
            double m22 = DAMPING2;
            for (int i = 0; i < n; i++) {
                double a0 = axes[i][0];
                double a1 = axes[i][1];
                double a2 = axes[i][2];
                m00 += a0 * a0;
                m01 += a0 * a1;
                m02 += a0 * a2;
                m11 += a1 * a1;
                m12 += a1 * a2;
                m22 += a2 * a2;
            }
            m[0] = m00;
            m[1] = m01;
            m[2] = m02;
            m[3] = m01;
            m[4] = m11;
            m[5] = m12;
            m[6] = m02;
            m[7] = m12;
            m[8] = m22;
            if (!solve3(m, rotation, y)) {
                break;
            }

            double jz0 = 0.0D;
            double jz1 = 0.0D;
            double jz2 = 0.0D;
            for (int i = 0; i < n; i++) {
                z[i] = POSTURE_GAIN * (pref[i] - angles[i]);
                jz0 += axes[i][0] * z[i];
                jz1 += axes[i][1] * z[i];
                jz2 += axes[i][2] * z[i];
            }
            jz[0] = jz0;
            jz[1] = jz1;
            jz[2] = jz2;
            boolean hasNull = solve3(m, jz, yz);

            for (int i = 0; i < n; i++) {
                double delta = axes[i][0] * y[0] + axes[i][1] * y[1] + axes[i][2] * y[2];
                if (hasNull) {
                    double projected = axes[i][0] * yz[0] + axes[i][1] * yz[1] + axes[i][2] * yz[2];
                    delta += z[i] - projected;
                }
                delta = clamp(delta, -ITERATION_DELTA_LIMIT, ITERATION_DELTA_LIMIT);
                angles[i] = clamp(angles[i] + delta, lo[i], hi[i]);
            }
        }
        return bestError;
    }

    /**
     * A unit joint rotation moves the muzzle by v = axis × (muzzle - pivot).
     * Ignore roll about the bore d and subtract the resulting line-of-sight
     * rotation -u × v / distance. This also works for mirrored joint axes.
     */
    private static void pointingColumn(double[] axis, double[] pivot, double[] muzzle,
                                       double[] d, double[] u, double distance) {
        double rx = muzzle[0] - pivot[0];
        double ry = muzzle[1] - pivot[1];
        double rz = muzzle[2] - pivot[2];
        double vx = axis[1] * rz - axis[2] * ry;
        double vy = axis[2] * rx - axis[0] * rz;
        double vz = axis[0] * ry - axis[1] * rx;
        double roll = axis[0] * d[0] + axis[1] * d[1] + axis[2] * d[2];
        axis[0] += (u[1] * vz - u[2] * vy) / distance - d[0] * roll;
        axis[1] += (u[2] * vx - u[0] * vz) / distance - d[1] * roll;
        axis[2] += (u[0] * vy - u[1] * vx) / distance - d[2] * roll;
    }

    /**
     * Rest-frame front centres of the cutter wheels mounted in the arm's last
     * segment, expressed in the same chain coordinates as {@code handRest}
     * (restFoot + plot offset from footPlot). Offroad defines a wheel's cutting
     * centre as block centre + FACING normal * 1.0.
     */
    private static List<double[]> toolRestPoints(WalkerCoreBlockEntity core, LegRuntime leg) {
        if (core == null || leg == null || leg.built == null || core.getLevel() == null) {
            return List.of();
        }
        BuiltLeg built = leg.built;
        if (built.segments.isEmpty() || built.footPlot == null || built.restFoot == null
                || built.restFoot.length < 3) {
            return List.of();
        }
        SubLevelContainer container = SubLevelContainer.getContainer(core.getLevel());
        if (container == null) {
            return List.of();
        }
        SubLevel segment = container.getSubLevel(built.segments.get(built.segments.size() - 1));
        if (segment == null || segment.isRemoved()) {
            return List.of();
        }
        BoundingBox3ic box = segment.getPlot().getBoundingBox();
        if (box == null) {
            return List.of();
        }
        List<double[]> points = new ArrayList<>();
        for (int x = box.minX(); x <= box.maxX() && points.size() < 8; x++) {
            for (int y = box.minY(); y <= box.maxY() && points.size() < 8; y++) {
                for (int z = box.minZ(); z <= box.maxZ() && points.size() < 8; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = core.getLevel().getBlockState(pos);
                    if (!WalkerMiningRules.isRockCutter(state)) {
                        continue;
                    }
                    Direction facing = state.getValue(BlockStateProperties.FACING);
                    Vec3 front = Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(facing.getNormal()));
                    Vec3 delta = front.subtract(built.footPlot);
                    points.add(new double[]{
                            built.restFoot[0] + delta.x,
                            built.restFoot[1] + delta.y,
                            built.restFoot[2] + delta.z});
                }
            }
        }
        return points;
    }

    /**
     * Positional IK for a borehead mining hand: moves the actual cutter front
     * points (all wheels in the terminal segment, in their rigid layout) toward
     * the crosshair target by cyclic coordinate descent on the arm's joint
     * angles. If the target is beyond reach the joints saturate at their limits,
     * leaving the wheels extended toward the target instead of hanging limp.
     */
    @Nullable
    private static double[] solveTool(BuiltLeg built, LegRuntime leg, List<double[]> toolPoints,
                                      double[] target, double[] base, double[] initialAngles) {
        int n = built.joints.size();
        if (n == 0 || toolPoints.isEmpty() || base == null || target == null || target.length < 3) {
            return null;
        }
        double[] lo = new double[n];
        double[] hi = new double[n];
        for (int i = 0; i < n; i++) {
            double b = i < base.length ? base[i] : 0.0D;
            lo[i] = b - ARM_LIMIT;
            hi[i] = b + ARM_LIMIT;
        }
        int elbow = leg.elbow;
        if (elbow >= 0 && elbow < n) {
            double s = leg.elbowForwardSign >= 0.0D ? 1.0D : -1.0D;
            if (s > 0.0D) {
                lo[elbow] = base[elbow] - ELBOW_NEAR_REST;
                hi[elbow] = base[elbow] + ELBOW_LIMIT;
            } else {
                lo[elbow] = base[elbow] - ELBOW_LIMIT;
                hi[elbow] = base[elbow] + ELBOW_NEAR_REST;
            }
        }
        double[] seed = initialAngles != null && initialAngles.length == n ? initialAngles : built.angles;
        double[] angles = new double[n];
        for (int i = 0; i < n; i++) {
            angles[i] = clamp(seed[i], lo[i], hi[i]);
        }
        double[][] pts = new double[n][3];
        double[][] axes = new double[n][3];
        double[] p = new double[3];
        double[] d = new double[3];
        double[] q = new double[3];
        double[] unit = {1.0D, 0.0D, 0.0D};
        for (int iteration = 0; iteration < 24; iteration++) {
            double maxErrorSq = 0.0D;
            for (int j = 0; j < n; j++) {
                double numerator = 0.0D;
                double denominator = 0.0D;
                for (double[] rest : toolPoints) {
                    kinematics(built, angles, rest, unit, q, d, pts, axes);
                    double rx = q[0] - pts[j][0];
                    double ry = q[1] - pts[j][1];
                    double rz = q[2] - pts[j][2];
                    double ex = target[0] - q[0];
                    double ey = target[1] - q[1];
                    double ez = target[2] - q[2];
                    maxErrorSq = Math.max(maxErrorSq, ex * ex + ey * ey + ez * ez);
                    double ax = axes[j][0];
                    double ay = axes[j][1];
                    double az = axes[j][2];
                    // a · (r × e): gradient toward the target around joint j.
                    numerator += ax * (ry * ez - rz * ey)
                            + ay * (rz * ex - rx * ez)
                            + az * (rx * ey - ry * ex);
                    double rda = rx * ax + ry * ay + rz * az;
                    double px = rx - ax * rda;
                    double py = ry - ay * rda;
                    double pz = rz - az * rda;
                    denominator += px * px + py * py + pz * pz;
                }
                if (denominator > 1.0E-8D) {
                    double delta = clamp(numerator / denominator, -ITERATION_DELTA_LIMIT, ITERATION_DELTA_LIMIT);
                    angles[j] = clamp(angles[j] + delta, lo[j], hi[j]);
                }
            }
            if (maxErrorSq < 1.0E-4D) {
                break;
            }
        }
        return angles;
    }

    /** Squared distance from the closest solved cutter front to the target. */
    private static double toolNearestDistanceSq(BuiltLeg built, List<double[]> toolPoints,
                                                double[] angles, double[] target) {
        int n = angles.length;
        double[][] pts = new double[n][3];
        double[][] axes = new double[n][3];
        double[] p = new double[3];
        double[] d = new double[3];
        double[] q = new double[3];
        double[] unit = {1.0D, 0.0D, 0.0D};
        double best = Double.MAX_VALUE;
        for (double[] rest : toolPoints) {
            kinematics(built, angles, rest, unit, q, d, pts, axes);
            double dx = target[0] - q[0];
            double dy = target[1] - q[1];
            double dz = target[2] - q[2];
            best = Math.min(best, dx * dx + dy * dy + dz * dz);
        }
        return best;
    }

    private static void kinematics(BuiltLeg built, double[] angles, double[] handRest, double[] facingRest,
                                   double[] p, double[] d, double[][] pts, double[][] axes) {
        int n = angles.length;
        for (int i = 0; i < n; i++) {
            double[] rp = built.restPivots[i];
            pts[i][0] = rp[0];
            pts[i][1] = rp[1];
            pts[i][2] = rp[2];
            double[] ra = built.restAxes[i];
            double len = Math.sqrt(ra[0] * ra[0] + ra[1] * ra[1] + ra[2] * ra[2]);
            double inv = len > 1.0E-12D ? 1.0D / len : 1.0D;
            axes[i][0] = ra[0] * inv;
            axes[i][1] = ra[1] * inv;
            axes[i][2] = ra[2] * inv;
        }
        p[0] = handRest[0];
        p[1] = handRest[1];
        p[2] = handRest[2];
        double fLen = Math.sqrt(facingRest[0] * facingRest[0] + facingRest[1] * facingRest[1]
                + facingRest[2] * facingRest[2]);
        double fInv = fLen > 1.0E-12D ? 1.0D / fLen : 1.0D;
        d[0] = facingRest[0] * fInv;
        d[1] = facingRest[1] * fInv;
        d[2] = facingRest[2] * fInv;

        for (int i = 0; i < n; i++) {
            double a = angles[i];
            if (a == 0.0D) {
                continue;
            }
            double c = Math.cos(a);
            double s = Math.sin(a);
            rotateAbout(p, pts[i], axes[i], c, s);
            rotateVec(d, axes[i], c, s);
            for (int j = i + 1; j < n; j++) {
                rotateAbout(pts[j], pts[i], axes[i], c, s);
                rotateVec(axes[j], axes[i], c, s);
            }
        }
    }

    private static void rotateAbout(double[] point, double[] pivot, double[] axis, double c, double s) {
        double vx = point[0] - pivot[0];
        double vy = point[1] - pivot[1];
        double vz = point[2] - pivot[2];
        double kx = axis[0];
        double ky = axis[1];
        double kz = axis[2];
        double cx = ky * vz - kz * vy;
        double cy = kz * vx - kx * vz;
        double cz = kx * vy - ky * vx;
        double kdv = kx * vx + ky * vy + kz * vz;
        point[0] = pivot[0] + vx * c + cx * s + kx * kdv * (1.0D - c);
        point[1] = pivot[1] + vy * c + cy * s + ky * kdv * (1.0D - c);
        point[2] = pivot[2] + vz * c + cz * s + kz * kdv * (1.0D - c);
    }

    private static void rotateVec(double[] v, double[] axis, double c, double s) {
        double vx = v[0];
        double vy = v[1];
        double vz = v[2];
        double kx = axis[0];
        double ky = axis[1];
        double kz = axis[2];
        double cx = ky * vz - kz * vy;
        double cy = kz * vx - kx * vz;
        double cz = kx * vy - ky * vx;
        double kdv = kx * vx + ky * vy + kz * vz;
        v[0] = vx * c + cx * s + kx * kdv * (1.0D - c);
        v[1] = vy * c + cy * s + ky * kdv * (1.0D - c);
        v[2] = vz * c + cz * s + kz * kdv * (1.0D - c);
    }

    private static boolean solve3(double[] m, double[] b, double[] out) {
        double a = m[0];
        double bb = m[1];
        double c = m[2];
        double d = m[3];
        double e = m[4];
        double f = m[5];
        double g = m[6];
        double h = m[7];
        double i = m[8];
        double det = a * (e * i - f * h) - bb * (d * i - f * g) + c * (d * h - e * g);
        if (Math.abs(det) < 1.0E-12D) {
            return false;
        }
        out[0] = ((e * i - f * h) * b[0] + (c * h - bb * i) * b[1] + (bb * f - c * e) * b[2]) / det;
        out[1] = ((f * g - d * i) * b[0] + (a * i - c * g) * b[1] + (c * d - a * f) * b[2]) / det;
        out[2] = ((d * h - e * g) * b[0] + (bb * g - a * h) * b[1] + (a * e - bb * d) * b[2]) / det;
        return true;
    }

    @Nullable
    private static HandInfo handInfo(WalkerCoreBlockEntity core, LegRuntime leg) {
        if (core == null || leg == null || leg.built == null || !leg.arm || core.getLevel() == null) {
            return null;
        }
        if (leg.built.segments.isEmpty() || leg.built.joints.isEmpty()
                || leg.built.angles.length != leg.built.joints.size()) {
            return null;
        }
        HandInfo cached = HAND_CACHE.get(leg);
        if (cached != null) {
            BlockState state = core.getLevel().getBlockState(cached.plotPos);
            if (state.getBlock() instanceof WalkerHandBlock) {
                Direction facing = state.getValue(WalkerHandBlock.FACING);
                Direction outward = state.getValue(WalkerHandBlock.OUTWARD);
                return facing == cached.facing && outward == cached.outward
                        ? cached
                        : new HandInfo(cached.plotPos, cached.restCenter, facing, outward);
            }
            if (WalkerMiningRules.isBorehead(state)) {
                Direction facing = state.getValue(BlockStateProperties.FACING);
                return new HandInfo(cached.plotPos, cached.restCenter, facing, cached.outward);
            }
            HAND_CACHE.remove(leg);
        }
        // The first discovery pass can run before Sable has restored the
        // terminal segment. A miss is only valid briefly on an unchanged rig.
        long now = core.getLevel().getGameTime();
        HandMiss miss = NO_HAND.get(leg);
        if (miss != null && miss.structureSignature() == core.structureSignature
                && now >= miss.tick() && now - miss.tick() < 20L) {
            return null;
        }
        BlockPos found = findHandPlot(core.getLevel(), leg);
        if (found == null) {
            NO_HAND.put(leg, new HandMiss(core.structureSignature, now));
            return null;
        }
        NO_HAND.remove(leg);
        BlockState state = core.getLevel().getBlockState(found);
        Direction facing;
        Direction outward;
        if (state.getBlock() instanceof WalkerHandBlock) {
            facing = state.getValue(WalkerHandBlock.FACING);
            outward = state.getValue(WalkerHandBlock.OUTWARD);
        } else if (WalkerMiningRules.isBorehead(state)) {
            facing = state.getValue(BlockStateProperties.FACING);
            Direction coreFacing = core.facing();
            outward = coreFacing != null && coreFacing.getAxis().isHorizontal()
                    ? coreFacing.getClockWise() : Direction.NORTH;
        } else {
            return null;
        }
        Vec3 footPlot = leg.built.footPlot;
        double[] restFoot = leg.built.restFoot;
        double[] restCenter = {
                restFoot[0] + (found.getX() + 0.5D) - footPlot.x,
                restFoot[1] + (found.getY() + 0.5D) - footPlot.y,
                restFoot[2] + (found.getZ() + 0.5D) - footPlot.z
        };
        HandInfo info = new HandInfo(found.immutable(), restCenter, facing, outward);
        HAND_CACHE.put(leg, info);
        return info;
    }

    @Nullable
    private static BlockPos findHandPlot(net.minecraft.world.level.Level level, LegRuntime leg) {
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return null;
        }
        UUID lastId = leg.built.segments.get(leg.built.segments.size() - 1);
        SubLevel sub = container.getSubLevel(lastId);
        if (sub == null || sub.isRemoved()) {
            return null;
        }
        BoundingBox3ic box = sub.getPlot().getBoundingBox();
        if (box == null) {
            return null;
        }
        BlockPos borehead = null;
        BlockPos fallback = null;
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int y = box.minY(); y <= box.maxY(); y++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = level.getBlockState(pos);
                    if (WalkerMiningRules.isBorehead(state)) {
                        borehead = pos;
                    } else if (state.getBlock() instanceof WalkerHandBlock && fallback == null) {
                        fallback = pos;
                    }
                }
            }
        }
        return borehead != null ? borehead : fallback;
    }

    /**
     * Matches Let it Walk's package-private WalkerBrain.findArmJoints: locates
     * the arm's pitching shoulder and elbow joints and their forward signs.
     */
    private static void findArmJoints(LegRuntime arm, Vec3 fwdPlot) {
        BuiltLeg built = arm.built;
        double[] base = built.restOffsets.length == built.angles.length
                ? built.restOffsets.clone() : built.angles.clone();
        arm.armBase = base;
        int n = base.length;
        double[][] axes = new double[n][];
        double[][] pts = built.chain.forward(base, axes);
        double[] tip = pts[n];
        arm.shoulder = 0;
        arm.armForwardSign = 0.0D;
        arm.elbow = -1;
        for (int i = 0; i < n; i++) {
            Vec3 along = new Vec3(tip[0] - pts[i][0], tip[1] - pts[i][1], tip[2] - pts[i][2]);
            Vec3 turn = new Vec3(axes[i][0], axes[i][1], axes[i][2]).cross(along);
            if (turn.lengthSqr() < 0.25D) {
                continue;
            }
            double forward = turn.normalize().dot(fwdPlot);
            if (Math.abs(forward) < 0.3D) {
                continue;
            }
            if (arm.armForwardSign == 0.0D) {
                arm.shoulder = i;
                arm.armForwardSign = Math.signum(forward);
            } else if (Vector3d.distance(pts[i][0], pts[i][1], pts[i][2],
                    pts[arm.shoulder][0], pts[arm.shoulder][1], pts[arm.shoulder][2]) > 1.5D) {
                arm.elbow = i;
                arm.elbowForwardSign = Math.signum(forward);
                break;
            }
        }
    }

    private static boolean finite(Vec3 v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }

    private static boolean allFinite(double[] values) {
        for (double value : values) {
            if (!Double.isFinite(value)) {
                return false;
            }
        }
        return true;
    }

    private static void clearAimTracking(WalkerCoreBlockEntity be) {
        if (be == null) {
            return;
        }
        for (LegRuntime leg : be.legs) {
            if (leg == null) {
                continue;
            }
            ACTIVE_AIMED.remove(leg);
            TOOL_ENGAGED.remove(leg);
            AIM_STATES.remove(leg);
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
