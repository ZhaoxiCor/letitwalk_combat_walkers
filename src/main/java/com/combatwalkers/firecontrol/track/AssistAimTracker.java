package com.combatwalkers.firecontrol.track;

import com.combatwalkers.content.WalkerBodyFilter;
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
 * switches the lock to that unit. Target velocity is smoothly estimated from
 * the observed centre for per-weapon lead.</p>
 */
public final class AssistAimTracker {
    public static final double MAX_RANGE = 64.0D;
    public static final double CAPTURE_ANGLE_DEGREES = 8.0D;
    public static final double RELEASE_ANGLE_DEGREES = 10.0D;
    public static final double CAPTURE_ANGLE_RADIANS = Math.toRadians(CAPTURE_ANGLE_DEGREES);
    public static final double RELEASE_ANGLE_RADIANS = Math.toRadians(RELEASE_ANGLE_DEGREES);
    private static final double VELOCITY_SMOOTHING = 0.35D;
    private static final double MAX_SPEED_PER_TICK = 3.0D;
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

    @Nullable
    public AssistAimState update(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                 @Nullable PilotAimInput input) {
        if (level == null || selfCore == null || input == null) {
            reset();
            return null;
        }
        Vec3 origin = input.origin();
        Vec3 direction = input.direction();
        if (!finite(origin) || !finite(direction) || direction.lengthSqr() < 1.0E-8D) {
            reset();
            return null;
        }
        Vec3 look = direction.normalize();
        List<TargetObservation> candidates = AssistTargetSensor.collect(
                level, selfCore, origin, input.pilotId(), MAX_RANGE);
        long gameTime = input.gameTime();

        Scored chosen = selectDirectHit(level, selfCore, origin, look, candidates);
        if (chosen == null && lockedKey != null) {
            TargetObservation current = find(candidates, lockedKey);
            if (current != null) {
                Scored sticky = score(origin, look, current);
                if (sticky != null && sticky.distance() <= MAX_RANGE + RANGE_EPSILON
                        && sticky.angle() <= RELEASE_ANGLE_RADIANS + 1.0E-7D) {
                    Vec3 visible = AssistTargetSensor.visiblePoint(level, selfCore, origin, current);
                    if (visible != null) {
                        chosen = sticky.withVisiblePoint(visible);
                    }
                }
            }
        }
        if (chosen == null) {
            candidates.sort(Comparator.comparingDouble((TargetObservation candidate) -> {
                Scored scored = score(origin, look, candidate);
                return scored == null ? Double.POSITIVE_INFINITY : scored.angle();
            }).thenComparingDouble(candidate -> candidate.center().distanceToSqr(origin)));
            for (TargetObservation candidate : candidates) {
                Scored scored = score(origin, look, candidate);
                if (scored == null || scored.distance() > MAX_RANGE + RANGE_EPSILON
                        || scored.angle() > CAPTURE_ANGLE_RADIANS + 1.0E-7D) {
                    continue;
                }
                Vec3 visible = AssistTargetSensor.visiblePoint(level, selfCore, origin, candidate);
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
        return accept(chosen, origin, gameTime);
    }

    @Nullable
    private static Scored selectDirectHit(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                          Vec3 origin, Vec3 look, List<TargetObservation> candidates) {
        Scored best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (TargetObservation candidate : candidates) {
            double hitDistance = rayHitDistance(origin, look, candidate.bounds(), MAX_RANGE);
            if (hitDistance < 0.0D || hitDistance >= bestDistance) {
                continue;
            }
            Vec3 visible = AssistTargetSensor.visiblePoint(level, selfCore, origin, candidate);
            if (visible == null) {
                continue;
            }
            Scored scored = score(origin, look, candidate);
            if (scored == null) {
                continue;
            }
            bestDistance = hitDistance;
            best = new Scored(candidate, scored.angle(), hitDistance, visible);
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
            double dt = (double) (gameTime - lastTick);
            Vec3 instant = center.subtract(lastCenter).scale(1.0D / dt);
            if (!finite(instant)) {
                instant = Vec3.ZERO;
            }
            double speed = instant.length();
            if (speed > MAX_SPEED_PER_TICK) {
                instant = instant.scale(MAX_SPEED_PER_TICK / speed);
            }
            nextVelocity = velocity.scale(1.0D - VELOCITY_SMOOTHING)
                    .add(instant.scale(VELOCITY_SMOOTHING));
        }
        lockedKey = chosen.key();
        lastCenter = center;
        lastTick = gameTime;
        velocity = nextVelocity;
        return new AssistAimState(chosen.visiblePoint(), center, velocity,
                observation.bounds(), origin, gameTime);
    }

    @Nullable
    private static TargetObservation find(List<TargetObservation> candidates, AssistTargetKey key) {
        for (TargetObservation observation : candidates) {
            if (observation.key().equals(key)) {
                return observation;
            }
        }
        return null;
    }

    @Nullable
    private static Scored score(Vec3 origin, Vec3 direction, TargetObservation observation) {
        Vec3 center = observation.center();
        if (!finite(center)) {
            return null;
        }
        Vec3 toTarget = center.subtract(origin);
        double distance = toTarget.length();
        if (distance < 1.0E-6D) {
            return new Scored(observation, 0.0D, 0.0D, center);
        }
        double dot = Math.max(-1.0D, Math.min(1.0D, direction.dot(toTarget.scale(1.0D / distance))));
        return new Scored(observation, Math.acos(dot), distance, center);
    }

    private record Scored(TargetObservation observation, double angle, double distance, Vec3 visiblePoint) {
        AssistTargetKey key() {
            return observation.key();
        }

        Scored withVisiblePoint(Vec3 point) {
            return new Scored(observation, angle, distance, point);
        }
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
}
