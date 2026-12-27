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
 * <p>Iteration is bounded to {@value #MAX_ITERATIONS} rounds and prediction
 * to {@value #MAX_PREDICTION_TICKS} ticks. The profile registry is populated
 * only from calibration data; it is intentionally empty until each round is
 * calibrated against CBC's real projectile entity.</p>
 */
public final class BallisticSolver {
    public static final int MAX_ITERATIONS = 6;
    public static final int MAX_PREDICTION_TICKS = 20;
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

    /** Inputs of one solution pass. World-space, blocks and ticks. */
    public record Request(Vec3 muzzle, Vec3 axis, double muzzleSpeed, Vec3 targetCenter,
                          Vec3 targetVelocityPerTick, AABB targetBounds) {
    }

    /**
     * @param mode       degradation level reached
     * @param aimPoint   logical world point the barrel should point at
     * @param flightTicks estimated flight time in ticks (0 when unresolved)
     */
    public record Solution(Mode mode, Vec3 aimPoint, double flightTicks, @Nullable ResourceLocation roundId) {
        public boolean allowsFire() {
            return mode == Mode.FULL || mode == Mode.LEAD_ONLY;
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
            return new Solution(Mode.UNRESOLVED, center, 0.0D, roundId);
        }
        double distance = center.distanceTo(request.muzzle());
        double straightTicks = distance / request.muzzleSpeed();
        if (!profile.fullModel()) {
            // Speed-only profile: conservative close-range lead without drop.
            if (profile.maxLeadTicks() <= 0.0D || straightTicks > profile.maxLeadTicks()) {
                return new Solution(Mode.CENTER_ONLY, center, 0.0D, roundId);
            }
            double lead = Math.min(MAX_PREDICTION_TICKS, straightTicks);
            return new Solution(Mode.LEAD_ONLY, center.add(request.targetVelocityPerTick().scale(lead)),
                    straightTicks, roundId);
        }
        // FULL: iterative lead + drop compensation, bounded iterations/prediction.
        Vec3 aim = center;
        double flight = Math.min(MAX_PREDICTION_TICKS, straightTicks);
        for (int iteration = 0; iteration < MAX_ITERATIONS; iteration++) {
            double lead = Math.min(MAX_PREDICTION_TICKS, flight);
            Vec3 predicted = center.add(request.targetVelocityPerTick().scale(lead));
            Vec3 flat = predicted.subtract(request.muzzle());
            double range = flat.length();
            if (!(range > MIN_SPEED)) {
                return new Solution(Mode.CENTER_ONLY, center, 0.0D, roundId);
            }
            double t = estimateTicks(range, request.muzzleSpeed(), profile.dragPerTick());
            double horizontal = range;
            Vec3 dropAdjusted = predicted;
            // Fixed-point iteration on flight time and drop at that time.
            for (int inner = 0; inner < MAX_ITERATIONS; inner++) {
                t = Math.min(MAX_PREDICTION_TICKS, estimateTicks(horizontal, request.muzzleSpeed(), profile.dragPerTick()));
                double drop = dropAt(profile, t, profile.gravity());
                dropAdjusted = predicted.add(0.0D, drop, 0.0D);
                Vec3 delta = dropAdjusted.subtract(request.muzzle());
                horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
                if (!(horizontal > MIN_SPEED)) {
                    return new Solution(Mode.CENTER_ONLY, center, 0.0D, roundId);
                }
            }
            double moved = dropAdjusted.distanceTo(aim);
            aim = dropAdjusted;
            flight = t;
            if (moved < 1.0E-3D) {
                break;
            }
        }
        return new Solution(Mode.FULL, aim, flight, roundId);
    }

    /**
     * Flight time estimate for a linear-drag projectile: integrates horizontal
     * speed decay {@code v *= 1 - drag} tick by tick until {@code range} is
     * covered, bounded to {@link #MAX_PREDICTION_TICKS}.
     */
    private static double estimateTicks(double range, double speed, double drag) {
        if (!(range > 0.0D) || !(speed > MIN_SPEED)) {
            return 0.0D;
        }
        double remaining = range;
        double v = speed;
        int ticks = 0;
        while (remaining > 0.0D && ticks < MAX_PREDICTION_TICKS) {
            remaining -= v;
            v *= (1.0D - drag);
            ticks++;
        }
        return ticks;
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
