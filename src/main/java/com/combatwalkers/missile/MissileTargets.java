package com.combatwalkers.missile;

import com.combatwalkers.ModRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.fragment_burst.CBCProjectileBurst;

/** Pilot view cone, independent of the hull's horizontal radar sweep. */
public final class MissileTargets {
    private static final TagKey<EntityType<?>> BLACKLIST =
            TagKey.create(Registries.ENTITY_TYPE, ModRegistry.id("missile_target_blacklist"));
    static final double COS_HALF_ANGLE = Math.cos(Math.toRadians(45));

    private MissileTargets() {}

    /** Includes big cannon shells, autocannon rounds and CBC fragment bursts. */
    public static boolean isCbcProjectile(Entity entity) {
        // The burst superclass belongs to RPL, which CBC supplies only at runtime.
        return entity instanceof AbstractCannonProjectile || CBCProjectileBurst.class.isInstance(entity);
    }

    public static boolean blacklisted(Entity entity) {
        return isCbcProjectile(entity) || entity.getType().is(BLACKLIST);
    }

    /** Cache potential contacts on every side so a turn need not wait for a new radar sweep. */
    static boolean inRange(Player pilot, Entity entity, double range) {
        if (blacklisted(entity) || entity == pilot || entity == pilot.getVehicle() || entity.isRemoved() || !entity.isAlive()
                || entity.isSpectator() || entity.isInvisibleTo(pilot) || entity.level() != pilot.level()) return false;
        return entity.getBoundingBox().getCenter().distanceToSqr(pilot.getEyePosition()) <= range * range;
    }

    /** Squared screen offset in focal-length units. Equal directions score equally at any range. */
    static double crosshairDistanceSq(Vec3 look, Vec3 offset) {
        double depth = look.dot(offset);
        if (depth <= 0) return Double.POSITIVE_INFINITY;
        return look.cross(offset).lengthSqr() / (depth * depth);
    }

    public static boolean inCone(Player pilot, Vec3 point, double range) {
        return inCone(pilot.getEyePosition(), pilot.getViewVector(1), point, range);
    }

    public static boolean inCone(Vec3 eye, Vec3 look, Vec3 point, double range) {
        Vec3 delta = point.subtract(eye);
        double distanceSq = delta.lengthSqr();
        return distanceSq > 1.0e-8 && distanceSq <= range * range
                && look.dot(delta) >= COS_HALF_ANGLE * Math.sqrt(distanceSq);
    }
}
