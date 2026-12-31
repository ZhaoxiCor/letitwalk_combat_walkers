package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.content.WalkerSelfOcclusion;
import com.combatwalkers.firecontrol.ballistics.BallisticPath;
import com.combatwalkers.firecontrol.ballistics.BallisticSolver;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Own-body trajectory checks for CBC mounts.
 *
 * <p>The first projectile blocks behind the muzzle (the gun/barrel structure)
 * are intentionally excluded: CBC's own contraption entity is untouchable to
 * its just-fired projectile and every assembled gun starts inside its own
 * body. Checks start at {@link #MUZZLE_CLEARANCE} blocks ahead of the sampled
 * muzzle reference, matching the station's existing straight muzzle-ray
 * contract. Everything after that plane is checked against all Sable
 * sub-levels owned by the walker.</p>
 */
public final class CbcSelfOcclusion {
    /** Distance ahead of the muzzle reference that is treated as gun clearance. */
    public static final double MUZZLE_CLEARANCE = 1.0D;
    private static final double MIN_SPEED = 1.0E-6D;

    private CbcSelfOcclusion() {
    }

    /**
     * Straight nominal shot ray. Used for rounds without a verified flight
     * profile and for big cannons, whose full trajectory is not calibrated.
     */
    public static boolean straightRayHitsOwnBody(ServerLevel level, WalkerCoreBlockEntity core, CbcMuzzlePose pose,
                                                 Vec3 direction, double distance) {
        return core != null && straightRayHitsBody(level, WalkerBodyFilter.subLevelIds(core), pose, direction, distance);
    }

    static boolean straightRayHitsBody(ServerLevel level, Set<UUID> own, CbcMuzzlePose pose,
                                       Vec3 direction, double distance) {
        if (level == null || pose == null || direction == null
                || !finite(direction) || !Double.isFinite(distance) || distance <= 0.0D) {
            return false;
        }
        double length = direction.length();
        if (!(length > MIN_SPEED)) {
            return false;
        }
        Vec3 unit = direction.scale(1.0D / length);
        if (distance <= MUZZLE_CLEARANCE + 1.0E-6D) {
            return false;
        }
        if (own.isEmpty()) {
            return false;
        }
        Vec3 from = pose.referencePoint().add(unit.scale(MUZZLE_CLEARANCE));
        Vec3 to = pose.referencePoint().add(unit.scale(distance));
        return WalkerSelfOcclusion.clipOwnBody(level, own, from, to) != null;
    }

    /**
     * Curved autocannon trajectory using CBC's verified per-round gravity and
     * linear drag. The first {@code maxTicks} flight steps are checked, with
     * each discrete segment clipped only from the muzzle clearance plane up to
     * {@code stopAfterDistance} along the firing direction.
     *
     * @param direction          initial firing direction
     * @param speed              live autocannon muzzle speed in blocks/tick
     * @param profile            verified round profile (linear drag)
     * @param maxTicks           flight-step budget, normally bounded by the material lifetime
     * @param stopAfterDistance  forward distance after which own-body hits no longer matter,
     *                           or positive infinity to use the whole step budget
     */
    public static boolean curvedTrajectoryHitsOwnBody(ServerLevel level, WalkerCoreBlockEntity core, CbcMuzzlePose pose,
                                                      Vec3 direction, double speed, BallisticSolver.Profile profile,
                                                      int maxTicks, double stopAfterDistance) {
        return core != null && curvedTrajectoryHitsBody(level, WalkerBodyFilter.subLevelIds(core), pose, direction,
                speed, profile, maxTicks, stopAfterDistance);
    }

    static boolean curvedTrajectoryHitsBody(ServerLevel level, Set<UUID> own, CbcMuzzlePose pose,
                                             Vec3 direction, double speed, BallisticSolver.Profile profile,
                                             int maxTicks, double stopAfterDistance) {
        if (level == null || pose == null || direction == null || profile == null
                || !finite(direction) || !Double.isFinite(speed) || speed <= MIN_SPEED || maxTicks <= 0
                || Double.isNaN(stopAfterDistance)
                || stopAfterDistance <= MUZZLE_CLEARANCE + 1.0E-6D) {
            return false;
        }
        double length = direction.length();
        if (!(length > MIN_SPEED)) {
            return false;
        }
        Vec3 unit = direction.scale(1.0D / length);
        Vec3 reference = pose.referencePoint();
        // Model the gun's real spawn point for this direction. CBC autocannons
        // spawn at reference - axis * 1.5; big-cannon poses carry their own
        // backoff, though big cannons normally use the straight fallback.
        Vec3 start = reference.subtract(unit.scale(pose.spawnBackoff()));
        Vec3 initialVelocity = unit.scale(speed);
        List<BallisticPath.Segment> path = BallisticPath.simulate(start, initialVelocity,
                profile.gravity(), profile.dragPerTick(), maxTicks);
        if (own.isEmpty()) {
            return false;
        }
        for (BallisticPath.Segment step : path) {
            Vec3 from = step.from();
            Vec3 to = step.to();
            double projectionFrom = from.subtract(reference).dot(unit);
            double projectionTo = to.subtract(reference).dot(unit);
            double delta = projectionTo - projectionFrom;
            double startFraction = 0.0D;
            double endFraction = 1.0D;
            if (Math.abs(delta) < 1.0E-9D) {
                if (projectionFrom < MUZZLE_CLEARANCE || projectionFrom > stopAfterDistance) {
                    startFraction = endFraction;
                }
            } else {
                double atClearance = (MUZZLE_CLEARANCE - projectionFrom) / delta;
                double atStop = (stopAfterDistance - projectionFrom) / delta;
                startFraction = Math.max(0.0D, Math.min(atClearance, atStop));
                endFraction = Math.min(1.0D, Math.max(atClearance, atStop));
            }
            if (endFraction > startFraction) {
                Vec3 clippedFrom = from.lerp(to, startFraction);
                Vec3 clippedTo = from.lerp(to, endFraction);
                if (WalkerSelfOcclusion.clipOwnBody(level, own, clippedFrom, clippedTo) != null) {
                    return true;
                }
            }
            if (delta > 0.0D && projectionTo >= stopAfterDistance) {
                break;
            }
        }
        return false;
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
}
