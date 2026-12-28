package com.combatwalkers.firecontrol.policy;

import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.entity.ControlChairSeatEntity;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

/**
 * Resolves the player currently occupying a control chair linked to a combat
 * walker. This is actual seat occupancy, not the ten-tick "recently sent a
 * fire-control packet" identity: an idle or fire-control-locked pilot still
 * counts as that walker's driver for IFF.
 *
 * <p>Only loaded, live server players directly riding this mod's
 * {@link ControlChairSeatEntity} are considered. The seat must reference an
 * existing {@link ControlChairBlockEntity} whose resolved walker id equals the
 * requested id. The lookup is transient and cached nowhere; no pilot identity
 * is persisted, sent to clients or used for anything except the caller's
 * policy decision.</p>
 */
public final class ActiveCombatWalkerPilotResolver {
    private ActiveCombatWalkerPilotResolver() {
    }

    /**
     * Finds the walker's current seated pilot among players online on the
     * integrated/dedicated server, or null for an uncrewed/unmapped walker.
     */
    @Nullable
    public static Player findActivePilot(@Nullable ServerLevel level, @Nullable UUID walkerId) {
        if (level == null || walkerId == null) {
            return null;
        }
        MinecraftServer server = level.getServer();
        if (server == null) {
            return null;
        }
        return findActivePilot(level, walkerId, server.getPlayerList().getPlayers());
    }

    /**
     * Deterministic lookup among explicit player candidates. Production calls
     * this with the online player list; tests can supply seated player doubles
     * without opening a network connection.
     */
    @Nullable
    public static Player findActivePilot(@Nullable ServerLevel level, @Nullable UUID walkerId,
                                         Iterable<? extends Player> candidates) {
        if (level == null || walkerId == null) {
            return null;
        }
        Objects.requireNonNull(candidates, "candidates");
        for (Player candidate : candidates) {
            if (candidate != null && isPiloting(candidate, level, walkerId)) {
                return candidate;
            }
        }
        return null;
    }

    private static boolean isPiloting(Player player, ServerLevel level, UUID walkerId) {
        if (player.level() != level || player.isRemoved() || !player.isAlive() || player.isSpectator()) {
            return false;
        }
        if (!(player.getVehicle() instanceof ControlChairSeatEntity seat)
                || seat.level() != level || seat.isRemoved() || !seat.isAlive()) {
            return false;
        }
        BlockPos chairPos = seat.chairPos();
        if (chairPos == null || !(level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity chair)) {
            return false;
        }
        // An explicit link is authoritative even if its core is temporarily
        // absent: another walker must not inherit this pilot by area fallback.
        if (chair.linkedWalker != null) {
            return chair.linkedWalker.equals(walkerId);
        }
        WalkerCoreBlockEntity linked = chair.resolveWalker(level);
        return linked != null && walkerId.equals(linked.walkerId());
    }
}
