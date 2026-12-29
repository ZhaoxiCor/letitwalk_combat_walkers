package com.combatwalkers.missile;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import com.combatwalkers.firecontrol.policy.TargetAffinity;
import com.combatwalkers.firecontrol.policy.TargetClassifier;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.fragment_burst.CBCProjectileBurst;

/** Server locks use the hull's forward axis. The HUD cue uses the pilot's view. */
public final class MissileTargets {
    private static final TagKey<EntityType<?>> BLACKLIST =
            TagKey.create(Registries.ENTITY_TYPE, ModRegistry.id("missile_target_blacklist"));
    static final double COS_HALF_ANGLE = Math.cos(Math.toRadians(45));

    private MissileTargets() {}

    /** One world-space snapshot shared by every station for the current server tick. */
    public record LockCone(Vec3 origin, Vec3 forward, double range) {
        static LockCone fromCore(ServerLevel level, WalkerCoreBlockEntity core, double range) {
            var hull = Sable.HELPER.getContaining(level, core.getBlockPos());
            Vec3 center = Vec3.atCenterOf(core.getBlockPos());
            Vec3 facing = Vec3.atLowerCornerOf(core.facing().getNormal());
            if (hull == null || hull.isRemoved()) return new LockCone(center, facing, range);
            var pose = hull.logicalPose();
            // Keep pitch as well as yaw so the cone stays fixed to the chassis.
            return new LockCone(pose.transformPosition(center), pose.transformNormal(facing).normalize(), range);
        }

        public boolean contains(Vec3 point) {
            return inCone(origin, forward, point, range);
        }
    }

    /** Includes big cannon shells, autocannon rounds and CBC fragment bursts. */
    public static boolean isCbcProjectile(Entity entity) {
        // The burst superclass belongs to RPL, which CBC supplies only at runtime.
        return entity instanceof AbstractCannonProjectile || CBCProjectileBurst.class.isInstance(entity);
    }

    public static boolean blacklisted(Entity entity) {
        return isCbcProjectile(entity) || entity.getType().is(BLACKLIST);
    }

    static boolean friendly(Entity entity, Player pilot, EngagementPolicy policy) {
        return friendly(entity, pilot, policy.allowsFriendly());
    }

    /** Use the server's friendly-fire preference even for contacts beyond weapon range. */
    public static boolean friendly(Entity entity, Player pilot, boolean allowFriendlyTargets) {
        return entity.isAlliedTo(pilot) || pilot.isAlliedTo(entity)
                || (!allowFriendlyTargets && entity instanceof LivingEntity living
                && TargetClassifier.classify(living) == TargetAffinity.FRIENDLY);
    }

    /** Marking does not require a lockable angle or distance. */
    static boolean isContact(Player pilot, Entity entity) {
        return !blacklisted(entity) && entity != pilot && entity != pilot.getVehicle() && !entity.isRemoved()
                && entity.isAlive() && !entity.isSpectator() && !entity.isInvisibleTo(pilot) && entity.level() == pilot.level();
    }

    /** Squared screen offset in focal-length units. Equal directions score equally at any range. */
    static double crosshairDistanceSq(Vec3 look, Vec3 offset) {
        double depth = look.dot(offset);
        if (depth <= 0) return Double.POSITIVE_INFINITY;
        return look.cross(offset).lengthSqr() / (depth * depth);
    }

    public static boolean inCone(Vec3 eye, Vec3 look, Vec3 point, double range) {
        return point.distanceToSqr(eye) <= range * range && inViewCone(eye, look, point);
    }

    /** The off-axis cue depends on direction alone. */
    public static boolean inViewCone(Vec3 eye, Vec3 look, Vec3 point) {
        Vec3 delta = point.subtract(eye);
        double distanceSq = delta.lengthSqr();
        return distanceSq > 1.0e-8
                && look.dot(delta) >= COS_HALF_ANGLE * Math.sqrt(distanceSq);
    }
}
