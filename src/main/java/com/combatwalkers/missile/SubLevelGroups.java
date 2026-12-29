package com.combatwalkers.missile;

import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.firecontrol.sensor.SubLevelIndex;
import dev.letitwalk.content.WalkerHost;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** Shared per scan tick. No world, block entity or physics object is kept in the snapshot. */
final class SubLevelGroups {
    record Group(Set<UUID> members, List<BlockPos> cores) {}
    record Snapshot(long tick, Map<UUID, Group> byMember, Map<UUID, List<Group>> byPilot) {}
    private static final Map<ServerLevel, Snapshot> CACHE = new WeakHashMap<>();

    /** Reuse radar topology between sweeps, including after the launching walker goes offline. */
    static Snapshot recent(ServerLevel level, SubLevelContainer container) {
        Snapshot snapshot = CACHE.get(level);
        long now = level.getGameTime();
        return snapshot != null && now >= snapshot.tick()
                && now - snapshot.tick() < RadarCapability.DEFAULT_SCAN_INTERVAL_TICKS
                ? snapshot : scan(level, container);
    }

    static Snapshot scan(ServerLevel level, SubLevelContainer container) {
        Snapshot snapshot = CACHE.get(level);
        if (snapshot == null || snapshot.tick() != level.getGameTime()) {
            snapshot = new SubLevelGroups().collect(level, container);
            CACHE.put(level, snapshot);
        }
        return snapshot;
    }

    private final Map<UUID, UUID> parents = new HashMap<>();

    private Snapshot collect(ServerLevel level, SubLevelContainer container) {
        List<ServerSubLevel> bodies = new ArrayList<>();
        Map<UUID, List<BlockPos>> cores = new HashMap<>();
        for (UUID id : SubLevelIndex.bodies(level, container)) {
            if (!(container.getSubLevel(id) instanceof ServerSubLevel body) || body.isRemoved()) continue;
            bodies.add(body);
            parents.put(id, id);
        }
        // Use the edges behind Sable's getConnectedChain in both directions. An
        // untracked or out-of-range intermediate body can still connect two visible bodies.
        for (ServerSubLevel body : bodies) {
            UUID id = body.getUniqueId();
            var actors = body.getPlot().getBlockEntityActors();
            if (actors == null) continue;
            for (var actor : actors) {
                var connections = actor.sable$getConnectionDependencies();
                if (connections != null) {
                    for (SubLevel other : connections) {
                        if (other != null && !other.isRemoved()) join(id, other.getUniqueId());
                    }
                }
                // LIW advertises legs as loading dependencies. Only use its actual
                // segments and joints, never generic co-loading or AABB overlap.
                if (actor instanceof WalkerHost host) {
                    var walker = host.walker();
                    if (walker == null || walker.isRemoved()) continue;
                    cores.computeIfAbsent(id, ignored -> new ArrayList<>()).add(walker.getBlockPos().immutable());
                    for (UUID part : WalkerBodyFilter.subLevelIds(walker)) join(id, part);
                }
            }
        }
        PhysicalLinks.forEach(level, this::join);
        Map<UUID, Group> groups = new HashMap<>();
        Map<UUID, Group> byMember = new HashMap<>();
        for (UUID id : parents.keySet()) {
            Group group = groups.computeIfAbsent(root(id), key -> new Group(new HashSet<>(), new ArrayList<>()));
            byMember.put(id, group);
            group.members().add(id);
            group.cores().addAll(cores.getOrDefault(id, List.of()));
        }
        // Keep untracked links in the topology, but visit only groups sent to this pilot on a sweep.
        Map<UUID, List<Group>> byPilot = new HashMap<>();
        Set<UUID> viewers = new HashSet<>();
        for (Group group : groups.values()) {
            viewers.clear();
            for (UUID member : group.members()) {
                if (container.getSubLevel(member) instanceof ServerSubLevel body) {
                    viewers.addAll(body.getTrackingPlayers());
                }
            }
            for (UUID viewer : viewers) {
                byPilot.computeIfAbsent(viewer, ignored -> new ArrayList<>()).add(group);
            }
        }
        return new Snapshot(level.getGameTime(), byMember, byPilot);
    }

    private UUID root(UUID id) {
        while (!parents.get(id).equals(id)) {
            UUID next = parents.get(parents.get(id));
            parents.put(id, next);
            id = next;
        }
        return id;
    }

    private void join(UUID a, UUID b) {
        if (!parents.containsKey(a) || !parents.containsKey(b)) return;
        UUID first = root(a);
        UUID second = root(b);
        // Deterministic representative regardless of which endpoint reported the link.
        if (first.compareTo(second) < 0) parents.put(second, first);
        else if (!first.equals(second)) parents.put(first, second);
    }
}
