package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.core.JointChain;
import dev.letitwalk.walker.BuiltLeg;
import dev.letitwalk.walker.LegRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Reach limits derived from a leg's actual revolute joint chain.
 *
 * <p>The stock {@code LegRuntime.maxHalfStride()} only uses the sum of link
 * lengths and a fixed fraction. This class asks the same inverse-kinematics
 * solver used to drive the physical leg whether a proposed foot position is
 * actually reachable with every joint inside its own limits and with radial
 * extension left as a reserve for tracking error.</p>
 *
 * <p>Measurements are made in the hull frame at the biped walking height the
 * stock gait already uses ({@code 0.88 * standHeight}). Results are cached by
 * immutable leg geometry and travel direction, never by per-tick pose.</p>
 */
public final class StructuralGait {
    /** Stock biped standing crouch: walking hip height is 0.88 * gait.standHeight. */
    public static final double WALK_HEIGHT_RATIO = 0.88;
    /** Maximum hip-to-foot distance as a fraction of fully extended chain reach. */
    public static final double EXTENSION_RESERVE = 0.92;
    private static final double SOLVE_TOLERANCE = 0.025;
    private static final int SOLVE_ITERATIONS = 24;
    private static final double SEARCH_STEP = 0.25;
    private static final double REFINE_EPSILON = 0.005;

    private static final Map<BuiltLeg, Map<String, Envelope>> CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private StructuralGait() {
    }

    /**
     * Structural reach envelope of one planar walking leg for the walker's
 * current hull-forward direction. The solver is the physical three-dimensional
 * chain, so additional hinges and swivel hips contribute through their actual
 * axes and limits rather than through a count-based bonus.
     *
     * @param forward maximum safe foot lead ahead of the neutral foot position
     * @param rear maximum safe distance behind the neutral foot position
     *                that a planted foot may travel (always positive)
     */
    public record Envelope(
            boolean valid,
            int joints,
            int hinges,
            int swivels,
            double chainLength,
            double standHeight,
            double operatingHeight,
            double neutralRadial,
            double extensionLimit,
            double forward,
            double rear,
            String reason) {
        private static Envelope unavailable(int joints, int hinges, int swivels, double chainLength,
                                            double standHeight, double operatingHeight, String reason) {
            return new Envelope(false, joints, hinges, swivels, chainLength, standHeight,
                    operatingHeight, Double.NaN, Double.NaN, 0.0, 0.0, reason);
        }
    }

    public static Envelope measure(WalkerCoreBlockEntity be, LegRuntime leg) {
        return measure(be, leg, EXTENSION_RESERVE);
    }

    /**
     * Diagnostic/general entry point. Production uses {@link #EXTENSION_RESERVE}.
     */
    public static Envelope measure(WalkerCoreBlockEntity be, LegRuntime leg, double reserve) {
        BuiltLeg built = leg.built;
        JointChain chain = built.chain;
        int joints = chain.size();
        int hinges = 0;
        int swivels = 0;
        for (BuiltLeg.Joint joint : built.joints) {
            if (joint.swivel) {
                swivels++;
            } else {
                hinges++;
            }
        }
        double stand = leg.gait().standHeight();
        double operatingHeight = stand * WALK_HEIGHT_RATIO;
        if (joints == 0 || stand <= 1.0E-6 || operatingHeight <= 1.0E-6) {
            return Envelope.unavailable(joints, hinges, swivels, chain.reach(), stand,
                    operatingHeight, "empty chain");
        }
        Vec3 fwd = Vec3.atLowerCornerOf(be.facing().getNormal());
        Vec3 flat = new Vec3(fwd.x, 0.0, fwd.z);
        if (flat.lengthSqr() < 1.0E-9) {
            return Envelope.unavailable(joints, hinges, swivels, chain.reach(), stand,
                    operatingHeight, "vertical travel not supported");
        }
        flat = flat.normalize();
        String key = String.format(java.util.Locale.ROOT, "%.3f,%.3f,%.3f", flat.x, flat.z, reserve);
        Map<String, Envelope> byDirection = CACHE.computeIfAbsent(built, ignored -> new LinkedHashMap<>());
        synchronized (byDirection) {
            Envelope cached = byDirection.get(key);
            if (cached != null) {
                return cached;
            }
        }
        Envelope result = compute(leg, chain, joints, hinges, swivels, stand, operatingHeight, flat, reserve);
        synchronized (byDirection) {
            byDirection.put(key, result);
        }
        return result;
    }

    private static Envelope compute(LegRuntime leg, JointChain chain, int joints, int hinges, int swivels,
                                    double stand, double operatingHeight, Vec3 flat, double reserve) {
        double chainLength = chain.reach();
        double extensionLimit = chainLength * reserve;
        // LegRuntime.neutralLocal maps the foot centre through the leg's base yaw.
        // Raising that midpoint by (stand - operatingHeight) places it at the
        // walking hip height while keeping the same fore/aft centre.
        Vec3 neutral = leg.neutralLocal(BlockPos.ZERO);
        Vec3 base = neutral.add(0.0, stand - operatingHeight, 0.0);
        Vec3 hip = leg.hipLocal(BlockPos.ZERO);
        double neutralRadial = base.distanceTo(hip);
        if (!radiallyReserved(base, hip, extensionLimit)) {
            return Envelope.unavailable(joints, hinges, swivels, chainLength, stand,
                    operatingHeight, "neutral pose exceeds extension reserve");
        }
        if (!reachable(chain, base, hip, extensionLimit)) {
            return Envelope.unavailable(joints, hinges, swivels, chainLength, stand,
                    operatingHeight, "neutral pose outside joint limits");
        }
        double forward = search(chain, base, flat, 1.0, hip, extensionLimit);
        double rear = search(chain, base, flat, -1.0, hip, extensionLimit);
        if (forward <= 0.0 && rear <= 0.0) {
            return Envelope.unavailable(joints, hinges, swivels, chainLength, stand,
                    operatingHeight, "no reachable travel range");
        }
        return new Envelope(true, joints, hinges, swivels, chainLength, stand, operatingHeight,
                neutralRadial, extensionLimit, forward, rear, "ok");
    }

    private static double search(JointChain chain, Vec3 base, Vec3 flat, double sign,
                                 Vec3 hip, double extensionLimit) {
        double lastGood = 0.0;
        double firstBad = -1.0;
        for (double distance = SEARCH_STEP; distance <= chain.reach() + SEARCH_STEP; distance += SEARCH_STEP) {
            Vec3 target = base.add(flat.scale(sign * distance));
            if (radiallyReserved(target, hip, extensionLimit) && reachable(chain, target, hip, extensionLimit)) {
                lastGood = distance;
            } else {
                firstBad = distance;
                break;
            }
        }
        if (firstBad < 0.0) {
            return lastGood;
        }
        double good = lastGood;
        double bad = firstBad;
        while (bad - good > REFINE_EPSILON) {
            double mid = 0.5 * (good + bad);
            Vec3 target = base.add(flat.scale(sign * mid));
            if (radiallyReserved(target, hip, extensionLimit) && reachable(chain, target, hip, extensionLimit)) {
                good = mid;
            } else {
                bad = mid;
            }
        }
        return good;
    }

    private static boolean radiallyReserved(Vec3 target, Vec3 hip, double extensionLimit) {
        return target.distanceTo(hip) <= extensionLimit + 1.0E-7;
    }

    private static boolean reachable(JointChain chain, Vec3 target, Vec3 hip, double extensionLimit) {
        if (!radiallyReserved(target, hip, extensionLimit)) {
            return false;
        }
        // JointChain's IK works in the same core-local coordinates as BuiltLeg.
        double[] goal = chain.preferred();
        double[] xyz = new double[]{target.x, target.y, target.z};
        double error = chain.solveRobust(xyz, goal, SOLVE_ITERATIONS, SOLVE_TOLERANCE);
        return Double.isFinite(error) && error <= SOLVE_TOLERANCE;
    }
}
