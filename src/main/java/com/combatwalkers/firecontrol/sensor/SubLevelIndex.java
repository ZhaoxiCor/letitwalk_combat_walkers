package com.combatwalkers.firecontrol.sensor;

import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Server thread only. Share one enumeration per dimension and tick, without retaining physics bodies. */
public final class SubLevelIndex {
    private static final Map<ServerLevel, SubLevelIndex> CACHE = new WeakHashMap<>();
    private final long tick;
    private final List<UUID> bodies;
    private Map<BlockPos, UUID> walkers;

    private SubLevelIndex(long tick, SubLevelContainer container) {
        this.tick = tick;
        List<UUID> ids = new ArrayList<>();
        for (SubLevel sub : container.getAllSubLevels()) {
            if (sub instanceof ServerSubLevel body && !body.isRemoved()) ids.add(body.getUniqueId());
        }
        bodies = List.copyOf(ids);
    }

    private static SubLevelIndex current(ServerLevel level, SubLevelContainer container) {
        SubLevelIndex index = CACHE.get(level);
        if (index == null || index.tick != level.getGameTime()) {
            index = new SubLevelIndex(level.getGameTime(), container);
            CACHE.put(level, index);
        }
        return index;
    }

    public static List<UUID> bodies(ServerLevel level, SubLevelContainer container) {
        return current(level, container).bodies;
    }

    /** Keep the same first representative as a direct scan. Only needed with walker targeting enabled. */
    public static Map<BlockPos, UUID> walkers(ServerLevel level, SubLevelContainer container) {
        SubLevelIndex index = current(level, container);
        if (index.walkers == null) {
            Map<BlockPos, UUID> byCore = new LinkedHashMap<>();
            for (UUID id : index.bodies) {
                SubLevel sub = container.getSubLevel(id);
                if (sub == null || sub.isRemoved()) continue;
                BlockPos core = WalkerTracker.coreOf(sub);
                if (core != null) byCore.putIfAbsent(core.immutable(), id);
            }
            index.walkers = Collections.unmodifiableMap(byCore);
        }
        return index.walkers;
    }
}
