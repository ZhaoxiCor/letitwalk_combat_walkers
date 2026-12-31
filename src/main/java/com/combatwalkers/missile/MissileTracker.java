package com.combatwalkers.missile;

import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.contract.WeaponStation.MissileReadiness;
import com.combatwalkers.armament.runtime.LoadAdmission;
import com.combatwalkers.config.CombatWalkersConfig;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.firecontrol.sensor.TargetCandidates;
import com.combatwalkers.iff.IffRelation;
import com.combatwalkers.iff.IffService;
import com.combatwalkers.missile.MissileTargets.LockCone;
import com.combatwalkers.network.PilotAuthority;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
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
    private Map<Integer, IffRelation> relations = Map.of();
    private List<MissileLock> locks = List.of();

    public @Nullable Integer primaryId() { return primary; }
    public Map<Integer, IffRelation> relations() { return relations; }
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
        relations = Map.of();
        locks = List.of();
        lastScan = Long.MIN_VALUE;
    }

    public void prefer(ServerPlayer pilot, int entityId) {
        // Resolve the actual marked ID against the live world before allocating a station.
        if (!pilot.getUUID().equals(pilotId)) return;
        requested = entityId;
    }

    /** Validate current locks every tick. Only the area search runs at the radar scan cadence. */
    public Map<StationId, MissileTarget> update(ServerLevel level, WalkerCoreBlockEntity core, ServerPlayer pilot,
                                         EngagementPolicy policy, WalkerWeaponState state,
                                         Iterable<WeaponStation> stations, LoadAdmission.Result reservation,
                                         TargetCandidates candidates) {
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
        // Keep contacts and the pilot identity available even with no lock slots.
        if (mounts.isEmpty()) tracks.clear();
        double configuredRange = MissileSettings.range(level);
        LockCone cone = LockCone.fromCore(level, core, configuredRange);
        boolean scan = lastScan == Long.MIN_VALUE || now - lastScan >= RadarCapability.DEFAULT_SCAN_INTERVAL_TICKS
                || range != configuredRange;
        Map<Integer, Vec3> points = scan ? new LinkedHashMap<>() : Map.of();
        Map<Integer, IffRelation> entities = scan ? new LinkedHashMap<>() : Map.of();
        Set<Integer> tracked = Set.of();
        if (scan) {
            lastScan = now;
            range = configuredRange;
            tracked = tracks.entrySet().stream().filter(entry -> mounts.containsKey(entry.getKey()))
                    .map(entry -> entry.getValue().target()).collect(java.util.stream.Collectors.toSet());
            radar.scan(pilot, core, policy, cone, points, tracked, primary);
            // The HUD needs server classifications even without a launcher or a free slot.
            // Only send IDs the pilot already watches. Positions stay client-side.
            Iterable<? extends Entity> nearby = level.players();
            if (CombatWalkersConfig.IFF_LOCK_MOBS.get()) {
                double watchRange = (level.getServer().getPlayerList().getViewDistance() + 1) * 16.0;
                candidates.includeMissiles(pilot.getEyePosition(), watchRange);
                candidates.includeMissiles(cone.origin(), cone.range());
                nearby = candidates.missileEntities();
            }
            for (Entity entity : nearby) {
                IffRelation relation = identify(core, pilot, entity);
                if (relation == IffRelation.EXCLUDED || !watched(pilot, entity)) continue;
                entities.put(entity.getId(), relation);
                points.put(entity.getId(), entity.getBoundingBox().getCenter());
            }
        }

        if (primary != null && !markable(level, core, pilot, primary)) primary = null;
        if (requested != null) {
            Entity entity = requested < 0 ? null : level.getEntity(requested);
            boolean excluded = entity != null && !allowed(core, pilot, entity);
            boolean selected = requested < 0
                    ? subLevelIds.contains(requested) && radar.mark(requested, pilot, core, policy)
                    : entity != null && !excluded && PilotAuthority.clearAimRay(level, core, pilot.getEyePosition(),
                            entity.getBoundingBox().getCenter());
            if (selected) {
                primary = requested;
            }
            notifyPilot(pilot, selected ? "selected" : excluded ? "excluded" : "unavailable");
            requested = null;
        }
        if (mounts.isEmpty()) {
            primaryStation = null;
            locks = List.of();
            radar.releaseExcept(primary, Set.of());
            if (scan) updateDisplay(rank(pilot, points, false), Set.of(), entities);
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
        // A marked but off-axis target still owns the first slot. Never retry a failed track in the same sweep.
        int occupied = tracks.size() + (primary != null && !tracks.containsKey(primaryStation) ? 1 : 0);
        boolean acquire = scan && occupied < Math.min(mounts.size(), MAX_TARGETS);
        List<Integer> ranked = scan ? rank(pilot, points, acquire) : List.of();
        var remaining = acquire ? ranked.iterator() : Collections.<Integer>emptyIterator();
        int entityBudget = MAX_TARGETS;
        Map<StationId, MissileTarget> assignments = new LinkedHashMap<>();
        List<MissileLock> snapshot = new ArrayList<>();
        for (StationId id : order) {
            if (snapshot.size() >= MAX_TARGETS) break;
            Track track = tracks.get(id);
            if (id.equals(primaryStation) && primary != null && track == null) continue;
            while (track == null && remaining.hasNext()) {
                int candidate = remaining.next();
                if (tracked.contains(candidate) || (primary != null && candidate == primary)) continue;
                MissileTarget target;
                if (candidate < 0) {
                    if (!radar.canAcquire(candidate)) continue;
                    target = radar.resolve(candidate, pilot, core, policy, cone);
                } else {
                    if (entityBudget <= 0 || !entities.get(candidate).canLock()
                            || !cone.contains(points.get(candidate))) continue;
                    Entity entity = level.getEntity(candidate);
                    if (entity == null) continue;
                    entityBudget--;
                    target = PilotAuthority.clearAimRay(level, core, cone.origin(), points.get(candidate))
                            ? MissileTarget.entity(entity) : null;
                }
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
            MissileThreats.track(level, visible.get(track.target()), lock.locked());
            if (lock.locked()) assignments.put(id, visible.get(track.target()));
        }
        locks = List.copyOf(snapshot);
        radar.releaseExcept(primary, visible.keySet());
        if (scan) updateDisplay(ranked, visible.keySet(), entities);
        return assignments;
    }

    private static List<Integer> rank(ServerPlayer pilot, Map<Integer, Vec3> points, boolean acquire) {
        // Without an open slot, all contacts fit unless the HUD itself needs prioritization.
        if (!acquire && points.size() <= MAX_TARGETS) return List.copyOf(points.keySet());
        Vec3 eye = pilot.getEyePosition();
        Vec3 look = pilot.getViewVector(1);
        Map<Integer, Double> offsets = new LinkedHashMap<>();
        points.forEach((id, point) -> offsets.put(id, MissileTargets.crosshairDistanceSq(look, point.subtract(eye))));
        List<Integer> ranked = new ArrayList<>(points.keySet());
        ranked.sort(Comparator.<Integer>comparingDouble(offsets::get).thenComparingInt(Integer::intValue));
        return ranked;
    }

    /** Apply the HUD cap after acquisition. Hidden centers must not crowd out an actual lock. */
    private void updateDisplay(List<Integer> ranked, Set<Integer> assigned, Map<Integer, IffRelation> entities) {
        var contacts = ranked.stream().filter(id -> id < 0);
        if (ranked.size() > MAX_TARGETS) {
            contacts = contacts.sorted(Comparator.comparingInt(id -> id.equals(primary) ? 0 : assigned.contains(id) ? 1
                    : radar.canAcquire(id) ? 2 : 3)).limit(MAX_TARGETS);
        }
        // Keep packet order stable when only the pilot's reticle ranking changed.
        subLevelIds = contacts.sorted().toList();
        Map<Integer, IffRelation> displayed = new LinkedHashMap<>();
        for (int id : subLevelIds) displayed.put(id, radar.relation(id));
        var entityIds = ranked.stream().filter(id -> id >= 0);
        if (entities.size() > MAX_TARGETS) {
            entityIds = entityIds.sorted(Comparator.comparingInt(id ->
                    id.equals(primary) ? 0 : assigned.contains(id) ? 1 : 2)).limit(MAX_TARGETS);
        }
        entityIds.forEach(id -> displayed.put(id, entities.get(id)));
        relations = Map.copyOf(displayed);
    }

    private static void notifyPilot(ServerPlayer pilot, String result) {
        pilot.displayClientMessage(Component.translatable("message.letitwalk_combat_walkers.missile." + result), true);
    }

    private boolean markable(ServerLevel level, WalkerCoreBlockEntity core, ServerPlayer pilot, int id) {
        if (id < 0) return radar.stillLockable(id, level, core);
        Entity entity = level.getEntity(id);
        return entity != null && allowed(core, pilot, entity);
    }

    private boolean allowed(WalkerCoreBlockEntity core, ServerPlayer pilot, Entity e) {
        return identify(core, pilot, e).canLock() && watched(pilot, e);
    }

    private IffRelation identify(WalkerCoreBlockEntity core, ServerPlayer pilot, Entity e) {
        if (!(e instanceof LivingEntity) || !MissileTargets.isContact(pilot, e) || !e.isPickable()) {
            return IffRelation.EXCLUDED;
        }
        return IffService.relation(pilot.serverLevel(), core.getBlockPos(), e);
    }

    private boolean watched(ServerPlayer pilot, Entity e) {
        return pilot.serverLevel().getChunkSource().chunkMap.getPlayersWatching(e).contains(pilot);
    }

    @Nullable
    private MissileTarget resolve(ServerLevel level, WalkerCoreBlockEntity core, ServerPlayer pilot,
                                  int id, EngagementPolicy policy, LockCone cone) {
        if (id < 0) return radar.resolve(id, pilot, core, policy, cone);
        Entity target = level.getEntity(id);
        if (target == null || !cone.contains(target.getBoundingBox().getCenter())
                || !allowed(core, pilot, target)
                || !PilotAuthority.clearAimRay(level, core, cone.origin(), target.getBoundingBox().getCenter())) {
            return null;
        }
        return MissileTarget.entity(target);
    }
}
