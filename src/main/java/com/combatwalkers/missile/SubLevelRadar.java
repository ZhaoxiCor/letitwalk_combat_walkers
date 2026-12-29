package com.combatwalkers.missile;

import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import com.combatwalkers.missile.SubLevelGroups.Group;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One cockpit contact per connected component, with a point on a visible member. */
final class SubLevelRadar {
    private record Echo(Group group, SubLevelContact contact) {}
    private final Map<Integer, Echo> echoes = new HashMap<>();
    private Set<UUID> own = Set.of();
    private int nextId = -1;

    void clear() {
        echoes.clear();
        own = Set.of();
    }

    List<SubLevelContact> contacts(List<Integer> candidates) {
        return candidates.stream().filter(id -> id < 0).map(echoes::get)
                .filter(java.util.Objects::nonNull).map(Echo::contact).toList();
    }

    void scan(ServerPlayer pilot, WalkerCoreBlockEntity core, EngagementPolicy policy, double range,
              Map<Integer, Vec3> points, Set<Integer> reserved) {
        ServerLevel level = pilot.serverLevel();
        var container = SubLevelContainer.getContainer(level);
        Map<UUID, SubLevelContact> previous = new HashMap<>();
        for (Echo echo : echoes.values()) previous.put(echo.contact().member(), echo.contact());
        clear();
        if (container == null) return;

        List<Group> groups = SubLevelGroups.scan(level, container);
        own = WalkerBodyFilter.subLevelIds(core);
        for (Group group : groups) {
            if (!Collections.disjoint(own, group.members())) own.addAll(group.members());
        }
        for (Group group : groups) {
            if (!Collections.disjoint(own, group.members())) continue;
            // A split retains progress on the part actually under the reticle. When
            // joining two targets, keep just one reservation, preferring a tracked part.
            SubLevelContact old = null;
            for (UUID member : group.members()) {
                SubLevelContact prior = previous.get(member);
                if (prior == null) continue;
                old = prior;
                if (reserved.contains(prior.id())) break;
            }
            int id = old != null ? old.id() : nextId;
            // Unassigned groups follow the reticle. A reserved station keeps its
            // original aim point while that point is still visible.
            boolean keepPoint = old != null && reserved.contains(id);
            SubLevelContact contact = locate(group, id, keepPoint ? old : null, pilot, range, container, true);
            if (contact == null && old != null && !keepPoint) {
                contact = refreshPoint(group, old, pilot, range, container);
            }
            if (contact == null || !allowed(group, core, pilot, policy)) continue;
            if (old == null) nextId--;
            echoes.put(id, new Echo(group, contact));
            points.put(id, container.getSubLevel(contact.member()).logicalPose().transformPosition(contact.localPoint()));
        }
    }

    @Nullable
    MissileTarget resolve(int id, ServerPlayer pilot, WalkerCoreBlockEntity core, EngagementPolicy policy, double range) {
        Echo echo = echoes.get(id);
        if (echo == null || !allowed(echo.group(), core, pilot, policy)) return null;
        var container = SubLevelContainer.getContainer(pilot.serverLevel());
        if (container == null) return null;
        SubLevelContact contact = locate(echo.group(), id, echo.contact(), pilot, range, container, false);
        if (contact == null || !(container.getSubLevel(contact.member()) instanceof ServerSubLevel body)) return null;
        echoes.put(id, new Echo(echo.group(), contact));
        return MissileTarget.subLevel(body, contact.localPoint());
    }

    private static boolean tracked(ServerSubLevel body, ServerPlayer pilot) {
        return !body.isRemoved() && body.getTrackingPlayers().contains(pilot.getUUID());
    }

    private static boolean allowed(Group group, WalkerCoreBlockEntity core, ServerPlayer pilot, EngagementPolicy policy) {
        ServerLevel level = pilot.serverLevel();
        for (BlockPos pos : group.cores()) {
            WalkerCoreBlockEntity other = WalkerCoreBlockEntity.at(level, pos);
            if (other == null || other.isRemoved() || other.walkerId().equals(core.walkerId())) return false;
            if (other instanceof CombatWalkerAccess access && access.isCombatWalker()) {
                var state = access.getCombatWalkerState();
                if (state == null || state.isDestroyed() || !policy.isEngageableForAutonomous(level, core,
                        pilot.getUUID(), pilot.getTeam() == null ? null : pilot.getTeam().getName(),
                        new AssistTargetKey(AssistTargetKind.COMBAT_WALKER, other.walkerId()))) return false;
            }
        }
        return true;
    }

    @Nullable
    private SubLevelContact refreshPoint(Group group, SubLevelContact old, ServerPlayer pilot,
                                         double range, SubLevelContainer container) {
        Vec3 eye = pilot.getEyePosition();
        if (container.getSubLevel(old.member()) instanceof ServerSubLevel body && tracked(body, pilot)) {
            Vec3 world = body.logicalPose().transformPosition(old.localPoint());
            if (MissileTargets.inCone(pilot, world, range)) {
                // Extend slightly through the surface so thin collision shapes are still hit.
                Vec3 end = world.add(world.subtract(eye).normalize().scale(0.05));
                SubLevelContact hit = trace(group, old.id(), pilot, range, end, false);
                if (hit != null) {
                    if (hit.member().equals(old.member()) && hit.localPoint().distanceToSqr(old.localPoint()) < 1e-6) {
                        return old;
                    }
                    return hit;
                }
            }
        }
        return null;
    }

    @Nullable
    private SubLevelContact locate(Group group, int id, @Nullable SubLevelContact old, ServerPlayer pilot,
                                   double range, SubLevelContainer container, boolean prefetch) {
        if (old != null) {
            SubLevelContact retained = refreshPoint(group, old, pilot, range, container);
            if (retained != null) return retained;
        }
        Vec3 eye = pilot.getEyePosition();
        Vec3 look = pilot.getViewVector(1);
        Vec3 end = eye.add(look.scale(range));
        List<AABB> bounds = new ArrayList<>();
        for (UUID member : group.members()) {
            if (!(container.getSubLevel(member) instanceof ServerSubLevel body) || !tracked(body, pilot)) continue;
            AABB box = body.boundingBox().toMojang();
            if (box.distanceToSqr(eye) <= range * range) bounds.add(box);
        }
        if (bounds.stream().anyMatch(box -> box.clip(eye, end).isPresent())) {
            SubLevelContact hit = trace(group, id, pilot, range, end, false);
            if (hit != null) return hit;
        }
        bounds.sort(Comparator.comparingDouble(box ->
                MissileTargets.crosshairDistanceSq(look, box.getCenter().subtract(eye))));
        for (AABB box : bounds) {
            SubLevelContact hit = probe(group, id, pilot, range, box);
            if (hit != null) return hit;
        }
        // A single extra sight line per group lets the HUD react immediately
        // when turning. Never use this wider search for a lock or a shot.
        if (prefetch && !bounds.isEmpty()) {
            Vec3 offset = bounds.getFirst().getCenter().subtract(eye);
            if (look.dot(offset) < offset.length() * MissileTargets.COS_HALF_ANGLE) {
                return trace(group, id, pilot, range, eye.add(offset.normalize().scale(range)), true);
            }
        }
        return null;
    }

    /** Try the center and six off-center rays for hollow or irregular structures. */
    @Nullable
    private SubLevelContact probe(Group group, int id, ServerPlayer pilot, double range, AABB box) {
        Vec3 eye = pilot.getEyePosition();
        Vec3 center = box.getCenter();
        Vec3 look = pilot.getViewVector(1);
        Vec3 offset = center.subtract(eye);
        double radius = center.distanceTo(new Vec3(box.maxX, box.maxY, box.maxZ));
        if (look.dot(offset) + radius < (offset.length() - radius) * MissileTargets.COS_HALF_ANGLE) return null;
        double depth = Math.min(range, offset.length() + radius + 1);
        for (int i = 0; i < 7; i++) {
            double sign = i % 2 == 1 ? 0.4 : -0.4;
            Vec3 ray = switch (i) {
                case 1, 2 -> offset.add(sign * box.getXsize(), 0, 0);
                case 3, 4 -> offset.add(0, sign * box.getYsize(), 0);
                case 5, 6 -> offset.add(0, 0, sign * box.getZsize());
                default -> offset;
            };
            SubLevelContact hit = trace(group, id, pilot, range, eye.add(ray.normalize().scale(depth)), false);
            if (hit != null) return hit;
        }
        return null;
    }

    @Nullable
    private SubLevelContact trace(Group group, int id, ServerPlayer pilot, double range, Vec3 end, boolean prefetch) {
        ServerLevel level = pilot.serverLevel();
        ClipContext clip = new ClipContext(pilot.getEyePosition(), end, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, CollisionContext.empty());
        if (clip instanceof ClipContextExtension extension) {
            extension.sable$setSubLevelIgnoring(sub -> own.contains(sub.getUniqueId()));
        }
        var hit = level.clip(clip);
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        SubLevel sub = Sable.HELPER.getContaining(level, hit.getBlockPos());
        if (!(sub instanceof ServerSubLevel body) || !group.members().contains(body.getUniqueId())
                || !tracked(body, pilot)) return null;
        Vec3 local = hit.getLocation();
        return prefetch || MissileTargets.inCone(pilot, body.logicalPose().transformPosition(local), range)
                ? new SubLevelContact(id, body.getUniqueId(), local) : null;
    }
}
