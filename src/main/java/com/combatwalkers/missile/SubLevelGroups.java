package com.combatwalkers.missile;

import com.combatwalkers.content.WalkerBodyFilter;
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
    private record Snapshot(long tick, List<Group> groups) {}
    private static final Map<ServerLevel, Snapshot> CACHE = new WeakHashMap<>();

    static List<Group> scan(ServerLevel level, SubLevelContainer container) {
        Snapshot snapshot = CACHE.get(level);
        if (snapshot == null || snapshot.tick() != level.getGameTime()) {
            snapshot = new Snapshot(level.getGameTime(), new SubLevelGroups().collect(level, container));
            CACHE.put(level, snapshot);
        }
        return snapshot.groups();
    }

    private final Map<UUID, UUID> parents = new HashMap<>();

    private List<Group> collect(ServerLevel level, SubLevelContainer container) {
        List<ServerSubLevel> bodies = new ArrayList<>();
        Map<UUID, List<BlockPos>> cores = new HashMap<>();
        for (SubLevel sub : container.getAllSubLevels()) {
            if (!(sub instanceof ServerSubLevel body) || body.isRemoved()) continue;
            bodies.add(body);
            parents.put(body.getUniqueId(), body.getUniqueId());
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
        for (UUID id : parents.keySet()) {
            Group group = groups.computeIfAbsent(root(id), key -> new Group(new HashSet<>(), new ArrayList<>()));
            group.members().add(id);
            group.cores().addAll(cores.getOrDefault(id, List.of()));
        }
        return List.copyOf(groups.values());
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
