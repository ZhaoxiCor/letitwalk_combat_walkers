package com.combatwalkers.firecontrol.sensor;

import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerHitbox;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.firecontrol.compat.sablelife.SableLifeTargetSource;
import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import com.combatwalkers.iff.IffService;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side assist candidate sensor: vanilla living creatures, players,
 * other combat walkers, ordinary Sable structures and optional SableLife bodies.
 */
public final class AssistTargetSensor {
    private AssistTargetSensor() {
    }

    public static List<TargetObservation> collect(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                                  Vec3 origin, @Nullable UUID pilotId, double range) {
        return collect(level, selfCore, origin, pilotId, range, EngagementPolicy.fromConfig());
    }

    /**
     * Collects candidates that the supplied targeting policy allows. Used by
     * both crosshair aim assist and autonomous turret scanning so the two
     * systems share exactly one lock whitelist.
     */
    public static List<TargetObservation> collect(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                                  Vec3 origin, @Nullable UUID pilotId, double range,
                                                  EngagementPolicy policy) {
        TargetCandidates candidates = new TargetCandidates(level, selfCore, policy);
        candidates.include(origin, range);
        return candidates.observations(origin, range, pilotId);
    }

    static void collectRaw(ServerLevel level, WalkerCoreBlockEntity selfCore, AABB search,
                           Iterable<? extends Entity> entities, List<TargetObservation> result,
                           EngagementPolicy policy) {
        // EngagementPolicy checks living eligibility (including seats and hitbox proxies) per pilot.
        for (Entity entity : entities) {
            if (entity instanceof CombatWalkerHitbox) {
                // Own damage receiver, not a creature. Other walkers are emitted
                // below as COMBAT_WALKER cores only when the policy allows them.
                continue;
            }
            if (entity instanceof LivingEntity living && search.intersects(living.getBoundingBox())) {
                AssistTargetKey key = new AssistTargetKey(kindFor(living), living.getUUID());
                result.add(TargetObservation.of(key, living.getBoundingBox(), living.getType().getDescriptionId()));
            }
        }
        if (policy.allowsCombatWalkers()) {
            collectCombatWalkers(level, selfCore, search, result);
        }
        collectStructures(level, search, result);
        if (SableLifeTargetSource.isAvailable()) {
            result.addAll(SableLifeTargetSource.collect(level, search));
        }
    }

    /** One contact per connected structure. Walker and SableLife owners have their own sources. */
    private static void collectStructures(ServerLevel level, AABB search, List<TargetObservation> out) {
        var container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        for (Set<UUID> members : IffService.structures(level)) {
            AABB bounds = null;
            for (UUID id : members) {
                if (!(container.getSubLevel(id) instanceof ServerSubLevel body) || body.isRemoved()) continue;
                AABB box = body.boundingBox().toMojang();
                if (!finite(box.getCenter())) continue;
                bounds = bounds == null ? box : bounds.minmax(box);
            }
            if (bounds != null && search.intersects(bounds)) {
                var key = new AssistTargetKey(AssistTargetKind.SABLE, members.iterator().next());
                out.add(TargetObservation.of(key, bounds, "hud.letitwalk_combat_walkers.target.sable"));
            }
        }
    }

    public static AssistTargetKind kindFor(LivingEntity living) {
        return living instanceof Player ? AssistTargetKind.PLAYER : AssistTargetKind.LIVING;
    }

    private static void collectCombatWalkers(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                             AABB search, List<TargetObservation> out) {
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        Set<UUID> seen = new HashSet<>();
        for (var entry : SubLevelIndex.walkers(level, container).entrySet()) {
            BlockPos corePos = entry.getKey();
            SubLevel sub = container.getSubLevel(entry.getValue());
            if (sub == null || sub.isRemoved()) {
                continue;
            }
            WalkerCoreBlockEntity other = WalkerCoreBlockEntity.at(level, corePos);
            if (other == null || other == selfCore || other.isRemoved()
                    || other.walkerId().equals(selfCore.walkerId()) || !seen.add(other.walkerId())) {
                continue;
            }
            if (!(other instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
                continue;
            }
            CombatWalkerState state = access.getCombatWalkerState();
            if (state == null || state.isDestroyed()) {
                continue;
            }
            AABB bounds = worldBounds(sub, corePos);
            if (bounds != null && bounds.intersects(search)) {
                AssistTargetKey key = new AssistTargetKey(AssistTargetKind.COMBAT_WALKER, other.walkerId());
                out.add(TargetObservation.of(key, bounds,
                        "hud.letitwalk_combat_walkers.target.combat_walker"));
            }
        }
    }

    @Nullable
    private static AABB worldBounds(SubLevel sub, BlockPos fallbackCorePos) {
        BoundingBox3ic box = sub.getPlot().getBoundingBox();
        if (box == null) {
            Vec3 center = sub.logicalPose().transformPosition(Vec3.atCenterOf(fallbackCorePos));
            return finite(center) ? AABB.ofSize(center, 1.0D, 1.0D, 1.0D) : null;
        }
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;
        for (int x : new int[]{box.minX(), box.maxX() + 1}) {
            for (int y : new int[]{box.minY(), box.maxY() + 1}) {
                for (int z : new int[]{box.minZ(), box.maxZ() + 1}) {
                    Vec3 point = sub.logicalPose().transformPosition(new Vec3(x, y, z));
                    if (!finite(point)) {
                        return null;
                    }
                    minX = Math.min(minX, point.x);
                    minY = Math.min(minY, point.y);
                    minZ = Math.min(minZ, point.z);
                    maxX = Math.max(maxX, point.x);
                    maxY = Math.max(maxY, point.y);
                    maxZ = Math.max(maxZ, point.z);
                }
            }
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * Returns the visible aim point (the target's own surface for physical
     * block bodies, otherwise its centre), or null when a foreign block
     * occludes it. The piloted walker's own Sable sub-levels are ignored.
     */
    @Nullable
    public static Vec3 visiblePoint(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                    Vec3 origin, TargetObservation observation) {
        Vec3 center = observation.center();
        Vec3 delta = center.subtract(origin);
        if (delta.lengthSqr() < 1.0E-8D) {
            return center;
        }
        Vec3 end = origin.add(delta);
        ClipContext context = new ClipContext(origin, end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty());
        Set<UUID> ownSubLevels = WalkerBodyFilter.subLevelIds(selfCore);
        if (!ownSubLevels.isEmpty() && context instanceof ClipContextExtension extension) {
            extension.sable$setSubLevelIgnoring(sub -> ownSubLevels.contains(sub.getUniqueId()));
        }
        HitResult hit = WalkerBodyFilter.toWorldHit(level, level.clip(context));
        if (hit.getType() == HitResult.Type.BLOCK && hit instanceof BlockHitResult blockHit) {
            Vec3 point = blockHit.getLocation();
            return observation.bounds().inflate(0.35D).contains(point) ? point : null;
        }
        return center;
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
}
