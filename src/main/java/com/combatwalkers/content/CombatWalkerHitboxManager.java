package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.config.CombatWalkersConfig;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Owns the single server-only {@link CombatWalkerHitbox} of each live combat
 * walker. Driven from the walker core's own tick, so there is no global walker
 * scan. The proxy is created only in combat mode (not construction, not
 * destroyed) and removed with the walker.
 */
public final class CombatWalkerHitboxManager {
    /** How often (in ticks) a proxy looks for idle hostile mobs to offer itself to. */
    static final int AGGRO_INTERVAL_TICKS = 20;

    private static final Map<UUID, CombatWalkerHitbox> ACTIVE = new HashMap<>();

    private CombatWalkerHitboxManager() {
    }

    /**
     * Keeps the proxy of one walker in sync with its Sable body. Called once per
     * walker tick on the server thread.
     */
    public static void track(ServerSubLevel subLevel, WalkerCoreBlockEntity core,
                             @Nullable CombatWalkerState state) {
        if (!(core.getLevel() instanceof ServerLevel level)) {
            return;
        }
        UUID walkerId = core.walkerId();
        CombatWalkerHitbox proxy = ACTIVE.get(walkerId);
        if (proxy != null && (proxy.isRemoved() || proxy.level() != level)) {
            ACTIVE.remove(walkerId);
            proxy = null;
        }
        boolean live = state != null && !state.isDestroyed() && !state.isConstructionMode();
        if (!live) {
            if (proxy != null) {
                ACTIVE.remove(walkerId);
                if (!proxy.isRemoved()) {
                    proxy.discard();
                }
            }
            return;
        }
        // One box covers the whole walker: the core body plus every connected
        // body it loads (legs, arms, ...). This keeps ground mobs within melee
        // reach of the legs and lets area attacks hit any part through one proxy.
        BoundingBox3dc bounds = subLevel.boundingBox();
        if (bounds == null) {
            return;
        }
        double minX = bounds.minX();
        double minY = bounds.minY();
        double minZ = bounds.minZ();
        double maxX = bounds.maxX();
        double maxY = bounds.maxY();
        double maxZ = bounds.maxZ();
        Iterable<SubLevel> dependencies = core.sable$getLoadingDependencies();
        if (dependencies != null) {
            for (SubLevel dependency : dependencies) {
                if (dependency == null || dependency == subLevel || dependency.isRemoved()) {
                    continue;
                }
                BoundingBox3dc part = dependency.boundingBox();
                if (part == null) {
                    continue;
                }
                double pMinX = part.minX();
                double pMinY = part.minY();
                double pMinZ = part.minZ();
                double pMaxX = part.maxX();
                double pMaxY = part.maxY();
                double pMaxZ = part.maxZ();
                if (!finiteBox(pMinX, pMinY, pMinZ, pMaxX, pMaxY, pMaxZ)) {
                    continue;
                }
                minX = Math.min(minX, pMinX);
                minY = Math.min(minY, pMinY);
                minZ = Math.min(minZ, pMinZ);
                maxX = Math.max(maxX, pMaxX);
                maxY = Math.max(maxY, pMaxY);
                maxZ = Math.max(maxZ, pMaxZ);
            }
        }
        if (!finiteBox(minX, minY, minZ, maxX, maxY, maxZ)) {
            return;
        }
        double width = maxX - minX;
        double height = maxY - minY;
        double depth = maxZ - minZ;
        double centerX = (minX + maxX) * 0.5D;
        double centerZ = (minZ + maxZ) * 0.5D;

        if (proxy == null) {
            EntityType<CombatWalkerHitbox> type = ModRegistry.COMBAT_WALKER_HITBOX.get();
            CombatWalkerHitbox created = type.create(level);
            if (created == null) {
                return;
            }
            created.bind(walkerId, core);
            created.setBox(centerX, minY, centerZ, width, height, depth);
            if (!level.addFreshEntity(created)) {
                created.discard();
                return;
            }
            ACTIVE.put(walkerId, created);
            proxy = created;
        } else {
            proxy.bind(walkerId, core);
            proxy.setBox(centerX, minY, centerZ, width, height, depth);
        }

        long gameTime = level.getGameTime();
        int stagger = walkerId.hashCode() & (AGGRO_INTERVAL_TICKS - 1);
        if ((gameTime & (AGGRO_INTERVAL_TICKS - 1)) == stagger) {
            offerAggro(level, proxy, gameTime);
        }
    }

    /** Removes the proxy of one walker, if any. */
    public static void remove(WalkerCoreBlockEntity core) {
        if (core == null) {
            return;
        }
        CombatWalkerHitbox proxy = ACTIVE.remove(core.walkerId());
        if (proxy != null && !proxy.isRemoved()) {
            proxy.discard();
        }
    }

    /** Drops every proxy that lives in {@code level} (level unload). */
    public static void clearLevel(ServerLevel level) {
        ACTIVE.values().removeIf(proxy -> {
            if (proxy.level() == level) {
                if (!proxy.isRemoved()) {
                    proxy.discard();
                }
                return true;
            }
            return proxy.isRemoved();
        });
    }

    /** Drops every proxy (server stopping). */
    public static void clearAll() {
        for (CombatWalkerHitbox proxy : ACTIVE.values()) {
            if (!proxy.isRemoved()) {
                proxy.discard();
            }
        }
        ACTIVE.clear();
    }

    @Nullable
    public static CombatWalkerHitbox proxyFor(UUID walkerId) {
        CombatWalkerHitbox proxy = ACTIVE.get(walkerId);
        return proxy != null && !proxy.isRemoved() ? proxy : null;
    }

    /** True when {@code level} currently has at least one live walker proxy. */
    public static boolean hasActiveIn(ServerLevel level) {
        for (CombatWalkerHitbox proxy : ACTIVE.values()) {
            if (!proxy.isRemoved() && proxy.level() == level) {
                return true;
            }
        }
        return false;
    }

    /** Live proxies whose proxy entity lives in {@code level}; read-only snapshot. */
    public static List<CombatWalkerHitbox> activeIn(ServerLevel level) {
        List<CombatWalkerHitbox> proxies = new ArrayList<>();
        for (CombatWalkerHitbox proxy : ACTIVE.values()) {
            if (!proxy.isRemoved() && proxy.level() == level) {
                proxies.add(proxy);
            }
        }
        return proxies;
    }

    /**
     * World-space bounding boxes of every physical body belonging to the walker
     * (the core sub-level plus each body it loads: legs, arms, carried parts).
     * Exposed for the fast-projectile sweep, which tests each tight body box
     * instead of the loose union bounding box of the hitbox proxy.
     */
    public static List<AABB> bodyBoxes(@Nullable SubLevel hull, WalkerCoreBlockEntity core) {
        List<AABB> boxes = new ArrayList<>();
        if (core == null) {
            return boxes;
        }
        if (hull != null) {
            addBodyBox(boxes, hull.boundingBox());
        }
        Iterable<SubLevel> dependencies = core.sable$getLoadingDependencies();
        if (dependencies != null) {
            for (SubLevel dependency : dependencies) {
                if (dependency != null && dependency != hull) {
                    addBodyBox(boxes, dependency.boundingBox());
                }
            }
        }
        return boxes;
    }

    /**
     * Adds the active walker proxies of {@code level} to a projectile entity
     * query. Vanilla's section-based entity lookup only visits sections
     * overlapping the query AABB, so a proxy whose oversized bounding box
     * reaches a part far away from the proxy's position section (the upper
     * hull, an arm, a leg) would otherwise never be returned. The proxy is
     * tested with the same predicate and swept-ray clip as any other entity,
     * and only replaces the current result when it is strictly nearer.
     */
    @Nullable
    public static EntityHitResult includeProxiesInProjectileQuery(ServerLevel level, @Nullable Entity projectile,
                                                                  Vec3 start, Vec3 end, AABB searchBox,
                                                                  @Nullable Predicate<Entity> predicate, float margin,
                                                                  @Nullable EntityHitResult current) {
        EntityHitResult best = current;
        double bestDistance = current == null ? Double.MAX_VALUE : start.distanceToSqr(current.getLocation());
        for (CombatWalkerHitbox proxy : activeIn(level)) {
            if (proxy == projectile || proxy.isRemoved() || !proxy.isAlive()) {
                continue;
            }
            if (!searchBox.intersects(proxy.getBoundingBox())) {
                continue;
            }
            if (predicate != null && !predicate.test(proxy)) {
                continue;
            }
            Optional<Vec3> clip = proxy.getBoundingBox().inflate(margin).clip(start, end);
            if (clip.isEmpty()) {
                continue;
            }
            double distance = start.distanceToSqr(clip.get());
            if (distance < bestDistance) {
                bestDistance = distance;
                best = new EntityHitResult(proxy, clip.get());
            }
        }
        return best;
    }

    private static void addBodyBox(List<AABB> boxes, @Nullable BoundingBox3dc bounds) {
        if (bounds == null) {
            return;
        }
        if (!finiteBox(bounds.minX(), bounds.minY(), bounds.minZ(),
                bounds.maxX(), bounds.maxY(), bounds.maxZ())) {
            return;
        }
        boxes.add(new AABB(bounds.minX(), bounds.minY(), bounds.minZ(),
                bounds.maxX(), bounds.maxY(), bounds.maxZ()));
    }

    /**
     * Offers the proxy to idle hostile mobs in range. Runs once per second per
     * walker (staggered), never every tick.
     */
    private static void offerAggro(ServerLevel level, CombatWalkerHitbox proxy, long gameTime) {
        if (!CombatWalkersConfig.HOSTILE_MOBS_TARGET_WALKERS.get()) {
            return;
        }
        AABB search = proxy.getBoundingBox().inflate(CombatWalkerHitboxTargetGoal.MAX_RANGE);
        List<Mob> mobs = level.getEntitiesOfClass(Mob.class, search, mob ->
                mob != proxy && !(mob instanceof CombatWalkerHitbox)
                        && CombatWalkerHitboxTargetGoal.idle(mob)
                        && CombatWalkerHitboxTargetGoal.eligible(mob)
                        && CombatWalkerHitboxTargetGoal.inRange(mob, proxy));
        for (Mob mob : mobs) {
            if (!CombatWalkerHitboxTargetGoal.canTarget(mob, proxy)) {
                continue;
            }
            CombatWalkerHitboxTargetGoal goal = findGoal(mob);
            if (goal == null) {
                goal = new CombatWalkerHitboxTargetGoal(mob);
                mob.targetSelector.addGoal(Integer.MAX_VALUE - 1, goal);
            }
            goal.offer(proxy, gameTime);
        }
    }

    @Nullable
    private static CombatWalkerHitboxTargetGoal findGoal(Mob mob) {
        for (WrappedGoal wrapped : mob.targetSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof CombatWalkerHitboxTargetGoal goal) {
                return goal;
            }
        }
        return null;
    }

    private static boolean finiteBox(double minX, double minY, double minZ,
                                     double maxX, double maxY, double maxZ) {
        return Double.isFinite(minX) && Double.isFinite(minY) && Double.isFinite(minZ)
                && Double.isFinite(maxX) && Double.isFinite(maxY) && Double.isFinite(maxZ)
                && maxX > minX && maxY > minY && maxZ > minZ;
    }
}
