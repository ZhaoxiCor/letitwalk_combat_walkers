package com.combatwalkers.armament.compat.createbigcannons;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
 * Event-fed registry of CBC mount proxies that currently hold a valid binding
 * to an adjacent cannon mount in the same Sable sub-level. Walkers discover
 * armament stations exclusively through this registry, so a mount without a
 * bound proxy is never offered to the coordinator and stays native.
 *
 * <p>Every structural change (bind, unbind, proxy load/removal, bound mount
 * removal) bumps a monotonic revision so the armament coordinator re-resolves
 * its mounted stations on the next tick.</p>
 */
public final class CbcMountProxyRegistry {
    public record Entry(BlockPos proxyPos, BlockPos mountPos, UUID subLevelId) {
        public Entry {
            proxyPos = proxyPos.immutable();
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

    private CbcMountProxyRegistry() {
    }

    public static long revision(ServerLevel level) {
        State state = STATES.get(level);
        return state == null ? 0L : state.revision;
    }

    public static Snapshot snapshot(ServerLevel level) {
        State state = STATES.get(level);
        return state == null ? EMPTY : new Snapshot(state.revision, List.copyOf(state.entries.values()));
    }

    /** Re-evaluates one proxy. Unchanged entries are no-ops and do not bump the revision. */
    public static void refresh(CbcMountProxyBlockEntity proxy) {
        if (!(proxy.getLevel() instanceof ServerLevel level)) {
            return;
        }
        BlockPos proxyPos = proxy.getBlockPos().immutable();
        Entry next = activeEntry(proxy, level);
        State state = STATES.get(level);
        Entry previous = state == null ? null : state.entries.get(proxyPos);
        if (Objects.equals(previous, next)) {
            return;
        }
        if (state == null) {
            state = new State();
            STATES.put(level, state);
        }
        if (next == null) {
            state.entries.remove(proxyPos);
        } else {
            state.entries.put(proxyPos, next);
        }
        state.revision++;
    }

    /** Drops one proxy from the registry (server stop, unbind, block-entity removal). */
    public static void remove(CbcMountProxyBlockEntity proxy) {
        if (!(proxy.getLevel() instanceof ServerLevel level)) {
            return;
        }
        State state = STATES.get(level);
        if (state == null || state.entries.remove(proxy.getBlockPos()) == null) {
            return;
        }
        state.revision++;
    }

    /**
     * True when another proxy in this level already holds a valid binding to
     * {@code mountPos}. Used to keep the proxy-to-mount relation one-to-one.
     * Adjacent proxies that are bound but not yet in the registry (for example
     * during world load) are checked live as well.
     */
    public static boolean isMountBoundByOther(ServerLevel level, BlockPos proxyPos, BlockPos mountPos) {
        State state = STATES.get(level);
        if (state != null) {
            for (Entry entry : state.entries.values()) {
                if (entry.mountPos().equals(mountPos) && !entry.proxyPos().equals(proxyPos)) {
                    return true;
                }
            }
        }
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = mountPos.relative(direction);
            if (neighbor.equals(proxyPos)) {
                continue;
            }
            if (level.getBlockEntity(neighbor) instanceof CbcMountProxyBlockEntity other
                    && other.isBoundTo(mountPos)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Called when a CBC mount block entity is removed. Every adjacent proxy
     * bound to it drops its binding; takeover on a removed mount is irrelevant
     * and needs no parking.
     */
    public static void onMountRemoved(BlockEntity mount) {
        if (!(mount.getLevel() instanceof ServerLevel level)) {
            return;
        }
        BlockPos mountPos = mount.getBlockPos();
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = mountPos.relative(direction);
            if (level.getBlockEntity(neighbor) instanceof CbcMountProxyBlockEntity proxy
                    && proxy.isBoundTo(mountPos)) {
                proxy.onBoundMountRemoved();
            }
        }
    }

    public static void clearAll() {
        STATES.clear();
    }

    @Nullable
    private static Entry activeEntry(CbcMountProxyBlockEntity proxy, ServerLevel level) {
        if (proxy.isRemoved() || !proxy.isAcceptingControl()) {
            return null;
        }
        BlockPos mountPos = proxy.boundMountPos();
        if (mountPos == null) {
            return null;
        }
        SubLevel sub = Sable.HELPER.getContaining(level, proxy.getBlockPos());
        if (sub == null || sub.isRemoved()) {
            return null;
        }
        return new Entry(proxy.getBlockPos(), mountPos, sub.getUniqueId());
    }
}
