package com.combatwalkers.missile;

import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.contract.WeaponStation.MissileReadiness;
import com.combatwalkers.armament.runtime.LoadAdmission;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.missile.MissileTargets.LockCone;
import com.combatwalkers.network.PilotAuthority;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Per-walker, server-only station reservations. Never retain a world or an entity between ticks. */
public final class MissileTracker {
    public static final int MAX_TARGETS = 256;
    private record Track(int target, long since) {}
    private final Map<StationId, Track> tracks = new LinkedHashMap<>();
    private UUID pilotId;
    private Integer requested;
    private Integer primary;
    private StationId primaryStation;
    private final SubLevelRadar radar = new SubLevelRadar();
    private long lastScan = Long.MIN_VALUE;
    private double range;
    private List<Integer> subLevelIds = List.of();
    private Set<Integer> friendlyIds = Set.of();
    private List<MissileLock> locks = List.of();

    public @Nullable Integer primaryId() { return primary; }
    public Set<Integer> friendlyIds() { return friendlyIds; }
    public List<MissileLock> locks() { return locks; }

    public List<SubLevelContact> subLevels() { return radar.contacts(subLevelIds); }

    public void clear() {
        radar.clear();
        tracks.clear();
        pilotId = null;
        requested = null;
        primary = null;
        primaryStation = null;
        subLevelIds = List.of();
        friendlyIds = Set.of();
        locks = List.of();
        lastScan = Long.MIN_VALUE;
    }

    public void prefer(ServerPlayer pilot, int entityId) {
        // The screen can show a new entity between scans or beyond the HUD packet limit.
        // Resolve the actual marked ID against the live world before allocating a station.
        if (!pilot.getUUID().equals(pilotId)) return;
        requested = entityId;
    }

    /** Validate current locks every tick. Only the area search runs at the radar scan cadence. */
    public Map<StationId, MissileTarget> update(ServerLevel level, WalkerCoreBlockEntity core, ServerPlayer pilot,
                                         EngagementPolicy policy, WalkerWeaponState state,
                                         Iterable<WeaponStation> stations, LoadAdmission.Result reservation) {
        long now = level.getGameTime();
        if (!pilot.getUUID().equals(pilotId) || now < lastScan) clear();
        pilotId = pilot.getUUID();
        Map<StationId, MissileReadiness> mounts = new LinkedHashMap<>();
        for (WeaponStation station : stations) {
            StationId id = station.descriptor().id();
            if (!reservation.isAdmitted(id)) continue;
            MissileReadiness readiness = station.missileReadiness(level, state);
            if (readiness != MissileReadiness.UNSUPPORTED) mounts.put(id, readiness);
        }
        // Keep Sable contacts and the pilot identity available even with no lock slots.
        if (mounts.isEmpty()) tracks.clear();
        double configuredRange = MissileSettings.range(level);
        LockCone cone = LockCone.fromCore(level, core, configuredRange);
        boolean scan = lastScan == Long.MIN_VALUE || now - lastScan >= RadarCapability.DEFAULT_SCAN_INTERVAL_TICKS
                || range != configuredRange || requested != null;
        List<Integer> inView = List.of();
        if (scan) {
            lastScan = now;
            range = configuredRange;
            Map<Integer, Vec3> points = new LinkedHashMap<>();
            if (!mounts.isEmpty()) {
                var nearby = level.getEntities(pilot, new AABB(cone.origin(), cone.origin()).inflate(cone.range()),
                        e -> cone.contains(e.getBoundingBox().getCenter()) && allowed(pilot, e, policy));
                for (Entity entity : nearby) points.put(entity.getId(), entity.getBoundingBox().getCenter());
            }
            // Keep the display point of every retained lock even in a crowded scene.
            var reserved = tracks.values().stream().map(Track::target).collect(java.util.stream.Collectors.toSet());
            if (requested != null) reserved.add(requested);
            if (primary != null) reserved.add(primary);
            radar.scan(pilot, core, policy, cone, points, reserved, primary);
            // Free look affects reticle priority only. It cannot authorize a lock.
            Vec3 eye = pilot.getEyePosition();
            Vec3 look = pilot.getViewVector(1);
            Map<Integer, Double> offsets = new LinkedHashMap<>();
            points.forEach((id, point) -> offsets.put(id, MissileTargets.crosshairDistanceSq(look, point.subtract(eye))));
            Comparator<Integer> byReticle = Comparator.<Integer>comparingDouble(offsets::get)
                    .thenComparingInt(Integer::intValue);
            List<Integer> ranked = new ArrayList<>(points.keySet());
            ranked.sort(byReticle);
            // Keep the HUD budget separate from acquisition. Distant or friendly
            // contacts must never crowd a lockable target out of the station scan.
            Set<Integer> friendly = radar.friendlyIds();
            subLevelIds = ranked.stream().filter(id -> id < 0)
                    .sorted(Comparator.comparingInt(id -> id.equals(primary) || id.equals(requested) ? 0
                            : reserved.contains(id) ? 1
                            : !friendly.contains(id) && cone.contains(points.get(id)) ? 2 : 3))
                    .limit(MAX_TARGETS).toList();
            Set<Integer> displayed = Set.copyOf(subLevelIds);
            inView = ranked.stream().filter(id -> id >= 0 || displayed.contains(id) && !friendly.contains(id))
                    .filter(id -> cone.contains(points.get(id)))
                    .limit(MAX_TARGETS).toList();
            friendlyIds = subLevelIds.stream().filter(friendly::contains)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
        }

        if (primary != null && !markable(level, pilot, primary, policy)) primary = null;
        if (requested != null) {
            Entity entity = requested < 0 ? null : level.getEntity(requested);
            if (!markable(level, pilot, requested, policy)) {
                notifyPilot(pilot, entity == null ? "unavailable" : "excluded");
            } else if (entity != null && !PilotAuthority.clearAimRay(level, core, pilot.getEyePosition(),
                    entity.getBoundingBox().getCenter())) {
                notifyPilot(pilot, "unavailable");
            } else {
                primary = requested;
                notifyPilot(pilot, "selected");
            }
            requested = null;
        }
        if (mounts.isEmpty()) {
            primaryStation = null;
            locks = List.of();
            return Map.of();
        }

        // Choose a guided launcher first, then retain that station through reloads.
        List<StationId> order = new ArrayList<>(mounts.keySet());
        order.sort(Comparator.comparing(mounts::get, Comparator.reverseOrder()));
        if (primary == null || primaryStation == null || !mounts.containsKey(primaryStation)) primaryStation = order.getFirst();
        order.remove(primaryStation);
        order.addFirst(primaryStation);

        Track firstTrack = tracks.get(primaryStation);
        boolean validatingPrimary = primary != null && firstTrack != null && firstTrack.target() == primary;
        var visible = new LinkedHashMap<Integer, MissileTarget>();
        tracks.entrySet().removeIf(entry -> {
            if (!mounts.containsKey(entry.getKey())) return true;
            int id = entry.getValue().target();
            MissileTarget target = resolve(level, core, pilot, id, policy, cone);
            if (target == null) return true;
            visible.put(id, target);
            return false;
        });

        if (primary != null && !validatingPrimary) {
            // Swap an existing reservation into the first slot without resetting
            // valid progress. An off-cone mark reserves the slot but has no Track.
            StationId existing = tracks.entrySet().stream().filter(e -> e.getValue().target() == primary)
                    .map(Map.Entry::getKey).findFirst().orElse(null);
            Track preferred = existing == null ? null : tracks.remove(existing);
            Track previous = tracks.remove(primaryStation);
            if (previous != null) {
                StationId spare = existing != null ? existing : order.stream()
                        .filter(id -> !id.equals(primaryStation) && !tracks.containsKey(id)).findFirst().orElse(null);
                if (spare != null) tracks.put(spare, previous);
                else visible.remove(previous.target());
            }
            if (preferred == null) {
                MissileTarget target = resolve(level, core, pilot, primary, policy, cone);
                if (target != null) {
                    preferred = new Track(primary, now);
                    visible.put(primary, target);
                }
            }
            if (preferred != null) tracks.put(primaryStation, preferred);
        }
        // Do not raycast every obscured contact each tick when there are spare mounts.
        var remaining = inView.iterator();
        Map<StationId, MissileTarget> assignments = new LinkedHashMap<>();
        List<MissileLock> snapshot = new ArrayList<>();
        for (StationId id : order) {
            if (snapshot.size() >= MAX_TARGETS) break;
            Track track = tracks.get(id);
            if (id.equals(primaryStation) && primary != null && track == null) continue;
            while (track == null && remaining.hasNext()) {
                int candidate = remaining.next();
                if (visible.containsKey(candidate) || (primary != null && candidate == primary)) continue;
                MissileTarget target = resolve(level, core, pilot, candidate, policy, cone);
                if (target == null) continue;
                track = new Track(candidate, now);
                tracks.put(id, track);
                visible.put(candidate, target);
            }
            if (track == null) continue;
            if (id.equals(primaryStation)) primary = track.target();
            int ticks = (int) Math.min(MissileLock.LOCK_TICKS, now - track.since());
            MissileLock lock = new MissileLock(track.target(), ticks, mounts.get(id).loaded());
            snapshot.add(lock);
            if (lock.locked()) assignments.put(id, visible.get(track.target()));
        }
        locks = List.copyOf(snapshot);
        return assignments;
    }

    private static void notifyPilot(ServerPlayer pilot, String result) {
        pilot.displayClientMessage(Component.translatable("message.letitwalk_combat_walkers.missile." + result), true);
    }

    private boolean markable(ServerLevel level, ServerPlayer pilot, int id, EngagementPolicy policy) {
        if (id < 0) return radar.hasContact(id) && !radar.friendlyIds().contains(id);
        Entity entity = level.getEntity(id);
        return entity != null && allowed(pilot, entity, policy);
    }

    private boolean allowed(ServerPlayer pilot, Entity e, EngagementPolicy policy) {
        if (!MissileTargets.isContact(pilot, e) || !e.isPickable() || e instanceof ControlChairSeatEntity
                || MissileTargets.friendly(e, pilot, policy)) return false;
        if (e instanceof LivingEntity living && !policy.canDamage(pilot.serverLevel(), pilot, living)) return false;
        return pilot.serverLevel().getChunkSource().chunkMap.getPlayersWatching(e).contains(pilot);
    }

    @Nullable
    private MissileTarget resolve(ServerLevel level, WalkerCoreBlockEntity core, ServerPlayer pilot,
                                  int id, EngagementPolicy policy, LockCone cone) {
        if (id < 0) return radar.resolve(id, pilot, core, policy, cone);
        Entity target = level.getEntity(id);
        if (target == null || !cone.contains(target.getBoundingBox().getCenter())
                || !allowed(pilot, target, policy)
                || !PilotAuthority.clearAimRay(level, core, cone.origin(), target.getBoundingBox().getCenter())) {
            return null;
        }
        return MissileTarget.entity(target);
    }
}
