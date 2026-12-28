package com.combatwalkers.network;

import com.combatwalkers.content.ChairFaceSignals;
import com.combatwalkers.content.ChairInputAccess;
import com.combatwalkers.content.ChairRedstoneChannels;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.entity.ControlChairSeatEntity;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Server thread only. Seat attachment order survives a temporarily unresolved walker link. */
public final class PilotQueue {
    private static final Map<UUID, Rider> RIDERS = new LinkedHashMap<>();
    private static Map<WalkerCoreBlockEntity, List<Rider>> queues = new IdentityHashMap<>();

    private static final class Rider {
        final ServerPlayer player;
        final ControlChairSeatEntity seat;
        final ServerLevel level;
        final BlockPos chair;
        @Nullable WalkerCoreBlockEntity core;

        Rider(ServerPlayer player, ControlChairSeatEntity seat, ServerLevel level, BlockPos chair) {
            this.player = player;
            this.seat = seat;
            this.level = level;
            this.chair = chair.immutable();
        }

        boolean attached() {
            return player.getVehicle() == seat && !seat.isRemoved() && !player.isRemoved()
                    && player.level() == level && seat.level() == level;
        }

        void clearOutputs() {
            UUID id = player.getUUID();
            ChairFaceSignals.clear(level, new ChairFaceSignals.Owner(id, chair));
            ChairRedstoneChannels.clear(level, new ChairRedstoneChannels.Owner(id, chair));
        }
    }

    private PilotQueue() {
    }

    public static void mounted(ServerPlayer player, ControlChairSeatEntity seat, ServerLevel level, BlockPos chair) {
        Rider previous = RIDERS.get(player.getUUID());
        if (previous != null && previous.seat == seat) {
            return;
        }
        RIDERS.remove(player.getUUID());
        RIDERS.put(player.getUUID(), new Rider(player, seat, level, chair));
        refresh(true);
    }

    static void leave(UUID player, @Nullable UUID seatId) {
        Rider rider = RIDERS.get(player);
        if (rider != null && (seatId == null || rider.seat.getUUID().equals(seatId))) {
            RIDERS.remove(player);
            refresh(true);
        }
    }

    static boolean isDriver(ServerPlayer player, WalkerCoreBlockEntity core) {
        List<Rider> queue = queues.get(core);
        return queue != null && queue.getFirst().player == player
                && queue.getFirst().seat == player.getVehicle();
    }

    /** Applies after Let It Walk resolves a direct movement packet to its actual target. */
    public static boolean permitsDirectInput(ServerPlayer player, WalkerCoreBlockEntity core) {
        return !queues.containsKey(core) || isDriver(player, core);
    }

    public static void tick() {
        if (!RIDERS.isEmpty()) {
            refresh(false);
        }
    }

    public static void unload(ServerLevel level) {
        if (RIDERS.values().removeIf(rider -> rider.level == level)) {
            refresh(true);
        }
    }

    static void clear() {
        RIDERS.clear();
        queues.clear();
    }

    private static void refresh(boolean changed) {
        // Only occupied chairs are visited. Changes in assembly, death or spectator
        // status must be noticed even when nobody sends any input.
        for (var iterator = RIDERS.values().iterator(); iterator.hasNext();) {
            Rider rider = iterator.next();
            if (!rider.attached()) {
                iterator.remove();
                changed = true;
                continue;
            }
            ControlChairBlockEntity chair = PilotAuthority.seatedChair(rider.level, rider.player, rider.chair);
            WalkerCoreBlockEntity core = chair == null ? null : chair.resolveWalker(rider.level);
            if (rider.core != core) {
                rider.core = core;
                changed = true;
            }
        }
        if (!changed) {
            return;
        }
        Map<WalkerCoreBlockEntity, List<Rider>> previous = queues;
        queues = new IdentityHashMap<>();
        for (Rider rider : RIDERS.values()) {
            if (rider.core == null) {
                rider.seat.setPilotPosition(0);
                continue;
            }
            List<Rider> queue = queues.computeIfAbsent(rider.core, ignored -> new ArrayList<>());
            queue.add(rider);
            rider.seat.setPilotPosition(queue.size());
        }
        // Publish the new order before notifying redstone neighbours. Removing
        // a passenger behind the driver must never interrupt the driver.
        previous.forEach((core, old) -> {
            Rider driver = old.getFirst();
            List<Rider> next = queues.get(core);
            if (next != null && next.getFirst() == driver) {
                return;
            }
            if (core instanceof CombatWalkerAccess access) {
                access.setFireControlArmed(false);
                access.setAssistAimEnabled(false);
            }
            if (next != null && core instanceof ChairInputAccess inputs) {
                inputs.clearChairInput();
            }
            driver.clearOutputs();
        });
    }
}
