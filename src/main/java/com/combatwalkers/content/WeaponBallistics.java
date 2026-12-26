package com.combatwalkers.content;

import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * Pure angular helpers for deterministic weapon dispersion tests and runtime
 * server-side launch perturbation.
 */
public final class WeaponBallistics {
    private static final double EPSILON = 1.0E-9D;
    private static final double TWO_PI = Math.PI * 2.0D;

    private WeaponBallistics() {
    }

    /**
     * Applies the current upward recoil to a nominal launch direction, then
     * samples a uniform solid-angle cone of the given half-angle in degrees.
     */
    public static Vec3 applyDispersion(Vec3 direction, double recoilDegrees,
                                       double spreadHalfAngleDegrees, RandomSource random) {
        return sampleCone(applyUpwardRecoil(direction, recoilDegrees),
                spreadHalfAngleDegrees, random.nextDouble(), random.nextDouble());
    }

    /**
     * Rotates a direction toward world-up by {@code degrees}. Degenerate
     * directions with no stable upward tangent are returned unchanged.
     */
    public static Vec3 applyUpwardRecoil(Vec3 direction, double degrees) {
        Vec3 normalized = normalizeOrNull(direction);
        if (normalized == null || !(degrees > 0.0D) || !Double.isFinite(degrees)) {
            return normalized;
        }
        Vec3 worldUp = new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 tangentUp = worldUp.subtract(normalized.scale(normalized.dot(worldUp)));
        if (tangentUp.lengthSqr() < 1.0E-10D) {
            return normalized;
        }
        Vec3 unitUp = tangentUp.normalize();
        double radians = Math.toRadians(degrees);
        Vec3 result = normalized.scale(Math.cos(radians)).add(unitUp.scale(Math.sin(radians)));
        return normalizeOrNull(result) == null ? normalized : result.normalize();
    }

    /**
     * Samples a uniform solid-angle cone around {@code direction}. {@code u1}
     * and {@code u2} are uniform samples in {@code [0, 1)}; the result's angle
     * from the input direction never exceeds {@code halfAngleDegrees}.
     */
    public static Vec3 sampleCone(Vec3 direction, double halfAngleDegrees, double u1, double u2) {
        Vec3 normalized = normalizeOrNull(direction);
        if (normalized == null) {
            return Vec3.ZERO;
        }
        if (!(halfAngleDegrees > 0.0D) || !Double.isFinite(halfAngleDegrees)) {
            return normalized;
        }
        double cosHalf = Math.cos(Math.toRadians(halfAngleDegrees));
        double clampedU1 = clamp01(u1);
        double clampedU2 = clamp01(u2);
        double cosTheta = 1.0D - clampedU1 * (1.0D - cosHalf);
        double sinTheta = Math.sqrt(Math.max(0.0D, 1.0D - cosTheta * cosTheta));
        double phi = TWO_PI * clampedU2;

        Vec3 reference = Math.abs(normalized.y) < 0.9999D
                ? new Vec3(0.0D, 1.0D, 0.0D)
                : new Vec3(1.0D, 0.0D, 0.0D);
        Vec3 tangent = normalized.cross(reference);
        if (tangent.lengthSqr() < EPSILON) {
            return normalized;
        }
        tangent = tangent.normalize();
        Vec3 bitangent = normalized.cross(tangent).normalize();
        Vec3 result = normalized.scale(cosTheta)
                .add(tangent.scale(sinTheta * Math.cos(phi)))
                .add(bitangent.scale(sinTheta * Math.sin(phi)));
        Vec3 normalizedResult = normalizeOrNull(result);
        return normalizedResult == null ? normalized : normalizedResult;
    }

    private static double clamp01(double value) {
        if (!Double.isFinite(value)) {
            return 0.0D;
        }
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    private static Vec3 normalizeOrNull(Vec3 value) {
        if (value == null || value.lengthSqr() < 1.0E-12D
                || !Double.isFinite(value.x) || !Double.isFinite(value.y) || !Double.isFinite(value.z)) {
            return null;
        }
        return value.normalize();
    }
}
