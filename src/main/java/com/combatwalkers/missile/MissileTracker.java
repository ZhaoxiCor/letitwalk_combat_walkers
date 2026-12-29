package com.combatwalkers.missile;

import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.contract.WeaponStation.MissileReadiness;
import com.combatwalkers.armament.runtime.LoadAdmission;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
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
import java.util.UUID;

/** Per-walker, server-only station reservations. Never retain a world or an entity between ticks. */
public final class MissileTracker {
    public static final int MAX_TARGETS = 256;
    private record Track(int target, long since) {}
    private final Map<StationId, Track> tracks = new LinkedHashMap<>();
    private UUID pilotId;
    private Integer requested;
    private final SubLevelRadar radar = new SubLevelRadar();
    private long lastScan = Long.MIN_VALUE;
    private double range;
    private List<Integer> candidates = List.of();
    private List<MissileLock> locks = List.of();

    public List<Integer> candidates() { return candidates; }
    public List<MissileLock> locks() { return locks; }

    public List<SubLevelContact> subLevels() { return radar.contacts(candidates); }

    public void clear() {
        radar.clear();
        tracks.clear();
        pilotId = null;
        requested = null;
        candidates = List.of();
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
        boolean scan = lastScan == Long.MIN_VALUE || now - lastScan >= RadarCapability.DEFAULT_SCAN_INTERVAL_TICKS
                || range != configuredRange || requested != null;
        List<Integer> inView = List.of();
        if (scan) {
            lastScan = now;
            range = configuredRange;
            Vec3 eye = pilot.getEyePosition();
            Vec3 look = pilot.getViewVector(1);
            Map<Integer, Vec3> points = new LinkedHashMap<>();
            if (!mounts.isEmpty()) {
                var nearby = level.getEntities(pilot, new AABB(eye, eye).inflate(range),
                        e -> allowed(pilot, e, policy));
                for (Entity entity : nearby) points.put(entity.getId(), entity.getBoundingBox().getCenter());
            }
            // Keep the display point of every retained lock even in a crowded scene.
            var reserved = tracks.values().stream().map(Track::target).collect(java.util.stream.Collectors.toSet());
            if (requested != null) reserved.add(requested);
            radar.scan(pilot, core, policy, range, points, reserved);
            Map<Integer, Double> offsets = new LinkedHashMap<>();
            points.forEach((id, point) -> offsets.put(id, MissileTargets.crosshairDistanceSq(look, point.subtract(eye))));
            Comparator<Integer> byReticle = Comparator.<Integer>comparingDouble(offsets::get)
                    .thenComparingInt(Integer::intValue);
            List<Integer> ranked = new ArrayList<>(points.keySet());
            ranked.sort(byReticle);
            // Reservations protect existing HUD entries only at the packet limit.
            // They never affect the order used for a newly available station.
            if (ranked.size() > MAX_TARGETS) {
                ranked.sort(Comparator.comparing(id -> !reserved.contains(id)));
                ranked.subList(MAX_TARGETS, ranked.size()).clear();
                ranked.sort(byReticle);
            }
            candidates = List.copyOf(ranked);
            // The HUD may already know about nearby targets behind the pilot.
            // Only the live view cone can contribute to automatic acquisition.
            inView = candidates.stream().filter(id -> MissileTargets.inCone(eye, look, points.get(id), range)).toList();
        }

        if (mounts.isEmpty()) {
            locks = List.of();
            if (requested != null) {
                notifyPilot(pilot, "no_mount");
                requested = null;
            }
            return Map.of();
        }

        var visible = new LinkedHashMap<Integer, MissileTarget>();
        tracks.entrySet().removeIf(entry -> {
            if (!mounts.containsKey(entry.getKey())) return true;
            int id = entry.getValue().target();
            MissileTarget target = resolve(level, core, pilot, id, policy);
            if (target == null) return true;
            visible.put(id, target);
            return false;
        });

        // A loaded guided shell gets first choice over ordinary HE and empty barrels.
        // Preserve each station's assignment across reloads.
        List<StationId> order = new ArrayList<>(mounts.keySet());
        order.sort(Comparator.comparing(mounts::get, Comparator.reverseOrder()));
        if (requested != null) {
            MissileTarget target = resolve(level, core, pilot, requested, policy);
            if (target != null) {
                StationId first = order.getFirst();
                Track previous = tracks.get(first);
                StationId existing = null;
                for (var entry : tracks.entrySet()) {
                    if (entry.getValue().target() == requested) existing = entry.getKey();
                }
                Track preferred = existing == null ? new Track(requested, now) : tracks.remove(existing);
                if (previous != null && !first.equals(existing)) {
                    StationId spare = existing != null ? existing : order.stream()
                            .filter(id -> !tracks.containsKey(id)).findFirst().orElse(null);
                    if (spare != null) tracks.put(spare, previous);
                    else visible.remove(previous.target());
                }
                tracks.put(first, preferred);
                visible.put(requested, target);
                notifyPilot(pilot, "selected");
            } else {
                Entity entity = requested < 0 ? null : level.getEntity(requested);
                if (entity != null && !MissileTargets.inCone(pilot, entity.getBoundingBox().getCenter(), range)) {
                    notifyPilot(pilot, "outside");
                } else if (entity != null && !allowed(pilot, entity, policy)) {
                    notifyPilot(pilot, "excluded");
                } else {
                    notifyPilot(pilot, "unavailable");
                }
            }
            requested = null;
        }
        // Do not raycast every obscured contact each tick when there are spare mounts.
        var remaining = inView.iterator();
        Map<StationId, MissileTarget> assignments = new LinkedHashMap<>();
        List<MissileLock> snapshot = new ArrayList<>();
        for (StationId id : order) {
            if (snapshot.size() >= MAX_TARGETS) break;
            Track track = tracks.get(id);
            while (track == null && remaining.hasNext()) {
                int candidate = remaining.next();
                if (visible.containsKey(candidate)) continue;
                MissileTarget target = resolve(level, core, pilot, candidate, policy);
                if (target == null) continue;
                track = new Track(candidate, now);
                tracks.put(id, track);
                visible.put(candidate, target);
            }
            if (track == null) continue;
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

    private boolean allowed(ServerPlayer pilot, Entity e, EngagementPolicy policy) {
        if (!MissileTargets.inRange(pilot, e, range) || !e.isPickable() || e instanceof ControlChairSeatEntity
                || e.isAlliedTo(pilot)) return false;
        if (e instanceof LivingEntity living && !policy.canDamage(pilot.serverLevel(), pilot, living)) return false;
        return pilot.serverLevel().getChunkSource().chunkMap.getPlayersWatching(e).contains(pilot);
    }

    @Nullable
    private MissileTarget resolve(ServerLevel level, WalkerCoreBlockEntity core, ServerPlayer pilot,
                                  int id, EngagementPolicy policy) {
        if (id < 0) return radar.resolve(id, pilot, core, policy, range);
        Entity target = level.getEntity(id);
        if (target == null || !MissileTargets.inCone(pilot, target.getBoundingBox().getCenter(), range)
                || !allowed(pilot, target, policy)
                || !PilotAuthority.clearAimRay(level, core, pilot.getEyePosition(), target.getBoundingBox().getCenter())) {
            return null;
        }
        return MissileTarget.entity(target);
    }
}
