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
 * CBC spawns the projectile at {@code referencePoint - axis * 1.5} and shoots
 * it along {@code axis}; both are expressed here in the same logical world
 * coordinates the projectile is spawned in.
 */
public record CbcMuzzlePose(Vec3 referencePoint, Vec3 axis) {
    public static final double SPAWN_BACKOFF = 1.5D;

    public CbcMuzzlePose {
        Objects.requireNonNull(referencePoint, "referencePoint");
        Objects.requireNonNull(axis, "axis");
    }

    /** Position at which CBC's {@code fireShot} spawns the projectile. */
    public Vec3 spawnPoint() {
        return referencePoint.subtract(axis.scale(SPAWN_BACKOFF));
    }
}
