package com.combatwalkers.network;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side lifetime of a pilot's HUD/input session.
 *
 * <p>The client explicitly opens a session when it starts reading pilot input
 * (after boarding, closing a screen or reconnecting) and closes it when input
 * stops (opening a screen, dismounting, changing seat). Each accepted start
 * receives a unique server epoch. All HUD payload caches tag their last sent
 * snapshot with that epoch; a new epoch therefore forces one full resend even
 * when every displayed value is identical to the previous session. Closing
 * removes the caches so no stale snapshot prevents that resend.</p>
 */
public final class PilotHudSession {
    private record Active(BlockPos chairPos, int generation, long epoch) {
    }

    private static final Map<UUID, Active> ACTIVE = new HashMap<>();
    private static long nextEpoch;

    private PilotHudSession() {
    }

    /**
     * Opens a new HUD session for a player actually seated on the addressed
     * chair. Stale or forged starts from bystanders are ignored.
     */
    public static boolean begin(@Nullable ServerPlayer player, @Nullable BlockPos chairPos, int generation) {
        if (player == null || chairPos == null || !(player.level() instanceof ServerLevel level)
                || !PilotAuthority.allowRequest(player)
                || PilotAuthority.requireSeatedChair(level, player, chairPos) == null) {
            return false;
        }
        long epoch = ++nextEpoch;
        if (epoch == 0L) {
            epoch = ++nextEpoch;
        }
        ACTIVE.put(player.getUUID(), new Active(chairPos.immutable(), generation, epoch));
        invalidate(player.getUUID());
        return true;
    }

    /**
     * Closes the session matching both chair and client generation. Allowed
     * after a forced dismount so a client can always release its own caches.
     */
    public static boolean end(@Nullable ServerPlayer player, @Nullable BlockPos chairPos, int generation) {
        if (player == null || chairPos == null) {
            return false;
        }
        UUID playerId = player.getUUID();
        Active active = ACTIVE.get(playerId);
        if (active == null || active.generation != generation || !active.chairPos.equals(chairPos)) {
            return false;
        }
        ACTIVE.remove(playerId);
        invalidate(playerId);
        return true;
    }

    /** Ends only the session belonging to a seat that has just ejected its rider. */
    public static void endForSeat(UUID playerId, BlockPos chairPos) {
        Active active = ACTIVE.get(playerId);
        if (active != null && active.chairPos.equals(chairPos)) {
            ACTIVE.remove(playerId);
            invalidate(playerId);
        }
    }

    /**
     * Current server epoch for a live, still-valid session, or {@code 0} when
     * the player has no session, moved to another seat/dimension, died or the
     * chair disappeared. Invalid sessions are cancelled immediately.
     */
    public static long activeEpoch(@Nullable ServerPlayer player) {
        if (player == null) {
            return 0L;
        }
        UUID playerId = player.getUUID();
        Active active = ACTIVE.get(playerId);
        if (active == null) {
            return 0L;
        }
        if (player.isRemoved() || !(player.level() instanceof ServerLevel level)
                || PilotAuthority.requireSeatedChair(level, player, active.chairPos) == null) {
            ACTIVE.remove(playerId);
            invalidate(playerId);
            return 0L;
        }
        return active.epoch;
    }

    public static int generation(UUID playerId) {
        Active active = ACTIVE.get(playerId);
        return active == null ? 0 : active.generation();
    }

    public static void clearPlayer(UUID playerId) {
        ACTIVE.remove(playerId);
        invalidate(playerId);
    }

    public static void clearAll() {
        ACTIVE.clear();
    }

    private static void invalidate(UUID playerId) {
        CombatWalkerPilotHudPayload.clearPlayer(playerId);
        CombatWalkerArmamentHudPayload.clearPlayer(playerId);
        CombatWalkerRadarHudPayload.clearPlayer(playerId);
        CombatWalkerAssistAimPayload.clearPlayer(playerId);
        CombatWalkerFireReceiptPayload.clearPlayer(playerId);
    }
}
