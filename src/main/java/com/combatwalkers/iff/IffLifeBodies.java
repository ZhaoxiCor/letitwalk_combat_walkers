package com.combatwalkers.iff;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.sablelife.heart.HeartState;
import dev.sablelife.ownership.BodyOwnership;
import dev.sablelife.ownership.LoadedCoreIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** Optional SableLife bridge. Only physical ownership and life state are consulted. */
public final class IffLifeBodies {
    private record Probe(long tick, @Nullable BlockPos sample) {}
    private static final Map<ServerLevel, Map<UUID, Probe>> PROBES = new WeakHashMap<>();

    private IffLifeBodies() {}

    public static Map<UUID, UUID> owners(ServerLevel level, Collection<ServerSubLevel> bodies, Set<UUID> walkers) {
        Map<UUID, Probe> cache = PROBES.computeIfAbsent(level, ignored -> new HashMap<>());
        BodyOwnership ownership = BodyOwnership.get(level);
        Map<UUID, UUID> result = new HashMap<>();
        long now = level.getGameTime();
        // The core may be inactive or its blueprint may still be settling. Never
        // treat that body as an ordinary, operational ship in the meantime.
        for (var heart : LoadedCoreIndex.all(level)) {
            var body = Sable.HELPER.getContaining(level, heart.getBlockPos());
            if (body != null && !body.isRemoved()) result.put(body.getUniqueId(), heart.creatureId());
        }
        // bodyIds() visits every block owned by every heart. Instead, keep one
        // witness per limb and re-read its owner directly, even if the heart has
        // unloaded. A missing heart then fails the operational check below.
        for (ServerSubLevel body : bodies) {
            UUID member = body.getUniqueId();
            if (walkers.contains(member) || result.containsKey(member)) continue;
            Probe probe = cache.get(member);
            if (probe != null && now >= probe.tick()) {
                if (probe.sample() == null && now - probe.tick() < 5) continue;
                if (probe.sample() != null && Sable.HELPER.getContaining(level, probe.sample()) == body) {
                    UUID current = ownership.owner(probe.sample());
                    if (current != null) {
                        result.put(member, current);
                        continue;
                    }
                }
            }
            BlockPos sample = sample(ownership, body);
            cache.put(member, new Probe(now, sample));
            if (sample != null) result.put(member, ownership.owner(sample));
        }
        var container = SubLevelContainer.getContainer(level);
        if (container != null) cache.keySet().removeIf(id -> container.getSubLevel(id) == null);
        return result;
    }

    @Nullable
    private static BlockPos sample(BodyOwnership ownership, ServerSubLevel body) {
        for (var holder : body.getPlot().getLoadedChunks()) {
            var chunk = holder.getChunk();
            if (chunk == null) continue;
            for (BlockPos pos : chunk.getBlockEntities().keySet()) {
                if (ownership.owner(pos) != null) return pos.immutable();
            }
            for (long packed : ownership.recordsInChunk(chunk.getPos().toLong())) {
                BlockPos pos = BlockPos.of(packed);
                if (ownership.owner(pos) != null) return pos;
            }
        }
        return null;
    }

    static boolean operational(ServerLevel level, UUID id) {
        var heart = LoadedCoreIndex.findLoaded(level, id);
        return heart != null && heart.operational() && heart.health().state() == HeartState.ALIVE;
    }

    static void clear() {
        PROBES.clear();
    }
}
