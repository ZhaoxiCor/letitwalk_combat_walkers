package com.combatwalkers.content;

import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency;
import com.simibubi.create.content.redstone.link.controller.LinkedControllerServerHandler;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Server-side active wireless redstone channels triggered by REDSTONE_CHANNEL keys.
 * Mirrors let_it_walk's PilotStation.redstone: held frequency pairs are fed into Create's
 * LinkedControllerServerHandler (Create Redstone Link wireless redstone).
 */
public final class ChairRedstoneChannels {
    public record Owner(UUID player, BlockPos chair) {
        public Owner {
            chair = chair.immutable();
        }
    }

    private static final Map<ServerLevel, Map<Owner, List<RedstoneChannelPair>>> ACTIVE = new WeakHashMap<>();

    private ChairRedstoneChannels() {
    }

    public static void setActive(ServerLevel level, Owner owner, List<RedstoneChannelPair> pairs) {
        Map<Owner, List<RedstoneChannelPair>> owners = ACTIVE.computeIfAbsent(level, ignored -> new HashMap<>());
        List<RedstoneChannelPair> old = owners.getOrDefault(owner, List.of());
        List<RedstoneChannelPair> next = normalize(pairs);
        if (old.equals(next)) {
            return;
        }
        List<RedstoneChannelPair> removed = new ArrayList<>();
        for (RedstoneChannelPair pair : old) {
            if (!next.contains(pair)) {
                removed.add(pair);
            }
        }
        if (!removed.isEmpty()) {
            LinkedControllerServerHandler.receivePressed(level, owner.chair(), owner.player(),
                    toCouples(removed), false);
        }
        if (!next.isEmpty()) {
            LinkedControllerServerHandler.receivePressed(level, owner.chair(), owner.player(),
                    toCouples(next), true);
            owners.put(owner, next);
        } else {
            owners.remove(owner);
            if (owners.isEmpty()) {
                ACTIVE.remove(level);
            }
        }
    }

    private static List<RedstoneChannelPair> normalize(@Nullable List<RedstoneChannelPair> pairs) {
        if (pairs == null || pairs.isEmpty()) {
            return List.of();
        }
        List<RedstoneChannelPair> result = new ArrayList<>();
        for (RedstoneChannelPair pair : pairs) {
            if (pair == null || pair.isEmpty()) {
                continue;
            }
            RedstoneChannelPair normalized = new RedstoneChannelPair(pair.first(), pair.second());
            if (!result.contains(normalized)) {
                result.add(normalized);
                if (result.size() >= 64) {
                    break;
                }
            }
        }
        return result.isEmpty() ? List.of() : List.copyOf(result);
    }

    private static List<Couple<Frequency>> toCouples(List<RedstoneChannelPair> pairs) {
        List<Couple<Frequency>> result = new ArrayList<>(pairs.size());
        for (RedstoneChannelPair pair : pairs) {
            result.add(Couple.create(Frequency.of(pair.first()), Frequency.of(pair.second())));
        }
        return result;
    }

    /** Called every server tick to refresh held frequencies (Create entries expire after 30 ticks). */
    public static void tick() {
        if (ACTIVE.isEmpty()) {
            return;
        }
        for (ServerLevel level : List.copyOf(ACTIVE.keySet())) {
            Map<Owner, List<RedstoneChannelPair>> owners = ACTIVE.get(level);
            if (owners == null) {
                continue;
            }
            for (Map.Entry<Owner, List<RedstoneChannelPair>> entry : owners.entrySet()) {
                if (entry.getValue().isEmpty()) {
                    continue;
                }
                Owner owner = entry.getKey();
                LinkedControllerServerHandler.receivePressed(level, owner.chair(), owner.player(),
                        toCouples(entry.getValue()), true);
            }
        }
    }

    public static void clear(ServerLevel level, Owner owner) {
        if (ACTIVE.containsKey(level)) {
            setActive(level, owner, List.of());
        }
    }

    public static void clearChair(ServerLevel level, BlockPos chair) {
        Map<Owner, List<RedstoneChannelPair>> owners = ACTIVE.get(level);
        if (owners == null) {
            return;
        }
        for (Owner owner : List.copyOf(owners.keySet())) {
            if (owner.chair().equals(chair)) {
                setActive(level, owner, List.of());
            }
        }
    }

    public static void clearPlayer(ServerLevel level, UUID player) {
        Map<Owner, List<RedstoneChannelPair>> owners = ACTIVE.get(level);
        if (owners == null) {
            return;
        }
        for (Owner owner : List.copyOf(owners.keySet())) {
            if (owner.player().equals(player)) {
                setActive(level, owner, List.of());
            }
        }
    }

    public static void clearAll() {
        for (ServerLevel level : List.copyOf(ACTIVE.keySet())) {
            Map<Owner, List<RedstoneChannelPair>> owners = ACTIVE.get(level);
            if (owners == null) {
                continue;
            }
            for (Owner owner : List.copyOf(owners.keySet())) {
                setActive(level, owner, List.of());
            }
        }
        ACTIVE.clear();
    }
}
