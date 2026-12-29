package com.combatwalkers.armament.compat.createbigcannons;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Event-fed active mounted-cannon registry. CBC lifecycle hooks refresh one
 * mount when it is assembled, attached, disassembled or removed. Walkers read
 * this cache by revision instead of repeatedly scanning Sable plot volumes.
 */
public final class CbcCannonMountRegistry {
    public record Entry(BlockPos mountPos, UUID subLevelId) {
        public Entry {
            mountPos = mountPos.immutable();
            Objects.requireNonNull(subLevelId, "subLevelId");
        }
    }

    public record Snapshot(long revision, List<Entry> entries) {
    }

    private static final class State {
        private long revision;
        private final Map<BlockPos, Entry> entries = new LinkedHashMap<>();
    }

    private static final Map<ServerLevel, State> STATES = new WeakHashMap<>();
    private static final Snapshot EMPTY = new Snapshot(0L, List.of());

    private CbcCannonMountRegistry() {
    }

    public static long revision(ServerLevel level) {
        State state = STATES.get(level);
        return state == null ? 0L : state.revision;
    }

    public static Snapshot snapshot(ServerLevel level) {
        State state = STATES.get(level);
        return state == null ? EMPTY : new Snapshot(state.revision, List.copyOf(state.entries.values()));
    }

    /**
     * Re-evaluates only this mount. A revision bump means the active set
     * changed; repeated hooks for an unchanged mount are no-ops.
     */
    public static void refresh(BlockEntity mount) {
        if (!(mount.getLevel() instanceof ServerLevel level)) {
            return;
        }
        BlockPos pos = mount.getBlockPos().immutable();
        Entry next = activeEntry(mount);
        State state = STATES.get(level);
        Entry previous = state == null ? null : state.entries.get(pos);
        if (Objects.equals(previous, next)) {
            return;
        }
        if (state == null) {
            state = new State();
            STATES.put(level, state);
        }
        if (next == null) {
            state.entries.remove(pos);
        } else {
            state.entries.put(pos, next);
        }
        state.revision++;
    }

    @Nullable
    private static Entry activeEntry(BlockEntity mount) {
        if (mount.isRemoved() || !(mount instanceof CbcFireControlMount control)
                || CbcCannonMountStationFactory.mountedHead(control) == null) {
            return null;
        }
        SubLevel sub = Sable.HELPER.getContaining(mount);
        if (sub == null || sub.isRemoved()) {
            return null;
        }
        return new Entry(mount.getBlockPos(), sub.getUniqueId());
    }

    public static void clearAll() {
        STATES.clear();
    }
}
