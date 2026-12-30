package com.combatwalkers.armament.compat.createbigcannons;

import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/**
 * Read-only world-space muzzle geometry of an assembled autocannon, sampled
 * with the exact transforms CBC 5.11.7 {@code fireShot} uses. CBC walks a
 * cursor from {@code startPos.relative(initialOrientation)} while
 * {@code presentBlockEntities.get(cursor)} is an {@code IAutocannonBlockEntity},
 * then takes {@code referenceCell = cursor.relative(initialOrientation)} and
 * computes {@code referencePoint = entity.toGlobalVector(atCenterOf(referenceCell), 0)}
 * plus {@code axis = normalize(referencePoint - toGlobalVector(atCenterOf(ZERO), 0))}.
 * CBC spawns an autocannon projectile at {@code referencePoint - axis * 1.5}
 * and shoots it along {@code axis}; a big cannon uses the same geometry with
 * a 2.0-block backoff. Both are expressed here in the same logical world
 * coordinates the projectile is spawned in.
 */
public record CbcMuzzlePose(Vec3 referencePoint, Vec3 axis, double spawnBackoff) {
    public static final double AUTOCANNON_SPAWN_BACKOFF = 1.5D;
    public static final double BIG_CANNON_SPAWN_BACKOFF = 2.0D;
    /** Backward-compatible autocannon backoff constant. */
    public static final double SPAWN_BACKOFF = AUTOCANNON_SPAWN_BACKOFF;

    public CbcMuzzlePose {
        Objects.requireNonNull(referencePoint, "referencePoint");
        Objects.requireNonNull(axis, "axis");
        if (!Double.isFinite(spawnBackoff) || spawnBackoff < 0.0D) {
            throw new IllegalArgumentException("spawnBackoff must be finite and non-negative");
        }
    }

    /** Autocannon pose with CBC's 1.5-block projectile spawn backoff. */
    public CbcMuzzlePose(Vec3 referencePoint, Vec3 axis) {
        this(referencePoint, axis, AUTOCANNON_SPAWN_BACKOFF);
    }

    /** Position at which CBC's {@code fireShot} spawns the projectile. */
    public Vec3 spawnPoint() {
        return referencePoint.subtract(axis.scale(spawnBackoff));
    }
}
