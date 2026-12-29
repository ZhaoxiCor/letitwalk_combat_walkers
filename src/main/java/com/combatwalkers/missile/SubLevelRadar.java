package com.combatwalkers.missile;

import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.firecontrol.policy.ActiveCombatWalkerPilotResolver;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One cockpit contact per connected component. Only resolve() authorizes a lock. */
final class SubLevelRadar {
    private enum Identification { EXCLUDED, FRIENDLY, ENGAGEABLE }
    private record Echo(Group group, SubLevelContact contact) {}
    private final Map<Integer, Echo> echoes = new HashMap<>();
    private final Set<Integer> friendly = new HashSet<>();
    private Set<UUID> own = Set.of();
    private int nextId = -1;

    void clear() {
        echoes.clear();
        friendly.clear();
        own = Set.of();
    }

    boolean hasContact(int id) { return echoes.containsKey(id); }

    Set<Integer> friendlyIds() { return Collections.unmodifiableSet(friendly); }

    List<SubLevelContact> contacts(List<Integer> candidates) {
        return candidates.stream().filter(id -> id < 0).map(echoes::get)
                .filter(java.util.Objects::nonNull).map(Echo::contact).toList();
    }

    void scan(ServerPlayer pilot, WalkerCoreBlockEntity core, EngagementPolicy policy, MissileTargets.LockCone cone,
              Map<Integer, Vec3> points, Set<Integer> reserved, @Nullable Integer primaryId) {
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
            // A split retains progress on the part carrying the contact. When
            // joining two targets, keep just one reservation, preferring a tracked part.
            SubLevelContact old = null;
            for (UUID member : group.members()) {
                SubLevelContact prior = previous.get(member);
                if (prior == null) continue;
                if (primaryId != null && primaryId == prior.id()) {
                    old = prior;
                    break;
                }
                if (old == null || reserved.contains(prior.id())) old = prior;
            }
            int id = old != null ? old.id() : nextId;
            // Unassigned groups follow the hull. A reserved station keeps its
            // original aim point while that point is still visible.
            boolean primary = old != null && primaryId != null && primaryId == id;
            boolean keepPoint = old != null && reserved.contains(id);
            // Keep a marked local point through occlusion and turns. A station
            // must independently trace to a visible surface in resolve().
            SubLevelContact contact = primary && container.getSubLevel(old.member()) instanceof ServerSubLevel body
                    && tracked(body, pilot) ? old : null;
            if (contact == null) {
                contact = locate(group, id, keepPoint ? old : null, pilot, cone, container);
            }
            if (contact == null && old != null && !keepPoint) {
                contact = refreshPoint(group, old, pilot, cone, container);
            }
            if (contact == null) contact = displayContact(group, id, pilot, container, cone.range());
            if (contact == null) continue;
            Identification iff = identify(group, core, pilot, policy);
            if (iff == Identification.EXCLUDED) continue;
            if (iff == Identification.FRIENDLY) friendly.add(id);
            if (old == null) nextId--;
            echoes.put(id, new Echo(group, contact));
            points.put(id, container.getSubLevel(contact.member()).logicalPose().transformPosition(contact.localPoint()));
        }
    }

    @Nullable
    MissileTarget resolve(int id, ServerPlayer pilot, WalkerCoreBlockEntity core, EngagementPolicy policy,
                          MissileTargets.LockCone cone) {
        Echo echo = echoes.get(id);
        if (echo == null || friendly.contains(id)
                || identify(echo.group(), core, pilot, policy) != Identification.ENGAGEABLE) return null;
        var container = SubLevelContainer.getContainer(pilot.serverLevel());
        if (container == null) return null;
        SubLevelContact contact = locate(echo.group(), id, echo.contact(), pilot, cone, container);
        if (contact == null || !(container.getSubLevel(contact.member()) instanceof ServerSubLevel body)) return null;
        echoes.put(id, new Echo(echo.group(), contact));
        return MissileTarget.subLevel(body, contact.localPoint());
    }

    private static boolean tracked(ServerSubLevel body, ServerPlayer pilot) {
        return !body.isRemoved() && body.getTrackingPlayers().contains(pilot.getUUID());
    }

    private static Identification identify(Group group, WalkerCoreBlockEntity core, ServerPlayer pilot,
                                           EngagementPolicy policy) {
        ServerLevel level = pilot.serverLevel();
        boolean allied = false;
        boolean combatWalker = false;
        for (BlockPos pos : group.cores()) {
            WalkerCoreBlockEntity other = WalkerCoreBlockEntity.at(level, pos);
            if (other == null || other.isRemoved() || other.walkerId().equals(core.walkerId())) return Identification.EXCLUDED;
            if (other instanceof CombatWalkerAccess access && access.isCombatWalker()) {
                var state = access.getCombatWalkerState();
                if (state == null || state.isDestroyed()) {
                    return Identification.EXCLUDED;
                }
                combatWalker = true;
            }
            if (pilot.getTeam() != null && !allied) {
                var otherPilot = ActiveCombatWalkerPilotResolver.findActivePilot(level, other.walkerId());
                allied = otherPilot != null && pilot.isAlliedTo(otherPilot);
            }
        }
        if (allied) return Identification.FRIENDLY;
        return combatWalker && !policy.allowsCombatWalkers() ? Identification.EXCLUDED : Identification.ENGAGEABLE;
    }

    @Nullable
    private SubLevelContact refreshPoint(Group group, SubLevelContact old, ServerPlayer pilot,
                                         MissileTargets.LockCone cone, SubLevelContainer container) {
        Vec3 eye = cone.origin();
        if (container.getSubLevel(old.member()) instanceof ServerSubLevel body && tracked(body, pilot)) {
            Vec3 world = body.logicalPose().transformPosition(old.localPoint());
            if (cone.contains(world)) {
                // Extend slightly through the surface so thin collision shapes are still hit.
                Vec3 end = world.add(world.subtract(eye).normalize().scale(0.05));
                SubLevelContact hit = trace(group, old.id(), pilot, cone, end);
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
                                   MissileTargets.LockCone cone, SubLevelContainer container) {
        if (old != null) {
            SubLevelContact retained = refreshPoint(group, old, pilot, cone, container);
            if (retained != null) return retained;
        }
        Vec3 eye = cone.origin();
        Vec3 look = cone.forward();
        Vec3 end = eye.add(look.scale(cone.range()));
        List<AABB> bounds = new ArrayList<>();
        for (UUID member : group.members()) {
            if (!(container.getSubLevel(member) instanceof ServerSubLevel body) || !tracked(body, pilot)) continue;
            AABB box = body.boundingBox().toMojang();
            if (box.distanceToSqr(eye) <= cone.range() * cone.range()) bounds.add(box);
        }
        if (bounds.stream().anyMatch(box -> box.clip(eye, end).isPresent())) {
            SubLevelContact hit = trace(group, id, pilot, cone, end);
            if (hit != null) return hit;
        }
        bounds.sort(Comparator.comparingDouble(box ->
                MissileTargets.crosshairDistanceSq(look, box.getCenter().subtract(eye))));
        for (AABB box : bounds) {
            SubLevelContact hit = probe(group, id, pilot, cone, box);
            if (hit != null) return hit;
        }
        return null;
    }

    /** Only after the hull search fails, try the pilot's reticle and a member center at any range. */
    @Nullable
    private SubLevelContact displayContact(Group group, int id, ServerPlayer pilot, SubLevelContainer container,
                                           double prefetchRange) {
        Vec3 eye = pilot.getEyePosition();
        Vec3 look = pilot.getViewVector(1);
        Vec3 aim = null;
        double bestOffset = Double.POSITIVE_INFINITY;
        double reticleDepth = 0;
        for (UUID member : group.members()) {
            if (!(container.getSubLevel(member) instanceof ServerSubLevel body) || !tracked(body, pilot)) continue;
            AABB box = body.boundingBox().toMojang();
            Vec3 center = box.getCenter();
            Vec3 offset = center.subtract(eye);
            double radius = center.distanceTo(new Vec3(box.maxX, box.maxY, box.maxZ));
            // Cache nearby contacts on all sides, but avoid long rays behind the camera.
            if (look.dot(offset) + radius <= 0 && box.distanceToSqr(eye) > prefetchRange * prefetchRange) continue;
            double depth = offset.length() + radius + 1;
            if (depth > reticleDepth && box.clip(eye, eye.add(look.scale(depth))).isPresent()) {
                reticleDepth = depth;
            }
            double score = MissileTargets.crosshairDistanceSq(look, offset);
            if (aim == null || score < bestOffset) {
                bestOffset = score;
                aim = eye.add(offset.normalize().scale(depth));
            }
        }
        if (reticleDepth > 0) {
            SubLevelContact hit = trace(group, id, pilot, null, eye.add(look.scale(reticleDepth)));
            if (hit != null) return hit;
        }
        return aim == null ? null : trace(group, id, pilot, null, aim);
    }

    /** Try the center and six off-center rays for hollow or irregular structures. */
    @Nullable
    private SubLevelContact probe(Group group, int id, ServerPlayer pilot, MissileTargets.LockCone cone, AABB box) {
        Vec3 eye = cone.origin();
        Vec3 center = box.getCenter();
        Vec3 look = cone.forward();
        Vec3 offset = center.subtract(eye);
        double radius = center.distanceTo(new Vec3(box.maxX, box.maxY, box.maxZ));
        if (look.dot(offset) + radius < (offset.length() - radius) * MissileTargets.COS_HALF_ANGLE) return null;
        double depth = Math.min(cone.range(), offset.length() + radius + 1);
        for (int i = 0; i < 7; i++) {
            double sign = i % 2 == 1 ? 0.4 : -0.4;
            Vec3 ray = switch (i) {
                case 1, 2 -> offset.add(sign * box.getXsize(), 0, 0);
                case 3, 4 -> offset.add(0, sign * box.getYsize(), 0);
                case 5, 6 -> offset.add(0, 0, sign * box.getZsize());
                default -> offset;
            };
            SubLevelContact hit = trace(group, id, pilot, cone, eye.add(ray.normalize().scale(depth)));
            if (hit != null) return hit;
        }
        return null;
    }

    @Nullable
    private SubLevelContact trace(Group group, int id, ServerPlayer pilot, @Nullable MissileTargets.LockCone cone, Vec3 end) {
        ServerLevel level = pilot.serverLevel();
        Vec3 origin = cone == null ? pilot.getEyePosition() : cone.origin();
        ClipContext clip = new ClipContext(origin, end, ClipContext.Block.COLLIDER,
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
        return cone == null || cone.contains(body.logicalPose().transformPosition(local))
                ? new SubLevelContact(id, body.getUniqueId(), local) : null;
    }
}
