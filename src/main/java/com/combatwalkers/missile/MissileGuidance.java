package com.combatwalkers.missile;

import com.combatwalkers.iff.IffService;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.munitions.big_cannon.he_shell.HEShellProjectile;

import java.util.function.Supplier;

/** Server-side target binding and steering for guided CBC HE shells. */
public final class MissileGuidance {
    private static final String TARGET_KEY = "combatwalkers_missile_target";
    private static final String LAUNCH_TICK_KEY = "combatwalkers_missile_launch_tick";
    private static final ThreadLocal<LaunchContext> ACTIVE_LAUNCH = new ThreadLocal<>();

    private MissileGuidance() {
    }

    /**
     * Associates accepted projectile additions made synchronously by {@code fire} with a target.
     * Nested calls restore their parent context, and exceptions always clear the active context.
     */
    public static <T> T withTarget(@Nullable MissileTarget target, Supplier<T> fire) {
        return withTarget(target, null, fire);
    }

    /** The attacker's IFF comes from its core or autonomous computer, never the moving shell. */
    public static <T> T withTarget(@Nullable MissileTarget target, @Nullable BlockPos attacker, Supplier<T> fire) {
        LaunchContext previous = ACTIVE_LAUNCH.get();
        ACTIVE_LAUNCH.set(new LaunchContext(target, attacker));
        try {
            return fire.get();
        } finally {
            if (previous == null) ACTIVE_LAUNCH.remove();
            else ACTIVE_LAUNCH.set(previous);
        }
    }

    /** Called only after CBC's addFreshEntity returned true. */
    public static void onAcceptedEntityAdd(Entity entity) {
        LaunchContext context = ACTIVE_LAUNCH.get();
        if (context == null || context.target == null || !(entity instanceof HEShellProjectile shell)
                || !(shell instanceof GuidanceFuzeAccessor accessor)) return;
        if (!context.target.isValid() || !context.target.isIn(shell.level())) return;
        Entity entityTarget = context.target.entity();
        if (entityTarget != null && MissileTargets.blacklisted(entityTarget)) return;
        if (!(accessor.cbw$getFuze().getItem() instanceof GuidanceFuzeItem)) return;

        // NeoForge persists this compound with the entity; steering remains server authoritative.
        CompoundTag savedTarget = new CompoundTag();
        context.target.save(savedTarget);
        shell.getPersistentData().put(TARGET_KEY, savedTarget);
        Vec3 velocity = shell.getDeltaMovement();
        if (velocity.lengthSqr() > 1.0e-10) {
            shell.setDeltaMovement(velocity.normalize().scale(MissileSettings.speed(shell.level())));
            shell.hasImpulse = true;
            if (shell.level() instanceof ServerLevel level) {
                MissileThreats.incoming(level, context.target, shell);
                var member = context.target.memberId();
                if (context.attacker != null && member != null) IffService.onLaunch(level, context.attacker, member);
            }
        }
    }

    /** Keep the clock independent of target binding, including after a lost track or chunk reload. */
    public static boolean expired(HEShellProjectile shell, ServerLevel level) {
        CompoundTag data = shell.getPersistentData();
        long now = level.getGameTime();
        if (!data.contains(LAUNCH_TICK_KEY, Tag.TAG_LONG)) {
            data.putLong(LAUNCH_TICK_KEY, now);
            return false;
        }
        return now - data.getLong(LAUNCH_TICK_KEY) >= MissileSettings.lifetimeTicks(level);
    }

    /** Only guided HE needs persistent data or server-side steering. */
    public static void tick(Entity projectile) {
        if (!(projectile instanceof HEShellProjectile) || !(projectile.level() instanceof ServerLevel level)
                || !projectile.isAlive() || !(projectile instanceof GuidanceFuzeAccessor accessor)
                || !(accessor.cbw$getFuze().getItem() instanceof GuidanceFuzeItem fuze)) return;
        MissileTarget target = target(projectile);
        if (target == null || target.entity() == projectile) {
            // Leave a tombstone for the proximity fuze. A lost track must not
            // turn an already launched missile into a scan for arbitrary targets.
            CompoundTag data = projectile.getPersistentData();
            if (data.contains(TARGET_KEY, Tag.TAG_COMPOUND) && !data.getCompound(TARGET_KEY).isEmpty()) {
                data.put(TARGET_KEY, new CompoundTag());
            }
            return;
        }

        double speed = MissileSettings.speed(level);
        if (!(speed > 1.0e-4) || !Double.isFinite(speed)) return;
        Vec3 current = projectile.getDeltaMovement();
        if (current.lengthSqr() < 1.0e-10) return;
        Vec3 targetCenter = target.center();
        Vec3 aim = targetCenter.subtract(projectile.position());
        if (aim.lengthSqr() < 1.0e-10) return;

        Vec3 next;
        if (fuze.highPerformance()) {
            Vec3 pn = proportionalNavigation(current, aim, target.velocity(), 4.0, speed, speed * 0.35);
            next = pn == null ? null : limitedTurn(current, pn, Math.toRadians(5.0), speed);
        } else {
            next = limitedTurn(current, aim, Math.toRadians(3.0), speed);
        }
        if (next != null && isFinite(next)) {
            projectile.setDeltaMovement(next);
            projectile.hasImpulse = true;
            MissileThreats.incoming(level, target, projectile);
        }
    }

    /** Turns a velocity toward a desired direction by at most the given angle, at fixed speed. */
    @Nullable
    public static Vec3 limitedTurn(Vec3 velocity, Vec3 desiredDirection, double maxTurnRadians, double speed) {
        if (!isFinite(velocity) || !isFinite(desiredDirection) || !Double.isFinite(maxTurnRadians)
                || !Double.isFinite(speed) || velocity.lengthSqr() < 1.0e-12 || desiredDirection.lengthSqr() < 1.0e-12
                || speed <= 0) return null;
        Vec3 from = velocity.normalize();
        Vec3 to = desiredDirection.normalize();
        double angle = Math.acos(clamp(from.dot(to), -1, 1));
        double step = Math.min(Math.max(0, maxTurnRadians), angle);
        if (step >= angle - 1.0e-9) return to.scale(speed);
        Vec3 axis = from.cross(to);
        if (axis.lengthSqr() < 1.0e-12) {
            axis = Math.abs(from.y) < 0.9 ? from.cross(new Vec3(0, 1, 0)) : from.cross(new Vec3(1, 0, 0));
        }
        return rotate(from, axis.normalize(), step).scale(speed);
    }

    /** One-tick proportional-navigation step with bounded acceleration and fixed nominal speed. */
    @Nullable
    public static Vec3 proportionalNavigation(Vec3 velocity, Vec3 relativePosition, Vec3 targetVelocity,
                                               double navigationConstant, double speed, double maxAcceleration) {
        if (!isFinite(velocity) || !isFinite(relativePosition) || !isFinite(targetVelocity)
                || !Double.isFinite(navigationConstant) || !Double.isFinite(speed)
                || !Double.isFinite(maxAcceleration) || velocity.lengthSqr() < 1.0e-12
                || relativePosition.lengthSqr() < 1.0e-12 || speed <= 0 || maxAcceleration < 0) return null;
        Vec3 relativeVelocity = targetVelocity.subtract(velocity);
        double range = relativePosition.length();
        double closing = Math.max(0, -relativePosition.dot(relativeVelocity) / range);
        Vec3 losRate = relativePosition.cross(relativeVelocity).scale(1.0 / (range * range));
        Vec3 acceleration = losRate.cross(velocity.normalize()).scale(Math.max(0, navigationConstant) * closing);
        double magnitude = acceleration.length();
        if (!Double.isFinite(magnitude)) return null;
        if (magnitude > maxAcceleration && magnitude > 0) acceleration = acceleration.scale(maxAcceleration / magnitude);
        Vec3 steered = velocity.add(acceleration);
        if (steered.lengthSqr() < 1.0e-12) steered = relativePosition;
        return steered.normalize().scale(speed);
    }

    /** Resolves the currently bound target on the server; returns null for missing or stale bindings. */
    @Nullable
    public static MissileTarget target(Entity projectile) {
        CompoundTag data = projectile.getPersistentData();
        if (!data.contains(TARGET_KEY, Tag.TAG_COMPOUND)) return null;
        MissileTarget target = MissileTarget.load(projectile.level(), data.getCompound(TARGET_KEY));
        if (target == null || !target.isValid() || !target.isIn(projectile.level())
                || (target.entity() != null && MissileTargets.blacklisted(target.entity()))) return null;
        return target;
    }

    /** True when this projectile was assigned a target, even if that target has since gone stale. */
    public static boolean hasBinding(Entity projectile) {
        return projectile.getPersistentData().contains(TARGET_KEY, Tag.TAG_COMPOUND);
    }

    private static Vec3 rotate(Vec3 v, Vec3 axis, double angle) {
        double c = Math.cos(angle), s = Math.sin(angle);
        return v.scale(c).add(axis.cross(v).scale(s)).add(axis.scale(axis.dot(v) * (1 - c)));
    }

    private static boolean isFinite(Vec3 v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private record LaunchContext(@Nullable MissileTarget target, @Nullable BlockPos attacker) {}
}
