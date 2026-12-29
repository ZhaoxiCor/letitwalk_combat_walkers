package com.combatwalkers.missile;

import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.firecontrol.policy.ActiveCombatWalkerPilotResolver;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import com.combatwalkers.missile.SubLevelGroups.Group;
import com.combatwalkers.network.PilotAuthority;
import com.mojang.logging.LogUtils;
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
import org.slf4j.Logger;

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
    private static final Logger LOGGER = LogUtils.getLogger();
    private UUID lastLogPilot;
    private long lastLogTick;
    private enum Identification { EXCLUDED, FRIENDLY, ENGAGEABLE }
    private record Echo(Group group, SubLevelContact center, boolean nearCone) {}
    private final Map<Integer, SubLevelContact> surfaces = new HashMap<>();
    private final Map<Integer, Echo> echoes = new HashMap<>();
    private final Set<Integer> friendly = new HashSet<>();
    private @Nullable List<SubLevelContact> hud;
    private Set<UUID> own = Set.of();
    private int nextId = -1;

    void clear() {
        hud = null;
        surfaces.clear();
        echoes.clear();
        friendly.clear();
        own = Set.of();
    }

    boolean canAcquire(int id) {
        Echo echo = echoes.get(id);
        return echo != null && echo.nearCone() && !friendly.contains(id);
    }

    boolean hasContact(int id) {
        return echoes.containsKey(id) && !friendly.contains(id);
    }

    Set<Integer> friendlyIds() { return Collections.unmodifiableSet(friendly); }

    List<SubLevelContact> contacts(List<Integer> ids) {
        if (hud == null) {
            hud = ids.stream().map(id -> surfaces.getOrDefault(id, echoes.get(id).center())).toList();
        }
        return hud;
    }

    void releaseExcept(@Nullable Integer primary, Set<Integer> assigned) {
        if (surfaces.keySet().removeIf(id -> !id.equals(primary) && !assigned.contains(id))) hud = null;
    }

    private void updateOwn(WalkerCoreBlockEntity core, SubLevelGroups.Snapshot index) {
        own = new HashSet<>();
        for (UUID member : WalkerBodyFilter.subLevelIds(core)) {
            if (own.contains(member)) continue;
            Group group = index.byMember().get(member);
            if (group != null) own.addAll(group.members());
            else own.add(member);
        }
    }

    /** Broad phase only. A contact represents a tracked member, never proof of visibility. */
    void scan(ServerPlayer pilot, WalkerCoreBlockEntity core, EngagementPolicy policy, MissileTargets.LockCone cone,
              Map<Integer, Vec3> points, Set<Integer> reserved, @Nullable Integer primaryId) {
        ServerLevel level = pilot.serverLevel();
        long tick = level.getGameTime();
        boolean logScan = !pilot.getUUID().equals(lastLogPilot) || tick < lastLogTick || tick - lastLogTick >= 100;
        if (logScan) {
            lastLogPilot = pilot.getUUID();
            lastLogTick = tick;
        }
        var container = SubLevelContainer.getContainer(level);
        if (container == null) {
            clear();
            if (logScan) LOGGER.info("[SableRadar][scan] pilot={} tick={} container=null output=0",
                    pilot.getGameProfile().getName(), tick);
            return;
        }
        hud = null;
        Map<UUID, Integer> previous = new HashMap<>();
        echoes.forEach((id, echo) -> previous.put(surfaces.getOrDefault(id, echo.center()).member(), id));
        echoes.clear();
        friendly.clear();
        var index = SubLevelGroups.scan(level, container);
        updateOwn(core, index);
        Vec3 eye = pilot.getEyePosition();
        Vec3 look = pilot.getViewVector(1);
        int ownGroups = 0, noCenterGroups = 0, excludedGroups = 0;
        int missingMembers = 0, untrackedMembers = 0, noLocalCenter = 0, viewFiltered = 0;
        UUID sample = null;
        // Share only the topology. Check live tracking on each member as we choose the contact.
        for (Group group : index.groups()) {
            if (!Collections.disjoint(own, group.members())) {
                ownGroups++;
                continue;
            }
            // A split follows the marked/locked member. On merge prefer the primary, then a reservation.
            Integer retained = null;
            for (UUID member : group.members()) {
                Integer prior = previous.get(member);
                if (prior == null) continue;
                if (prior.equals(primaryId)) {
                    retained = prior;
                    break;
                }
                if (retained == null || reserved.contains(prior)) retained = prior;
            }
            int id = retained != null ? retained : nextId;
            SubLevelContact surface = surfaces.get(id);
            SubLevelContact center = null;
            Vec3 point = null;
            boolean nearCone = false;
            double best = Double.POSITIVE_INFINITY;
            for (UUID member : group.members()) {
                if (!(container.getSubLevel(member) instanceof ServerSubLevel body)) {
                    missingMembers++;
                    continue;
                }
                if (!tracked(body, pilot)) {
                    untrackedMembers++;
                    continue;
                }
                AABB box = body.boundingBox().toMojang();
                if (!nearCone) nearCone = mightIntersect(cone, box);
                Vec3 local = SubLevelContact.localCenter(body);
                if (local == null) {
                    noLocalCenter++;
                    continue;
                }
                Vec3 world = body.logicalPose().transformPosition(local);
                Vec3 offset = world.subtract(eye);
                boolean pinned = surface != null && member.equals(surface.member());
                if (!pinned && look.dot(offset) + radius(box) <= 0
                        && box.distanceToSqr(eye) > cone.range() * cone.range()
                        && box.distanceToSqr(cone.origin()) > cone.range() * cone.range()) {
                    viewFiltered++;
                    continue;
                }
                double score = pinned ? -1 : MissileTargets.crosshairDistanceSq(look, offset);
                if (center == null || score < best) {
                    best = score;
                    center = new SubLevelContact(id, member, null);
                    point = world;
                }
            }
            if (center == null) {
                noCenterGroups++;
                continue;
            }
            Identification iff = identify(group, core, pilot, policy);
            if (iff == Identification.EXCLUDED) {
                excludedGroups++;
                continue;
            }
            if (iff == Identification.FRIENDLY) friendly.add(id);
            if (retained == null) nextId--;
            if (surface != null && !surface.member().equals(center.member())) surfaces.remove(id);
            echoes.put(id, new Echo(group, center, nearCone));
            points.put(id, point);
            if (sample == null) sample = center.member();
        }
        surfaces.keySet().retainAll(echoes.keySet());
        if (logScan) {
            LOGGER.info("[SableRadar][scan] pilot={} tick={} groups={} members={} ownGroups={} missingMembers={} "
                            + "untrackedMembers={} noLocalCenter={} viewFiltered={} noCenterGroups={} "
                            + "iffExcludedGroups={} allowCombatWalkers={} friendly={} output={} sample={}",
                    pilot.getGameProfile().getName(), tick, index.groups().size(), index.byMember().size(),
                    ownGroups, missingMembers, untrackedMembers, noLocalCenter, viewFiltered, noCenterGroups,
                    excludedGroups, policy.allowsCombatWalkers(), friendly.size(), echoes.size(), sample);
        }
    }

    /** Mark from the driver's eye, even when looking away from the hull or beyond lock range. */
    boolean mark(int id, ServerPlayer pilot, WalkerCoreBlockEntity core, EngagementPolicy policy) {
        Echo echo = echoes.get(id);
        if (echo == null || friendly.contains(id)) return false;
        var container = SubLevelContainer.getContainer(pilot.serverLevel());
        if (container == null) return false;
        // The pilot may have clicked between sweeps. Reject stale split/merge IDs until
        // the next sweep updates the HUD. Do not rebuild or rank this walker's other contacts.
        var index = SubLevelGroups.scan(pilot.serverLevel(), container);
        Group current = index.byMember().get(echo.center().member());
        if (!echo.group().equals(current)) return false;
        updateOwn(core, index);
        if (!Collections.disjoint(own, current.members())
                || identify(current, core, pilot, policy) != Identification.ENGAGEABLE) return false;
        Vec3 eye = pilot.getEyePosition();
        Vec3 look = pilot.getViewVector(1);
        double depth = 0;
        for (UUID member : echo.group().members()) {
            if (!(container.getSubLevel(member) instanceof ServerSubLevel body) || !tracked(body, pilot)) continue;
            AABB box = body.boundingBox().toMojang();
            double far = eye.distanceTo(box.getCenter()) + radius(box) + 1;
            if (far > depth && box.clip(eye, eye.add(look.scale(far))).isPresent()) depth = far;
        }
        SubLevelContact hit = depth > 0 ? trace(echo.group(), id, pilot, null, eye.add(look.scale(depth))) : null;
        if (hit == null && container.getSubLevel(echo.center().member()) instanceof ServerSubLevel body
                && tracked(body, pilot)) {
            Vec3 center = SubLevelContact.localCenter(body);
            if (center == null) return false;
            Vec3 offset = body.logicalPose().transformPosition(center).subtract(eye);
            hit = trace(echo.group(), id, pilot, null,
                    eye.add(offset.normalize().scale(offset.length() + radius(body.boundingBox().toMojang()) + 1)));
        }
        if (hit == null) return false;
        hud = null;
        surfaces.put(id, hit);
        return true;
    }

    @Nullable
    MissileTarget resolve(int id, ServerPlayer pilot, WalkerCoreBlockEntity core, EngagementPolicy policy,
                          MissileTargets.LockCone cone) {
        Echo echo = echoes.get(id);
        if (echo == null || friendly.contains(id)
                || identify(echo.group(), core, pilot, policy) != Identification.ENGAGEABLE) return null;
        var container = SubLevelContainer.getContainer(pilot.serverLevel());
        if (container == null) return null;
        SubLevelContact contact = locate(echo.group(), id, surfaces.get(id), pilot, cone, container);
        if (contact == null || !(container.getSubLevel(contact.member()) instanceof ServerSubLevel body)) return null;
        if (surfaces.put(id, contact) != contact) hud = null;
        return MissileTarget.subLevel(body, contact.localPoint());
    }

    private static boolean tracked(ServerSubLevel body, ServerPlayer pilot) {
        // Sable's SubLevelTrackingSystem stores the player's GameProfile ID.
        return !body.isRemoved() && body.getTrackingPlayers().contains(pilot.getGameProfile().getId());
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
            if (mightIntersect(cone, box)) bounds.add(box);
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

    private static double radius(AABB box) {
        double x = box.getXsize(), y = box.getYsize(), z = box.getZsize();
        return 0.5 * Math.sqrt(x * x + y * y + z * z);
    }

    /** Conservative bound: a long structure can have a lockable edge but an off-axis center. */
    private static boolean mightIntersect(MissileTargets.LockCone cone, AABB box) {
        if (box.distanceToSqr(cone.origin()) > cone.range() * cone.range()) return false;
        Vec3 offset = box.getCenter().subtract(cone.origin());
        double radius = radius(box);
        return cone.forward().dot(offset) + radius >= (offset.length() - radius) * MissileTargets.COS_HALF_ANGLE;
    }

    /** Try the center and six off-center rays for hollow or irregular structures. */
    @Nullable
    private SubLevelContact probe(Group group, int id, ServerPlayer pilot, MissileTargets.LockCone cone, AABB box) {
        Vec3 eye = cone.origin();
        Vec3 center = box.getCenter();
        Vec3 offset = center.subtract(eye);
        double depth = Math.min(cone.range(), offset.length() + radius(box) + 1);
        for (int i = 0; i < 7; i++) {
            double sign = i % 2 == 1 ? 0.4 : -0.4;
            Vec3 ray = switch (i) {
                case 1, 2 -> offset.add(sign * box.getXsize(), 0, 0);
                case 3, 4 -> offset.add(0, sign * box.getYsize(), 0);
                case 5, 6 -> offset.add(0, 0, sign * box.getZsize());
                default -> offset;
            };
            if (cone.forward().dot(ray) < ray.length() * MissileTargets.COS_HALF_ANGLE) continue;
            SubLevelContact hit = trace(group, id, pilot, cone, eye.add(ray.normalize().scale(depth)));
            if (hit != null) return hit;
        }
        return null;
    }

    @Nullable
    private SubLevelContact trace(Group group, int id, ServerPlayer pilot, @Nullable MissileTargets.LockCone cone, Vec3 end) {
        ServerLevel level = pilot.serverLevel();
        Vec3 origin = cone == null ? pilot.getEyePosition() : cone.origin();
        end = PilotAuthority.loadedRayEnd(level, origin, end);
        if (origin.equals(end)) return null;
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
