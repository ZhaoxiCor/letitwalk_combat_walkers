package com.combatwalkers.content;

import com.combatwalkers.config.CombatWalkersConfig;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Fast-projectile sweep: a generic safety net for projectiles whose own tick
 * moves them across a live combat walker without reporting a hit through any
 * of the other channels (hitbox proxy entity, explosion event, block-change
 * guard). Common causes are discrete point-in-time collision checks and
 * modded raycasts that do not see Sable sub-level blocks.
 *
 * <p>How it works: at the start of every projectile tick the mixin records its
 * position. At the end of the level tick, for every live walker in that level,
 * each recorded projectile's swept segment (tick start to current position) is
 * tested against the walker's physical body boxes. Only a true one-tick tunnel
 * counts: the segment must start and end outside every body box yet pass
 * through one. Projectiles that are still approaching or inside the walker are
 * left to the ordinary per-tick channels, so a slow shell crossing the hull
 * over several ticks is never billed repeatedly. A tunnel settles one hit
 * through {@link CombatWalkerDamage} with {@link CombatWalkerHitType#PROJECTILE}
 * and the projectile itself as the direct entity, at most once per projectile
 * per walker.</p>
 *
 * <p>Double-charging rules: the sweep only fires when the walker has not
 * already settled a hit in this tick from a channel that could belong to the
 * same shot: the same projectile UUID through the proxy entity, an
 * {@code EXPLOSION}, or a {@code BLOCK} fallback. A projectile that the sweep
 * settled itself is deduplicated by its UUID for the rest of the tick.</p>
 *
 * <p>Damage value: projectiles whose class exposes a numeric damage getter or
 * field ({@code getBaseDamage()}, {@code getDamage()}, {@code damage},
 * {@code baseDamage}, ...) are billed with that value, resolved once per class
 * through a {@link ClassValue}. Everything else uses
 * {@code projectileSweep.fallbackDamage}. The damage source is the level's
 * {@code thrown(projectile, owner)} source; the hit context carries the
 * projectile and its owner.</p>
 */
public final class CombatWalkerProjectileSweep {
    /** Projectile tick start positions for the current tick, per server level. */
    private static final Map<ServerLevel, Map<Projectile, Vec3>> PENDING = new IdentityHashMap<>();

    /** How long a projectile is remembered as already billed against a walker. */
    private static final long ACCOUNTED_TICKS = 100L;

    /** Walkers a projectile has already been billed against (sweep or its own channels for a crossing tick). */
    private static final Map<UUID, Accounted> ACCOUNTED = new java.util.HashMap<>();

    private static final class Accounted {
        private final Set<UUID> walkers = new HashSet<>();
        private long lastTick;
    }

    private static final ClassValue<Optional<Accessor>> DAMAGE_ACCESSOR = new ClassValue<>() {
        @Override
        protected Optional<Accessor> computeValue(Class<?> type) {
            return Optional.ofNullable(findAccessor(type));
        }
    };

    private static final List<String> DAMAGE_METHODS = List.of(
            "getBaseDamage", "getDamage", "getEntityDamage", "getProjectileDamage", "damage");
    private static final List<String> DAMAGE_FIELDS = List.of("damage", "baseDamage", "projectileDamage");

    private CombatWalkerProjectileSweep() {
    }

    /**
     * Called at the head of a projectile tick (via the entity base-tick mixin).
     * Positions are remembered only while the level has a live walker proxy.
     */
    public static void recordStart(Projectile projectile) {
        if (projectile == null || !(projectile.level() instanceof ServerLevel level)) {
            return;
        }
        if (!CombatWalkerHitboxManager.hasActiveIn(level)) {
            return;
        }
        PENDING.computeIfAbsent(level, ignored -> new IdentityHashMap<>()).put(projectile, projectile.position());
    }

    /**
     * Resolves the sweeps recorded during this level tick. Called once per
     * server level at the end of its tick, after every entity has ticked.
     *
     * @return number of projectile hits settled by the sweep
     */
    public static int resolveLevel(ServerLevel level) {
        long gameTime = level.getGameTime();
        ACCOUNTED.values().removeIf(entry -> gameTime - entry.lastTick > ACCOUNTED_TICKS);
        Map<Projectile, Vec3> starts = PENDING.remove(level);
        if (starts == null || starts.isEmpty()) {
            return 0;
        }
        List<CombatWalkerHitbox> proxies = CombatWalkerHitboxManager.activeIn(level);
        if (proxies.isEmpty()) {
            return 0;
        }
        int settled = 0;
        for (CombatWalkerHitbox proxy : proxies) {
            WalkerCoreBlockEntity core = proxy.boundCore();
            UUID walkerId = proxy.walkerId();
            if (core == null || walkerId == null) {
                continue;
            }
            SubLevel hull = Sable.HELPER.getContaining(level, core.getBlockPos());
            List<AABB> boxes = CombatWalkerHitboxManager.bodyBoxes(hull, core);
            if (boxes.isEmpty()) {
                boxes = List.of(proxy.getBoundingBox());
            }
            for (Map.Entry<Projectile, Vec3> entry : starts.entrySet()) {
                Projectile projectile = entry.getKey();
                if (projectile.isRemoved() || projectile.level() != level) {
                    continue;
                }
                if (alreadyAccounted(projectile.getUUID(), walkerId)) {
                    continue;
                }
                Vec3 from = entry.getValue();
                Vec3 to = projectile.position();
                if (from.distanceToSqr(to) < 1.0E-8D) {
                    continue;
                }
                Vec3 hitPosition = tunnelEntry(boxes, from, to);
                if (hitPosition == null) {
                    continue;
                }
                boolean alreadyHitThisTick = CombatWalkerHitDedup.shared().hasCollapsed(
                                walkerId, gameTime, CombatWalkerHitType.EXPLOSION)
                        || CombatWalkerHitDedup.shared().hasCollapsed(
                                walkerId, gameTime, CombatWalkerHitType.BLOCK)
                        || CombatWalkerHitDedup.shared().has(walkerId, gameTime,
                                CombatWalkerHitType.PROJECTILE, projectile.getUUID(),
                                projectile.getOwner() == null ? null : projectile.getOwner().getUUID(), null);
                if (alreadyHitThisTick) {
                    markAccounted(projectile.getUUID(), walkerId, gameTime);
                    continue;
                }
                boolean hit = settle(level, core, walkerId, projectile, hitPosition, gameTime);
                markAccounted(projectile.getUUID(), walkerId, gameTime);
                if (hit) {
                    settled++;
                }
            }
        }
        return settled;
    }

    private static boolean alreadyAccounted(UUID projectileId, UUID walkerId) {
        Accounted entry = ACCOUNTED.get(projectileId);
        return entry != null && entry.walkers.contains(walkerId);
    }

    private static void markAccounted(UUID projectileId, UUID walkerId, long gameTime) {
        Accounted entry = ACCOUNTED.computeIfAbsent(projectileId, ignored -> new Accounted());
        entry.walkers.add(walkerId);
        entry.lastTick = gameTime;
    }

    /**
     * Entry point of a true one-tick tunnel: the segment starts and ends
     * outside every body box and passes through at least one. Returns null
     * when the projectile starts or ends inside any body box.
     */
    @Nullable
    private static Vec3 tunnelEntry(List<AABB> boxes, Vec3 from, Vec3 to) {
        for (AABB box : boxes) {
            if (box.contains(from) || box.contains(to)) {
                return null;
            }
        }
        for (AABB box : boxes) {
            Vec3 entry = segmentEntry(box, from, to);
            if (entry != null) {
                return entry;
            }
        }
        return null;
    }

    /** Forgets pending start positions of one level (unload). */
    public static void clearLevel(ServerLevel level) {
        PENDING.remove(level);
    }

    /** Forgets every pending start position (server stop). */
    public static void clearAll() {
        PENDING.clear();
        ACCOUNTED.clear();
    }

    private static boolean settle(ServerLevel level, WalkerCoreBlockEntity core, UUID walkerId,
                                  Projectile projectile, Vec3 hitPosition, long gameTime) {
        CombatWalkerHitDedup dedup = CombatWalkerHitDedup.shared();
        if (dedup.hasCollapsed(walkerId, gameTime, CombatWalkerHitType.EXPLOSION)
                || dedup.hasCollapsed(walkerId, gameTime, CombatWalkerHitType.BLOCK)) {
            return false;
        }
        UUID projectileId = projectile.getUUID();
        Entity owner = projectile.getOwner();
        UUID ownerId = owner != null ? owner.getUUID() : null;
        if (dedup.has(walkerId, gameTime, CombatWalkerHitType.PROJECTILE, projectileId, ownerId, null)) {
            return false;
        }
        float amount = resolveDamage(projectile);
        if (!(amount > 0.0F)) {
            amount = ((Number) CombatWalkersConfig.PROJECTILE_SWEEP_FALLBACK_DAMAGE.get()).floatValue();
        }
        if (!Float.isFinite(amount) || amount <= 0.0F) {
            return false;
        }
        DamageSource source = level.damageSources().thrown(projectile, owner);
        CombatWalkerHit hit = CombatWalkerHit.projectile(projectile, owner, hitPosition, null, null);
        return CombatWalkerDamage.hurt(core, amount, source, hit);
    }

    /**
     * Damage value read from the projectile's own class, or 0 when the class
     * exposes no readable numeric damage accessor.
     */
    public static float resolveDamage(Projectile projectile) {
        if (projectile == null) {
            return 0.0F;
        }
        Accessor accessor = DAMAGE_ACCESSOR.get(projectile.getClass()).orElse(null);
        if (accessor == null) {
            return 0.0F;
        }
        try {
            float value = accessor.read(projectile);
            return Float.isFinite(value) && value > 0.0F ? value : 0.0F;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return 0.0F;
        }
    }

    /**
     * Earliest point where the segment {@code from -> to} enters {@code box},
     * or null when it does not intersect. A segment starting inside the box
     * enters at {@code from}.
     */
    @Nullable
    public static Vec3 segmentEntry(AABB box, Vec3 from, Vec3 to) {
        if (box.contains(from)) {
            return from;
        }
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double[] tNear = {0.0D, 0.0D, 0.0D};
        double[] tFar = {1.0D, 1.0D, 1.0D};
        if (!slab(from.x, dx, box.minX, box.maxX, tNear, tFar, 0)
                || !slab(from.y, dy, box.minY, box.maxY, tNear, tFar, 1)
                || !slab(from.z, dz, box.minZ, box.maxZ, tNear, tFar, 2)) {
            return null;
        }
        double tMin = Math.max(tNear[0], Math.max(tNear[1], tNear[2]));
        double tMax = Math.min(tFar[0], Math.min(tFar[1], tFar[2]));
        if (tMin > tMax || tMax < 0.0D || tMin > 1.0D) {
            return null;
        }
        double t = Math.max(tMin, 0.0D);
        return new Vec3(from.x + dx * t, from.y + dy * t, from.z + dz * t);
    }

    private static boolean slab(double from, double delta, double min, double max,
                                double[] tNear, double[] tFar, int axis) {
        if (Math.abs(delta) < 1.0E-12D) {
            return from >= min && from <= max;
        }
        double a = (min - from) / delta;
        double b = (max - from) / delta;
        tNear[axis] = Math.min(a, b);
        tFar[axis] = Math.max(a, b);
        return true;
    }

    @Nullable
    private static Accessor findAccessor(Class<?> type) {
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (String name : DAMAGE_METHODS) {
                try {
                    Method method = current.getDeclaredMethod(name);
                    if (method.getParameterCount() == 0 && isNumeric(method.getReturnType())) {
                        method.setAccessible(true);
                        return new Accessor(method, null);
                    }
                } catch (NoSuchMethodException ignored) {
                    // try next name
                } catch (RuntimeException ignored) {
                    // inaccessible; try the next candidate
                }
            }
        }
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (String name : DAMAGE_FIELDS) {
                try {
                    Field field = current.getDeclaredField(name);
                    if (!java.lang.reflect.Modifier.isStatic(field.getModifiers()) && isNumeric(field.getType())) {
                        field.setAccessible(true);
                        return new Accessor(null, field);
                    }
                } catch (NoSuchFieldException ignored) {
                    // try next name
                } catch (RuntimeException ignored) {
                    // inaccessible; try the next candidate
                }
            }
        }
        return null;
    }

    private static boolean isNumeric(Class<?> type) {
        return type == float.class || type == double.class || type == int.class || type == long.class
                || Number.class.isAssignableFrom(type);
    }

    private record Accessor(@Nullable Method method, @Nullable Field field) {
        float read(Object target) throws ReflectiveOperationException {
            Object value = method != null ? method.invoke(target) : field.get(target);
            return value instanceof Number number ? number.floatValue() : 0.0F;
        }
    }
}
