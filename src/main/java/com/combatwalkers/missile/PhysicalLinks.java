package com.combatwalkers.missile;

import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.api.physics.constraint.FixedConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.GenericConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintHandle;
import dev.ryanhcode.sable.api.physics.constraint.RotaryConstraintConfiguration;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/** Tracks live Sable physical links between sub-level bodies without querying native handles. */
public final class PhysicalLinks {
    private static final Map<ServerLevel, IdentityHashMap<PhysicsConstraintHandle, Link>> LINKS = new HashMap<>();
    private static final IdentityHashMap<PhysicsConstraintHandle, ServerLevel> OWNERS = new IdentityHashMap<>();

    private PhysicalLinks() {
    }

    public static synchronized <T extends PhysicsConstraintHandle> void record(
            ServerLevel level, PhysicsPipelineBody body1, PhysicsPipelineBody body2,
            PhysicsConstraintConfiguration<T> configuration, T handle) {
        if (level == null || handle == null || !(body1 instanceof ServerSubLevel first)
                || !(body2 instanceof ServerSubLevel second) || first == second
                || first.isRemoved() || second.isRemoved() || !connectsBodies(configuration)) return;

        remove(handle);
        Link link = new Link(first.getUniqueId(), second.getUniqueId());
        LINKS.computeIfAbsent(level, ignored -> new IdentityHashMap<>()).put(handle, link);
        OWNERS.put(handle, level);
    }

    private static boolean connectsBodies(PhysicsConstraintConfiguration<?> configuration) {
        if (configuration instanceof FixedConstraintConfiguration
                || configuration instanceof RotaryConstraintConfiguration) return true;
        return configuration instanceof GenericConstraintConfiguration generic
                && !generic.lockedAxes().isEmpty();
    }

    /** Removes a link when its owner invokes the public handle's remove method. */
    public static synchronized void remove(PhysicsConstraintHandle handle) {
        ServerLevel owner = OWNERS.remove(handle);
        if (owner == null) return;
        IdentityHashMap<PhysicsConstraintHandle, Link> links = LINKS.get(owner);
        if (links == null) return;
        links.remove(handle);
        if (links.isEmpty()) LINKS.remove(owner);
    }

    /** Removes all links touching a body before Sable removes that body from its Rapier scene. */
    public static synchronized void removeBody(ServerLevel level, UUID body) {
        IdentityHashMap<PhysicsConstraintHandle, Link> links = LINKS.get(level);
        if (links == null) return;
        var iterator = links.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<PhysicsConstraintHandle, Link> entry = iterator.next();
            Link link = entry.getValue();
            if (body.equals(link.first) || body.equals(link.second)) {
                OWNERS.remove(entry.getKey());
                iterator.remove();
            }
        }
        if (links.isEmpty()) LINKS.remove(level);
    }

    /** Enumerates each undirected connected-body pair once. */
    public static void forEach(ServerLevel level, BiConsumer<UUID, UUID> consumer) {
        Set<Pair> pairs = new LinkedHashSet<>();
        synchronized (PhysicalLinks.class) {
            IdentityHashMap<PhysicsConstraintHandle, Link> links = LINKS.get(level);
            if (links == null) return;
            for (Link link : links.values()) pairs.add(Pair.of(link.first, link.second));
        }
        for (Pair pair : pairs) consumer.accept(pair.first, pair.second);
    }

    /** Clears Java-side observations at level shutdown or Rapier scene disposal. */
    public static synchronized void clear(ServerLevel level) {
        IdentityHashMap<PhysicsConstraintHandle, Link> links = LINKS.remove(level);
        if (links == null) return;
        for (PhysicsConstraintHandle handle : new ArrayList<>(links.keySet())) OWNERS.remove(handle);
    }

    private record Link(UUID first, UUID second) {
    }

    private record Pair(UUID first, UUID second) {
        private static Pair of(UUID first, UUID second) {
            return first.compareTo(second) <= 0 ? new Pair(first, second) : new Pair(second, first);
        }
    }
}
