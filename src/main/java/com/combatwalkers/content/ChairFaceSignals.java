package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Virtual weak redstone output on marked block faces, modelled after SableLife's
 * wireless-channel output faces. A marked face is converted to the adjacent cell
 * (blockPos.relative(face)) emitting toward the marked block from that side, so the
 * marked block receives weak power from the chosen face.
 *
 * Values are queried by BlockStateBaseMixin#getSignal.
 */
public final class ChairFaceSignals {
    public record SignalFace(BlockPos pos, Direction outward) {
        public SignalFace {
            pos = pos.immutable();
        }
    }

    public record Owner(UUID player, BlockPos chair) {
        public Owner {
            chair = chair.immutable();
        }
    }

    private static final Map<ServerLevel, Map<Owner, Map<SignalFace, Integer>>> SOURCES = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<SignalFace, Map<Owner, Integer>>> INDEX = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<Owner, Long>> EXPIRY = new WeakHashMap<>();
    private static final int TIMEOUT_TICKS = 30;

    private ChairFaceSignals() {
    }

    public static void setActive(ServerLevel level, Owner owner, Map<SignalFace, Integer> faces) {
        if (faces.isEmpty()) {
            Map<Owner, Long> expiry = EXPIRY.get(level);
            if (expiry != null) {
                expiry.remove(owner);
                if (expiry.isEmpty()) {
                    EXPIRY.remove(level);
                }
            }
        } else {
            EXPIRY.computeIfAbsent(level, ignored -> new HashMap<>())
                    .put(owner, level.getGameTime() + TIMEOUT_TICKS);
        }
        Map<Owner, Map<SignalFace, Integer>> owners = SOURCES.computeIfAbsent(level, ignored -> new HashMap<>());
        Map<SignalFace, Integer> old = owners.getOrDefault(owner, Map.of());
        Map<SignalFace, Integer> next = faces.isEmpty() ? Map.of() : Map.copyOf(faces);
        if (old.equals(next)) {
            return;
        }
        if (next.isEmpty()) {
            owners.remove(owner);
            if (owners.isEmpty()) {
                SOURCES.remove(level);
            }
        } else {
            owners.put(owner, next);
        }

        Map<SignalFace, Map<Owner, Integer>> index = INDEX.computeIfAbsent(level, ignored -> new HashMap<>());
        Set<SignalFace> changed = new HashSet<>(old.keySet());
        changed.addAll(next.keySet());
        boolean running = level.getServer() != null && level.getServer().isRunning();

        for (SignalFace face : changed) {
            int before = aggregate(index.get(face));
            if (next.containsKey(face)) {
                index.computeIfAbsent(face, ignored -> new HashMap<>()).put(owner, next.get(face));
            } else {
                Map<Owner, Integer> publishers = index.get(face);
                if (publishers != null) {
                    publishers.remove(owner);
                    if (publishers.isEmpty()) {
                        index.remove(face);
                    }
                }
            }
            int after = aggregate(index.get(face));
            if (running && before != after) {
                notifyBlock(level, face);
            }
        }
        if (index.isEmpty()) {
            INDEX.remove(level);
        }
    }

    /** Drops marked-face outputs whose client stopped refreshing its held set. */
    public static void tick() {
        if (EXPIRY.isEmpty()) {
            return;
        }
        for (ServerLevel level : Set.copyOf(EXPIRY.keySet())) {
            Map<Owner, Long> expiry = EXPIRY.get(level);
            if (expiry == null) {
                continue;
            }
            long now = level.getGameTime();
            for (Map.Entry<Owner, Long> entry : Map.copyOf(expiry).entrySet()) {
                if (entry.getValue() <= now) {
                    clear(level, entry.getKey());
                }
            }
        }
    }

    private static int aggregate(@Nullable Map<Owner, Integer> publishers) {
        if (publishers == null) {
            return 0;
        }
        int max = 0;
        for (int value : publishers.values()) {
            if (value > max) {
                max = value;
            }
        }
        return max;
    }

    private static void notifyBlock(ServerLevel level, SignalFace face) {
        BlockPos source = face.pos();
        BlockPos receiver = source.relative(face.outward());
        if (level.hasChunkAt(source) && level.hasChunkAt(receiver)) {
            level.neighborChanged(receiver, level.getBlockState(source).getBlock(), source);
        }
    }

    public static int signal(ServerLevel level, BlockPos pos, Direction query) {
        Map<SignalFace, Map<Owner, Integer>> index = INDEX.get(level);
        if (index == null) {
            return 0;
        }
        Map<Owner, Integer> publishers = index.get(new SignalFace(pos, query.getOpposite()));
        return aggregate(publishers);
    }

    public static void clear(ServerLevel level, Owner owner) {
        if (SOURCES.containsKey(level)) {
            setActive(level, owner, Map.of());
        }
    }

    public static void clearChair(ServerLevel level, BlockPos chair) {
        Map<Owner, Map<SignalFace, Integer>> owners = SOURCES.get(level);
        if (owners == null) {
            return;
        }
        for (Owner owner : Set.copyOf(owners.keySet())) {
            if (owner.chair().equals(chair)) {
                setActive(level, owner, Map.of());
            }
        }
    }

    public static void clearPlayer(ServerLevel level, UUID player) {
        Map<Owner, Map<SignalFace, Integer>> owners = SOURCES.get(level);
        if (owners == null) {
            return;
        }
        for (Owner owner : Set.copyOf(owners.keySet())) {
            if (owner.player().equals(player)) {
                setActive(level, owner, Map.of());
            }
        }
    }

    public static void clearAll() {
        SOURCES.clear();
        INDEX.clear();
        EXPIRY.clear();
    }
}
