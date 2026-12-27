package com.combatwalkers.firecontrol.track;

import com.combatwalkers.firecontrol.model.AssistAimState;
import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.PilotAimInput;
import com.combatwalkers.firecontrol.sensor.AssistTargetSensor;
import com.combatwalkers.firecontrol.sensor.TargetObservation;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Per-walker crosshair target selection and short-lived tracking.
 *
 * <p>Targets are ranked by angular distance to the pilot's crosshair ray,
 * bounded by acquisition range. A locked target is kept with angular
 * hysteresis until it dies/unloads, leaves range, leaves the release cone or
 * loses line of sight. A visible candidate directly intersected by the
 * crosshair ray always takes precedence, so looking straight at another unit
 * switches the lock to that unit.</p>
 *
 * <p>Fire-control 3 (§14.5): the crosshair source is now an observation source
 * of the walker's shared {@link SharedTrackTable}. Observations recorded at
 * the current game tick are consumed from the shared table; target velocity
 * comes from the shared track's smoothed estimate (0.35 smoothing, 3
 * blocks/tick cap, only while the same target stays locked). The legacy
 * three-argument {@link #update(ServerLevel, WalkerCoreBlockEntity, PilotAimInput)}
 * feeds a private per-call table from the same sensor, so direct callers and
 * all earlier tests keep the exact previous behaviour while sharing one code
 * path with the production coordinator.</p>
 */
public final class AssistAimTracker {
    public static final double MAX_RANGE = 64.0D;
    public static final double CAPTURE_ANGLE_DEGREES = 8.0D;
    public static final double RELEASE_ANGLE_DEGREES = 10.0D;
    public static final double CAPTURE_ANGLE_RADIANS = Math.toRadians(CAPTURE_ANGLE_DEGREES);
    public static final double RELEASE_ANGLE_RADIANS = Math.toRadians(RELEASE_ANGLE_DEGREES);
    private static final double RANGE_EPSILON = 1.0E-6D;

    @Nullable
    private AssistTargetKey lockedKey;
    @Nullable
    private Vec3 lastCenter;
    private long lastTick = Long.MIN_VALUE;
    private Vec3 velocity = Vec3.ZERO;

    public void reset() {
        lockedKey = null;
        lastCenter = null;
        lastTick = Long.MIN_VALUE;
        velocity = Vec3.ZERO;
    }

    @Nullable
    public AssistTargetKey lockedKey() {
        return lockedKey;
    }

    /**
     * Self-contained crosshair update: collects one observation pass, records
     * it into a private shared track table for this tick and runs the shared
     * selection over it. Kept for direct callers and regression tests.
     */
    @Nullable
    public AssistAimState update(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                 @Nullable PilotAimInput input) {
        if (level == null || selfCore == null || !valid(input)) {
            reset();
            return null;
        }
        List<TargetObservation> observations = AssistTargetSensor.collect(
                level, selfCore, input.origin(), input.pilotId(), MAX_RANGE);
        SharedTrackTable local = new SharedTrackTable();
        for (TargetObservation observation : observations) {
            local.observe(input.gameTime(), observation);
        }
        return update(level, selfCore, input, local, observations, input.gameTime());
    }

    /**
     * Production crosshair update consuming the walker's shared track table.
     * The caller (armament coordinator) records this tick's crosshair
     * observations into {@code shared} before calling; only tracks observed at
     * {@code input.gameTime()} are candidates.
     */
    @Nullable
    public AssistAimState update(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                 @Nullable PilotAimInput input, @Nullable SharedTrackTable shared) {
        if (level == null || selfCore == null || shared == null || !valid(input)) {
            reset();
            return null;
        }
        List<TargetObservation> observations = AssistTargetSensor.collect(
                level, selfCore, input.origin(), input.pilotId(), MAX_RANGE);
        return update(level, selfCore, input, shared, observations, input.gameTime());
    }

    /**
     * Production crosshair update. {@code currentObservations} is the
     * uncapped list the crosshair sensor saw this tick and {@code
     * observationTick} is the server tick they were recorded at. Candidate
     * selection must never be limited by the shared table's tracking capacity
     * (a crowded raid can easily contain more living entities than the table
     * keeps), and it must not depend on the network timestamp of the pilot's
     * aim packet. The shared table is still consulted by key for the smoothed
     * velocity; a locked target evicted from the bounded table falls back to
     * the same local 0.35 smoothing used before fire control 3.
     */
    @Nullable
    public AssistAimState update(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                 @Nullable PilotAimInput input, @Nullable SharedTrackTable shared,
                                 @Nullable List<TargetObservation> currentObservations,
                                 long observationTick) {
        if (level == null || selfCore == null || !valid(input) || currentObservations == null) {
            reset();
            return null;
        }
        Vec3 origin = input.origin();
        Vec3 look = input.direction().normalize();

        List<Candidate> candidates = new ArrayList<>(currentObservations.size());
        for (TargetObservation observation : currentObservations) {
            if (observation == null) {
                continue;
            }
            SharedTrackTable.TrackView view = shared == null
                    ? null : shared.track(observation.key(), observationTick);
            candidates.add(new Candidate(observation, view));
        }

        Scored chosen = selectDirectHit(level, selfCore, origin, look, candidates);
        if (chosen == null && lockedKey != null) {
            Candidate current = find(candidates, lockedKey);
            if (current != null) {
                Scored sticky = score(origin, look, current);
                if (sticky != null && sticky.distance() <= MAX_RANGE + RANGE_EPSILON
                        && sticky.angle() <= RELEASE_ANGLE_RADIANS + 1.0E-7D) {
                    Vec3 visible = AssistTargetSensor.visiblePoint(level, selfCore, origin, current.observation());
                    if (visible != null) {
                        chosen = sticky.withVisiblePoint(visible);
                    }
                }
            }
        }
        if (chosen == null) {
            candidates.sort(Comparator.comparingDouble((Candidate candidate) -> {
                Scored scored = score(origin, look, candidate);
                return scored == null ? Double.POSITIVE_INFINITY : scored.angle();
            }).thenComparingDouble(candidate -> candidate.observation().center().distanceToSqr(origin)));
            for (Candidate candidate : candidates) {
                Scored scored = score(origin, look, candidate);
                if (scored == null || scored.distance() > MAX_RANGE + RANGE_EPSILON
                        || scored.angle() > CAPTURE_ANGLE_RADIANS + 1.0E-7D) {
                    continue;
                }
                Vec3 visible = AssistTargetSensor.visiblePoint(level, selfCore, origin, candidate.observation());
                if (visible != null) {
                    chosen = scored.withVisiblePoint(visible);
                    break;
                }
            }
        }

        if (chosen == null) {
            reset();
            return null;
        }
        return accept(chosen, origin, observationTick);
    }

    private static boolean valid(@Nullable PilotAimInput input) {
        if (input == null) {
            return false;
        }
        Vec3 origin = input.origin();
        Vec3 direction = input.direction();
        return finite(origin) && finite(direction) && direction.lengthSqr() >= 1.0E-8D;
    }

    @Nullable
    private static Scored selectDirectHit(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                          Vec3 origin, Vec3 look, List<Candidate> candidates) {
        Scored best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (Candidate candidate : candidates) {
            TargetObservation observation = candidate.observation();
            double hitDistance = rayHitDistance(origin, look, observation.bounds(), MAX_RANGE);
            if (hitDistance < 0.0D || hitDistance >= bestDistance) {
                continue;
            }
            Vec3 visible = AssistTargetSensor.visiblePoint(level, selfCore, origin, observation);
            if (visible == null) {
                continue;
            }
            Scored scored = score(origin, look, candidate);
            if (scored == null) {
                continue;
            }
            bestDistance = hitDistance;
            best = new Scored(observation, scored.angle(), hitDistance, visible, candidate.view());
        }
        return best;
    }

    /**
     * Slab ray/AABB intersection. Returns the entry distance along the ray, or
     * a negative value when the ray misses within {@code maxDistance}.
     */
    private static double rayHitDistance(Vec3 origin, Vec3 direction,
                                         AABB bounds, double maxDistance) {
        double near = 0.0D;
        double far = maxDistance;
        double[] o = {origin.x, origin.y, origin.z};
        double[] d = {direction.x, direction.y, direction.z};
        double[] min = {bounds.minX, bounds.minY, bounds.minZ};
        double[] max = {bounds.maxX, bounds.maxY, bounds.maxZ};
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(d[axis]) < 1.0E-9D) {
                if (o[axis] < min[axis] || o[axis] > max[axis]) {
                    return -1.0D;
                }
                continue;
            }
            double a = (min[axis] - o[axis]) / d[axis];
            double b = (max[axis] - o[axis]) / d[axis];
            if (a > b) {
                double swap = a;
                a = b;
                b = swap;
            }
            near = Math.max(near, a);
            far = Math.min(far, b);
            if (near > far) {
                return -1.0D;
            }
        }
        return near <= maxDistance + 1.0E-7D ? near : -1.0D;
    }

    private AssistAimState accept(Scored chosen, Vec3 origin, long gameTime) {
        TargetObservation observation = chosen.observation();
        Vec3 center = observation.center();
        boolean sameTarget = chosen.key().equals(lockedKey);
        Vec3 nextVelocity = Vec3.ZERO;
        if (sameTarget && lastCenter != null && lastTick != Long.MIN_VALUE && gameTime > lastTick
                && gameTime - lastTick <= 5L) {
            SharedTrackTable.TrackView view = chosen.view();
            if (view != null && view.lastSeenTick() == gameTime) {
                nextVelocity = view.velocityPerTick();
            } else {
                // The shared table is bounded and may have evicted this
                // crosshair candidate. Keep the pre-fire-control-3 local
                // estimator as a fallback so a crowded area never loses lead
                // for the target the pilot is actually looking at.
                double dt = (double) (gameTime - lastTick);
                Vec3 instant = center.subtract(lastCenter).scale(1.0D / dt);
                if (!finite(instant)) {
                    instant = Vec3.ZERO;
                }
                double speed = instant.length();
                if (speed > SharedTrackTable.MAX_SPEED_PER_TICK) {
                    instant = instant.scale(SharedTrackTable.MAX_SPEED_PER_TICK / speed);
                }
                nextVelocity = velocity.scale(1.0D - SharedTrackTable.VELOCITY_SMOOTHING)
                        .add(instant.scale(SharedTrackTable.VELOCITY_SMOOTHING));
            }
        }
        lockedKey = chosen.key();
        lastCenter = center;
        lastTick = gameTime;
        velocity = nextVelocity;
        return new AssistAimState(chosen.visiblePoint(), center, nextVelocity,
                observation.bounds(), origin, gameTime);
    }

    @Nullable
    private static Candidate find(List<Candidate> candidates, AssistTargetKey key) {
        for (Candidate candidate : candidates) {
            if (candidate.key().equals(key)) {
                return candidate;
            }
        }
        return null;
    }

    @Nullable
    private static Scored score(Vec3 origin, Vec3 direction, Candidate candidate) {
        Vec3 center = candidate.observation().center();
        if (!finite(center)) {
            return null;
        }
        Vec3 toTarget = center.subtract(origin);
        double distance = toTarget.length();
        if (distance < 1.0E-6D) {
            return new Scored(candidate.observation(), 0.0D, 0.0D, center, candidate.view());
        }
        double dot = Math.max(-1.0D, Math.min(1.0D, direction.dot(toTarget.scale(1.0D / distance))));
        return new Scored(candidate.observation(), Math.acos(dot), distance, center, candidate.view());
    }

    private record Candidate(TargetObservation observation, SharedTrackTable.TrackView view) {
        AssistTargetKey key() {
            return observation.key();
        }
    }

    private record Scored(TargetObservation observation, double angle, double distance, Vec3 visiblePoint,
                          @Nullable SharedTrackTable.TrackView view) {
        AssistTargetKey key() {
            return observation.key();
        }

        Scored withVisiblePoint(Vec3 point) {
            return new Scored(observation, angle, distance, point, view);
        }
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
}
