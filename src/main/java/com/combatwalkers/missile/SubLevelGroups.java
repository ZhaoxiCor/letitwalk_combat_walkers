package com.combatwalkers.missile;

import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.firecontrol.compat.sablelife.SableLifeTargetSource;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.firecontrol.sensor.SubLevelIndex;
import com.combatwalkers.iff.IffLifeBodies;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.content.WalkerHost;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.WeakHashMap;

/** Shared per scan tick. No world, block entity or physics object is kept in the snapshot. */
public final class SubLevelGroups {
    public record Group(Set<UUID> members, List<BlockPos> cores, UUID creatureId) {}
    public record Snapshot(long tick, Map<UUID, Group> byMember, List<Group> groups) {}
    private static final Map<ServerLevel, Snapshot> CACHE = new WeakHashMap<>();

    public static void clear() {
        CACHE.clear();
    }

    /** Reuse radar topology between sweeps, including after the launching walker goes offline. */
    static Snapshot recent(ServerLevel level, SubLevelContainer container) {
        Snapshot snapshot = CACHE.get(level);
        long now = level.getGameTime();
        return snapshot != null && now >= snapshot.tick()
                && now - snapshot.tick() < RadarCapability.DEFAULT_SCAN_INTERVAL_TICKS
                ? snapshot : scan(level, container);
    }

    public static Snapshot scan(ServerLevel level, SubLevelContainer container) {
        Snapshot snapshot = CACHE.get(level);
        if (snapshot == null || snapshot.tick() != level.getGameTime()) {
            snapshot = new SubLevelGroups().collect(level, container);
            CACHE.put(level, snapshot);
        }
        return snapshot;
    }

    private final Map<UUID, UUID> parents = new HashMap<>();
    private record Owner(UUID id, boolean life) {}
    private final Map<UUID, Owner> owners = new HashMap<>();

    private void claimWalker(WalkerCoreBlockEntity walker, UUID hull, Map<UUID, List<BlockPos>> cores) {
        if (walker == null || walker.isRemoved()) return;
        var pos = walker.getBlockPos().immutable();
        if (cores.getOrDefault(hull, List.of()).contains(pos)) return;
        cores.computeIfAbsent(hull, ignored -> new ArrayList<>()).add(pos);
        Owner owner = new Owner(walker.walkerId(), false);
        owners.put(hull, owner);
        for (UUID part : WalkerBodyFilter.subLevelIds(walker)) owners.put(part, owner);
    }

    private Snapshot collect(ServerLevel level, SubLevelContainer container) {
        List<ServerSubLevel> bodies = new ArrayList<>();
        Map<UUID, List<BlockPos>> cores = new HashMap<>();
        for (UUID id : SubLevelIndex.bodies(level, container)) {
            if (!(container.getSubLevel(id) instanceof ServerSubLevel body) || body.isRemoved()) continue;
            bodies.add(body);
            parents.put(id, id);
        }
        // Resolve explicit body ownership before processing physical links. A constraint
        // between distinct machines must never transfer IFF or cannon control.
        for (ServerSubLevel body : bodies) {
            var actors = body.getPlot().getBlockEntityActors();
            if (actors == null) continue;
            for (var actor : actors) {
                if (actor instanceof WalkerHost host) claimWalker(host.walker(), body.getUniqueId(), cores);
            }
        }
        SubLevelIndex.walkers(level, container).forEach((pos, member) -> {
            if (!owners.containsKey(member) && level.hasChunkAt(pos)) {
                claimWalker(WalkerCoreBlockEntity.at(level, pos), member, cores);
            }
        });
        if (SableLifeTargetSource.isAvailable() && !bodies.isEmpty()) {
            IffLifeBodies.owners(level, bodies, owners.keySet()).forEach((id, creature) ->
                    owners.putIfAbsent(id, new Owner(creature, true)));
        }
        Map<Owner, UUID> first = new HashMap<>();
        for (UUID id : parents.keySet()) {
            Owner owner = owners.get(id);
            if (owner != null) join(id, first.computeIfAbsent(owner, ignored -> id));
        }
        // Use the edges behind Sable's getConnectedChain in both directions. An
        // untracked or out-of-range intermediate body can still connect two visible bodies.
        for (ServerSubLevel body : bodies) {
            UUID id = body.getUniqueId();
            if (owners.containsKey(id)) continue;
            var actors = body.getPlot().getBlockEntityActors();
            if (actors == null) continue;
            for (var actor : actors) {
                var connections = actor.sable$getConnectionDependencies();
                if (connections != null) {
                    for (SubLevel other : connections) {
                        if (other != null && !other.isRemoved()) join(id, other.getUniqueId());
                    }
                }
            }
        }
        PhysicalLinks.forEach(level, this::join);
        Map<UUID, Group> groups = new HashMap<>();
        Map<UUID, Group> byMember = new HashMap<>();
        for (UUID id : parents.keySet()) {
            Owner owner = owners.get(id);
            Group group = groups.computeIfAbsent(root(id), key -> new Group(new TreeSet<>(), new ArrayList<>(),
                    owner != null && owner.life() ? owner.id() : null));
            byMember.put(id, group);
            group.members().add(id);
            group.cores().addAll(cores.getOrDefault(id, List.of()));
        }
        return new Snapshot(level.getGameTime(), byMember, List.copyOf(groups.values()));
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
        if (!Objects.equals(owners.get(a), owners.get(b))) return;
        UUID first = root(a);
        UUID second = root(b);
        // Deterministic representative regardless of which endpoint reported the link.
        if (first.compareTo(second) < 0) parents.put(second, first);
        else if (!first.equals(second)) parents.put(first, second);
    }
}
