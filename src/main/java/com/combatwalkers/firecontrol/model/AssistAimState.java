package com.combatwalkers.firecontrol.model;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/**
 * Resolved assist lock for one walker tick. The shared aim point is the
 * currently visible target surface (or body centre); each projectile weapon
 * applies its own first-order lead through {@link #aimPointFor(double)}.
 */
public record AssistAimState(Vec3 aimPoint, Vec3 targetCenter, Vec3 velocityPerTick,
                             AABB bounds, Vec3 observerEye, long gameTime) {
    public static final int LIFETIME_TICKS = 3;
    private static final double MAX_LEAD_TICKS = 20.0D;

    public AssistAimState {
        Objects.requireNonNull(aimPoint, "aimPoint");
        Objects.requireNonNull(targetCenter, "targetCenter");
        Objects.requireNonNull(velocityPerTick, "velocityPerTick");
        Objects.requireNonNull(bounds, "bounds");
        Objects.requireNonNull(observerEye, "observerEye");
    }

    public boolean isFresh(long now) {
        return gameTime <= now && now - gameTime <= LIFETIME_TICKS;
    }

    /**
     * @param projectileSpeed blocks per tick; zero or negative means hitscan
     */
    public Vec3 aimPointFor(double projectileSpeed) {
        if (!(projectileSpeed > 1.0E-6D) || velocityPerTick.lengthSqr() < 1.0E-9D) {
            return aimPoint;
        }
        double distance = aimPoint.distanceTo(observerEye);
        double leadTicks = Math.min(MAX_LEAD_TICKS, distance / projectileSpeed);
        return aimPoint.add(velocityPerTick.scale(leadTicks));
    }
}
