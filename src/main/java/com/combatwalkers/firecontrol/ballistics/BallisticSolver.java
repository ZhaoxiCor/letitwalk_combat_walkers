package com.combatwalkers.firecontrol.ballistics;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * Neutral autocannon ballistic solver with three degradation levels (§14.7).
 *
 * <p>The muzzle speed is always taken live from the cannon material. The
 * per-round gravity and drag are only available from a calibrated profile
 * (CBC keeps them data-driven and behind protected projectile accessors), so
 * this class refuses to guess them:</p>
 * <ul>
 *     <li>{@link Mode#FULL}: a verified profile for the round exists; the aim
 *     point carries lead and drop compensation and any range inside the
 *     cannon envelope may fire.</li>
 *     <li>{@link Mode#LEAD_ONLY}: a verified profile only up to a calibrated
 *     close-range flight time; first-order lead without drop compensation,
 *     allowed to fire only while the flight time stays within that bound.</li>
 *     <li>{@link Mode#CENTER_ONLY}: tracking the target centre without
 *     prediction or drop compensation; never fires.</li>
 *     <li>{@link Mode#UNRESOLVED}: no trustworthy profile; tracking only,
 *     never fires.</li>
 * </ul>
 *
 * <p>Iteration is bounded to {@value #MAX_ITERATIONS} rounds per fixed point.
 * A request carries its prediction horizon in ticks; callers with real cannon
 * material data pass the projectile lifetime, while the legacy six-argument
 * request keeps a conservative {@value #DEFAULT_PREDICTION_TICKS}-tick horizon.
 * A FULL solution whose flight time reaches that horizon before covering the
 * range, or whose fixed point does not settle, remains useful for tracking but
 * is marked not converged and {@link Solution#allowsFire()} is false. The
 * profile registry is populated only from calibration data; it is intentionally
 * empty until each round is calibrated against CBC's real projectile entity.</p>
 */
public final class BallisticSolver {
    public static final int MAX_ITERATIONS = 16;
    /** Horizon used by the legacy request constructor. */
    public static final int DEFAULT_PREDICTION_TICKS = 20;
    private static final double POSITION_TOLERANCE = 1.0E-3D;
    private static final double MIN_SPEED = 1.0E-6D;

    public enum Mode {
        FULL, LEAD_ONLY, CENTER_ONLY, UNRESOLVED
    }

    /**
     * Calibrated per-round profile.
     *
     * @param roundId        item id of the autocannon round
     * @param gravity        blocks per tick squared
     * @param dragPerTick    fraction of velocity lost per tick ({@code v *= 1 - drag})
     * @param maxLeadTicks   calibrated close-range flight-time bound for LEAD_ONLY;
     *                       non-positive disables LEAD_ONLY
     * @param fullModel      true when gravity and drag were calibrated to CBC's
     *                       real projectile and FULL (lead + drop) may be used;
     *                       false keeps a verified-speed profile at LEAD_ONLY
     * @param fingerprint    identifier of the CBC data-pack/config snapshot the
     *                       values were calibrated against; informational
     */
    public record Profile(ResourceLocation roundId, double gravity, double dragPerTick,
                          double maxLeadTicks, boolean fullModel, String fingerprint) {
        public Profile {
            if (!Double.isFinite(gravity) || gravity < 0.0D || !Double.isFinite(dragPerTick)
                    || dragPerTick < 0.0D || dragPerTick >= 1.0D) {
                throw new IllegalArgumentException("invalid ballistic profile constants");
            }
        }
    }

    /**
     * Inputs of one solution pass. World-space, blocks and ticks.
     *
     * @param maxPredictionTicks maximum flight time the solver may predict;
     *                           production CBC stations pass the live cannon
     *                           material's projectile lifetime
     */
    public record Request(Vec3 muzzle, Vec3 axis, double muzzleSpeed, Vec3 targetCenter,
                          Vec3 targetVelocityPerTick, AABB targetBounds, int maxPredictionTicks) {
        public Request {
            if (maxPredictionTicks <= 0) {
                throw new IllegalArgumentException("maxPredictionTicks must be positive");
            }
        }

        /** Compatibility constructor with the legacy 20-tick horizon. */
        public Request(Vec3 muzzle, Vec3 axis, double muzzleSpeed, Vec3 targetCenter,
                       Vec3 targetVelocityPerTick, AABB targetBounds) {
            this(muzzle, axis, muzzleSpeed, targetCenter, targetVelocityPerTick, targetBounds,
                    DEFAULT_PREDICTION_TICKS);
        }
    }

    /**
     * @param mode       degradation level reached
     * @param aimPoint   logical world point the barrel should point at
     * @param flightTicks estimated flight time in ticks (0 when unresolved)
     * @param converged  true when this solution is safe to fire: LEAD_ONLY
     *                   within its calibrated bound, or FULL with a covered
     *                   range and a settled lead/drop fixed point
     */
    public record Solution(Mode mode, Vec3 aimPoint, double flightTicks,
                           @Nullable ResourceLocation roundId, boolean converged) {
        public boolean allowsFire() {
            return converged && (mode == Mode.FULL || mode == Mode.LEAD_ONLY);
        }
    }

    private static final Map<ResourceLocation, Profile> PROFILES = Map.of();

    private BallisticSolver() {
    }

    public static boolean hasProfile(ResourceLocation roundId) {
        return roundId != null && PROFILES.containsKey(roundId);
    }

    /**
     * Solves for the round currently chambered; an unknown round yields
     * {@link Mode#UNRESOLVED} and the target centre as a tracking-only aim point.
     */
    public static Solution solve(Request request, @Nullable ResourceLocation roundId) {
        Profile profile = roundId == null ? null : PROFILES.get(roundId);
        return solve(request, roundId, profile);
    }

    /** Pure solver given an explicit profile (used by calibration and tests). */
    public static Solution solve(Request request, @Nullable ResourceLocation roundId, @Nullable Profile profile) {
        Vec3 center = request.targetCenter();
        if (profile == null || !(request.muzzleSpeed() > MIN_SPEED)) {
            return new Solution(Mode.UNRESOLVED, center, 0.0D, roundId, false);
        }
        int horizon = request.maxPredictionTicks();
        double distance = center.distanceTo(request.muzzle());
        double straightTicks = distance / request.muzzleSpeed();
        if (!profile.fullModel()) {
            // Speed-only profile: conservative close-range lead without drop.
            if (profile.maxLeadTicks() <= 0.0D || straightTicks > profile.maxLeadTicks()
                    || straightTicks > horizon) {
                return new Solution(Mode.CENTER_ONLY, center, 0.0D, roundId, false);
            }
            return new Solution(Mode.LEAD_ONLY, center.add(request.targetVelocityPerTick().scale(straightTicks)),
                    straightTicks, roundId, true);
        }
        // FULL: iterative lead + drop compensation, bounded by the request horizon.
        Vec3 aim = center;
        double flight = Math.min(horizon, straightTicks);
        boolean converged = false;
        for (int iteration = 0; iteration < MAX_ITERATIONS; iteration++) {
            double lead = Math.min(horizon, flight);
            Vec3 predicted = center.add(request.targetVelocityPerTick().scale(lead));
            Vec3 flat = predicted.subtract(request.muzzle());
            double range = flat.length();
            if (!(range > MIN_SPEED)) {
                return new Solution(Mode.CENTER_ONLY, center, 0.0D, roundId, false);
            }
            double horizontal = range;
            Vec3 dropAdjusted = predicted;
            double t = 0.0D;
            boolean covered = false;
            boolean innerConverged = false;
            // Fixed-point iteration on flight time and drop at that time.
            for (int inner = 0; inner < MAX_ITERATIONS; inner++) {
                FlightEstimate estimate = estimateTicks(horizontal, request.muzzleSpeed(),
                        profile.dragPerTick(), horizon);
                t = estimate.ticks();
                covered = estimate.covered();
                double drop = dropAt(profile, t, profile.gravity());
                Vec3 next = predicted.add(0.0D, drop, 0.0D);
                Vec3 delta = next.subtract(request.muzzle());
                double movement = next.distanceTo(dropAdjusted);
                dropAdjusted = next;
                horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
                if (covered && movement <= POSITION_TOLERANCE) {
                    innerConverged = true;
                    break;
                }
                if (!(horizontal > MIN_SPEED)) {
                    return new Solution(Mode.CENTER_ONLY, center, 0.0D, roundId, false);
                }
            }
            if (!covered || !innerConverged) {
                aim = dropAdjusted;
                flight = t;
                break;
            }
            double moved = dropAdjusted.distanceTo(aim);
            aim = dropAdjusted;
            flight = t;
            if (moved <= POSITION_TOLERANCE) {
                converged = true;
                break;
            }
        }
        return new Solution(Mode.FULL, aim, flight, roundId, converged);
    }

    /**
     * Flight time estimate for a linear-drag projectile: integrates horizontal
     * speed decay {@code v *= 1 - drag} tick by tick until {@code range} is
     * covered, bounded to {@code maxPredictionTicks}. When the range is not
     * covered the returned ticks equal the horizon and {@code covered} is false.
     */
    private static FlightEstimate estimateTicks(double range, double speed, double drag, int maxPredictionTicks) {
        if (!(range > 0.0D) || !(speed > MIN_SPEED)) {
            return new FlightEstimate(0.0D, true);
        }
        double remaining = range;
        double v = speed;
        int ticks = 0;
        while (remaining > 0.0D && ticks < maxPredictionTicks) {
            remaining -= v;
            v *= (1.0D - drag);
            ticks++;
        }
        return new FlightEstimate(ticks, remaining <= 0.0D);
    }

    private record FlightEstimate(double ticks, boolean covered) {
    }

    /**
     * Drop after {@code ticks} for a projectile launched horizontally at
     * {@code muzzleSpeed}: per tick {@code v *= (1 - drag); vy -= gravity;
     * pos += v}. Returns a positive downward distance.
     */
    public static double dropAt(Profile profile, double ticks, double gravity) {
        int steps = (int) Math.ceil(Math.max(0.0D, ticks));
        double vy = 0.0D;
        double drop = 0.0D;
        for (int i = 0; i < steps; i++) {
            vy *= (1.0D - profile.dragPerTick());
            vy -= gravity;
            drop -= vy;
        }
        return drop;
    }
}
