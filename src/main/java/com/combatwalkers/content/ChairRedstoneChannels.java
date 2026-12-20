package com.combatwalkers.content;

import com.simibubi.create.Create;
import com.simibubi.create.content.redstone.link.IRedstoneLinkable;
import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler.Frequency;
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
 * Each held frequency pair owns a persistent Create Redstone Link entry (15 strength)
 * that lives in Create's network until the key is released, the chair is removed or the
 * player logs out. No per-tick timeout refresh is required.
 */
public final class ChairRedstoneChannels {
    public record Owner(UUID player, BlockPos chair) {
        public Owner {
            chair = chair.immutable();
        }
    }

    private static final class LinkEntry implements IRedstoneLinkable {
        private final BlockPos pos;
        private final Couple<Frequency> key;
        private boolean alive = true;

        private LinkEntry(BlockPos pos, Couple<Frequency> key) {
            this.pos = pos;
            this.key = key;
        }

        @Override
        public int getTransmittedStrength() {
            return alive ? 15 : 0;
        }

        @Override
        public void setReceivedStrength(int power) {
        }

        @Override
        public boolean isListening() {
            return false;
        }

        @Override
        public boolean isAlive() {
            return alive;
        }

        @Override
        public BlockPos getLocation() {
            return pos;
        }

        @Override
        public Couple<Frequency> getNetworkKey() {
            return key;
        }
    }

    private record ActiveChannel(RedstoneChannelPair pair, LinkEntry entry) {
    }

    private static final Map<ServerLevel, Map<Owner, List<ActiveChannel>>> ACTIVE = new WeakHashMap<>();

    private ChairRedstoneChannels() {
    }

    public static void setActive(ServerLevel level, Owner owner, List<RedstoneChannelPair> pairs) {
        Map<Owner, List<ActiveChannel>> owners = ACTIVE.computeIfAbsent(level, ignored -> new HashMap<>());
        List<ActiveChannel> old = owners.getOrDefault(owner, List.of());
        List<RedstoneChannelPair> next = normalize(pairs);

        List<ActiveChannel> kept = new ArrayList<>();
        for (ActiveChannel channel : old) {
            if (next.contains(channel.pair())) {
                kept.add(channel);
            } else {
                channel.entry().alive = false;
                Create.REDSTONE_LINK_NETWORK_HANDLER.removeFromNetwork(level, channel.entry());
            }
        }
        for (RedstoneChannelPair pair : next) {
            boolean present = false;
            for (ActiveChannel channel : kept) {
                if (channel.pair().equals(pair)) {
                    present = true;
                    break;
                }
            }
            if (!present) {
                LinkEntry entry = new LinkEntry(owner.chair(), toCouple(pair));
                kept.add(new ActiveChannel(pair, entry));
                Create.REDSTONE_LINK_NETWORK_HANDLER.addToNetwork(level, entry);
            }
        }

        if (kept.isEmpty()) {
            owners.remove(owner);
            if (owners.isEmpty()) {
                ACTIVE.remove(level);
            }
        } else {
            owners.put(owner, kept);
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

    private static Couple<Frequency> toCouple(RedstoneChannelPair pair) {
        return Couple.create(Frequency.of(pair.first()), Frequency.of(pair.second()));
    }

    public static void clear(ServerLevel level, Owner owner) {
        if (ACTIVE.containsKey(level)) {
            setActive(level, owner, List.of());
        }
    }

    public static void clearChair(ServerLevel level, BlockPos chair) {
        Map<Owner, List<ActiveChannel>> owners = ACTIVE.get(level);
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
        Map<Owner, List<ActiveChannel>> owners = ACTIVE.get(level);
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
            Map<Owner, List<ActiveChannel>> owners = ACTIVE.get(level);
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
