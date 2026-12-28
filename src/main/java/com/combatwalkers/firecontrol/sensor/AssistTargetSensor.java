package com.combatwalkers.firecontrol.sensor;

import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.firecontrol.compat.sablelife.SableLifeTargetSource;
import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ArmorStand;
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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side assist candidate sensor: vanilla living creatures, players,
 * other combat walkers (physical Sable hulls) and optional SableLife bodies.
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
        List<TargetObservation> result = new ArrayList<>();
        AABB search = AABB.ofSize(origin, range * 2.0D, range * 2.0D, range * 2.0D);

        for (LivingEntity living : level.getEntitiesOfClass(LivingEntity.class, search,
                entity -> isLivingCandidate(entity, pilotId))) {
            AssistTargetKind kind = kindFor(living);
            AssistTargetKey key = new AssistTargetKey(kind, living.getUUID());
            if (!policy.isEngageable(level, selfCore, pilotId, key)) {
                continue;
            }
            result.add(TargetObservation.of(
                    key, living.getBoundingBox(),
                    living.getType().getDescriptionId()));
        }

        collectCombatWalkers(level, selfCore, pilotId, search, result, policy);

        if (SableLifeTargetSource.isAvailable()) {
            for (TargetObservation observation : SableLifeTargetSource.collect(level, origin, range)) {
                if (policy.isEngageable(level, selfCore, pilotId, observation.key())) {
                    result.add(observation);
                }
            }
        }
        return result;
    }

    public static AssistTargetKind kindFor(LivingEntity living) {
        return living instanceof Player ? AssistTargetKind.PLAYER : AssistTargetKind.LIVING;
    }

    private static boolean isLivingCandidate(LivingEntity entity, @Nullable UUID pilotId) {
        if (entity.isRemoved() || !entity.isAlive() || entity.isSpectator() || !entity.isPickable()) {
            return false;
        }
        if (entity instanceof ArmorStand) {
            return false;
        }
        if (entity instanceof Player player && player.getUUID().equals(pilotId)) {
            return false;
        }
        if (entity.getVehicle() instanceof ControlChairSeatEntity) {
            return false;
        }
        return !SableLifeTargetSource.isAvailable()
                || !SableLifeTargetSource.isInternalEntity(entity);
    }

    private static void collectCombatWalkers(ServerLevel level, WalkerCoreBlockEntity selfCore,
                                             @Nullable UUID pilotId, AABB search,
                                             List<TargetObservation> out, EngagementPolicy policy) {
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        Set<UUID> seen = new HashSet<>();
        Set<BlockPos> seenCorePositions = new HashSet<>();
        for (SubLevel sub : container.getAllSubLevels()) {
            if (sub == null || sub.isRemoved()) {
                continue;
            }
            BlockPos corePos = WalkerTracker.coreOf(sub);
            if (corePos == null || !seenCorePositions.add(corePos)) {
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
                if (!policy.isEngageable(level, selfCore, pilotId, key)) {
                    continue;
                }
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
