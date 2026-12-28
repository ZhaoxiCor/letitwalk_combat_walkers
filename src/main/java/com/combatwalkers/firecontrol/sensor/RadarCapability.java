package com.combatwalkers.firecontrol.sensor;

import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/**
 * Walker radar capability snapshot. Angles are total horizontal field of view:
 * 120 means 60 degrees to either side of the hull forward axis, 360 disables
 * the angular restriction. Radar range is a true 3D sphere around the walker
 * origin; the HUD shows the horizontal projection.
 */
public record RadarCapability(double range, float fovDegrees, int scanIntervalTicks, int maxTracks) {
    public static final double DEFAULT_RANGE = 64.0D;
    public static final float DEFAULT_FOV_DEGREES = 120.0F;
    public static final int DEFAULT_SCAN_INTERVAL_TICKS = 5;
    public static final int DEFAULT_MAX_TRACKS = 16;
    public static final RadarCapability DEFAULT = new RadarCapability(
            DEFAULT_RANGE, DEFAULT_FOV_DEGREES, DEFAULT_SCAN_INTERVAL_TICKS, DEFAULT_MAX_TRACKS);

    private static final double EPSILON = 1.0E-9D;
    private static final double ANGLE_EPSILON_DEGREES = 1.0E-6D;

    public RadarCapability {
        if (!Double.isFinite(range) || range <= 0.0D) {
            throw new IllegalArgumentException("range must be finite and positive: " + range);
        }
        if (!Float.isFinite(fovDegrees) || fovDegrees <= 0.0F || fovDegrees > 360.0F) {
            throw new IllegalArgumentException("fovDegrees must be in (0, 360]: " + fovDegrees);
        }
        if (scanIntervalTicks < 1) {
            throw new IllegalArgumentException("scanIntervalTicks must be positive: " + scanIntervalTicks);
        }
        if (maxTracks < 1) {
            throw new IllegalArgumentException("maxTracks must be positive: " + maxTracks);
        }
    }

    /**
     * Whether {@code point} is inside the spherical range and horizontal
     * forward sector. A point straight above/below the walker has no defined
     * horizontal bearing and is outside any FOV narrower than 360 degrees.
     */
    public boolean inEnvelope(Vec3 origin, Vec3 forward, Vec3 point) {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(forward, "forward");
        Objects.requireNonNull(point, "point");
        if (!finite(origin) || !finite(forward) || !finite(point)) {
            return false;
        }
        double distanceSqr = point.distanceToSqr(origin);
        if (distanceSqr > range * range + EPSILON) {
            return false;
        }
        if (fovDegrees >= 360.0F) {
            return true;
        }
        HorizontalBasis basis = horizontalBasis(forward);
        if (basis == null) {
            return false;
        }
        double dx = point.x - origin.x;
        double dz = point.z - origin.z;
        double horizontalSqr = dx * dx + dz * dz;
        if (horizontalSqr <= EPSILON) {
            return false;
        }
        double cosine = (dx * basis.forwardX() + dz * basis.forwardZ()) / Math.sqrt(horizontalSqr);
        double angle = Math.toDegrees(Math.acos(clamp(cosine, -1.0D, 1.0D)));
        return angle <= fovDegrees * 0.5D + ANGLE_EPSILON_DEGREES;
    }

    /**
     * Projects a point into normalized radar-screen coordinates where the
     * forward axis is +Y and the right axis is +X, both in [-1, 1] when the
     * point is inside the spherical range. Returns null for a degenerate
     * horizontal basis or non-finite input.
     */
    public RadarProjection project(Vec3 origin, Vec3 forward, Vec3 point) {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(forward, "forward");
        Objects.requireNonNull(point, "point");
        if (!finite(origin) || !finite(forward) || !finite(point)) {
            return null;
        }
        HorizontalBasis basis = horizontalBasis(forward);
        if (basis == null) {
            return null;
        }
        double dx = point.x - origin.x;
        double dz = point.z - origin.z;
        double right = dx * -basis.forwardZ() + dz * basis.forwardX();
        double ahead = dx * basis.forwardX() + dz * basis.forwardZ();
        double projectedRight = right / range;
        double projectedForward = ahead / range;
        if (!Double.isFinite(projectedRight) || !Double.isFinite(projectedForward)) {
            return null;
        }
        return new RadarProjection(projectedRight, projectedForward);
    }

    private static HorizontalBasis horizontalBasis(Vec3 forward) {
        double length = Math.sqrt(forward.x * forward.x + forward.z * forward.z);
        if (!Double.isFinite(length) || length <= EPSILON) {
            return null;
        }
        return new HorizontalBasis(forward.x / length, forward.z / length);
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private record HorizontalBasis(double forwardX, double forwardZ) {
    }

    public record RadarProjection(double right, double forward) {
    }
}
