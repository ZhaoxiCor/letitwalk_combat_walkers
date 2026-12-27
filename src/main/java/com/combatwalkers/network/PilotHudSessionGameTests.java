package com.combatwalkers.network;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.gametest.SeatedTestPlayer;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PilotHudSessionGameTests {
    private PilotHudSessionGameTests() {
    }

    /**
     * Models closing/reopening a screen without a client: stop cancels the
     * session and clears all three snapshot caches; restart gets a fresh epoch
     * and therefore resends full Pilot/Armament/Assist snapshots even when the
     * payloads are byte-for-byte identical to the previous session.
     */
    @GameTest(template = "chair_test", batch = "pilot_hud_session")
    public static void stoppingAndRestartingForcesFullUnchangedHudResync(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos chairPos = h.absolutePos(new BlockPos(2, 1, 2));
        level.setBlockAndUpdate(chairPos, ModRegistry.CONTROL_CHAIR.get().defaultBlockState());
        if (!(level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity)) {
            h.fail("control chair block entity missing for HUD session test");
            return;
        }
        Vec3 center = Vec3.atCenterOf(chairPos);
        ControlChairSeatEntity seat = new ControlChairSeatEntity(ModRegistry.CONTROL_CHAIR_SEAT.get(), level);
        seat.setChairPos(chairPos);
        seat.setPos(center.x, center.y + ControlChairSeatEntity.SEAT_Y_OFFSET, center.z);
        if (!level.addFreshEntity(seat)) {
            h.fail("could not spawn chair seat for HUD session test");
            return;
        }
        SeatedTestPlayer pilot = new SeatedTestPlayer(level, new GameProfile(UUID.randomUUID(), "hud-session-pilot"));
        pilot.setPos(center.x, center.y, center.z);
        pilot.setReportedVehicle(seat);
        UUID playerId = pilot.getUUID();
        CombatWalkerPilotHudPayload pilotHud = CombatWalkerPilotHudPayload.forState(new CombatWalkerState());
        CombatWalkerArmamentHudPayload armamentHud = CombatWalkerArmamentHudPayload.snapshot(
                chairPos, null, null, null, null);
        CombatWalkerAssistAimPayload assistHud = new CombatWalkerAssistAimPayload(
                true, false, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D);
        try {
            if (PilotHudSession.activeEpoch(pilot) != 0L
                    || !PilotHudSession.begin(pilot, chairPos, 1)) {
                h.fail("seated pilot could not open an explicit HUD session");
                return;
            }
            long firstEpoch = PilotHudSession.activeEpoch(pilot);
            if (firstEpoch == 0L
                    || !CombatWalkerPilotHudPayload.shouldSend(playerId, firstEpoch, pilotHud)
                    || !CombatWalkerArmamentHudPayload.shouldSend(playerId, firstEpoch, armamentHud)
                    || !CombatWalkerAssistAimPayload.shouldSend(playerId, firstEpoch, assistHud)) {
                h.fail("new HUD session did not send all three full snapshots");
                return;
            }
            if (CombatWalkerPilotHudPayload.shouldSend(playerId, firstEpoch, pilotHud)
                    || CombatWalkerArmamentHudPayload.shouldSend(playerId, firstEpoch, armamentHud)
                    || CombatWalkerAssistAimPayload.shouldSend(playerId, firstEpoch, assistHud)) {
                h.fail("unchanged snapshot was resent repeatedly inside the same session");
                return;
            }
            // A stale stop generation must not cancel the current session.
            if (PilotHudSession.end(pilot, chairPos, 99)
                    || PilotHudSession.activeEpoch(pilot) != firstEpoch) {
                h.fail("stale session stop cancelled the active HUD session");
                return;
            }
            if (!PilotHudSession.end(pilot, chairPos, 1) || PilotHudSession.activeEpoch(pilot) != 0L
                    || CombatWalkerPilotHudPayload.cachedEpoch(playerId) != 0L
                    || CombatWalkerArmamentHudPayload.cachedEpoch(playerId) != 0L
                    || CombatWalkerAssistAimPayload.cachedEpoch(playerId) != 0L) {
                h.fail("explicit stop did not clear all three server HUD caches");
                return;
            }
            // Restart with identical values but a new generation.
            if (!PilotHudSession.begin(pilot, chairPos, 2)) {
                h.fail("restart after closing a screen was rejected");
                return;
            }
            long secondEpoch = PilotHudSession.activeEpoch(pilot);
            if (secondEpoch == 0L || secondEpoch == firstEpoch
                    || !CombatWalkerPilotHudPayload.shouldSend(playerId, secondEpoch, pilotHud)
                    || !CombatWalkerArmamentHudPayload.shouldSend(playerId, secondEpoch, armamentHud)
                    || !CombatWalkerAssistAimPayload.shouldSend(playerId, secondEpoch, assistHud)) {
                h.fail("restart did not force a full resend of unchanged HUD snapshots: first="
                        + firstEpoch + " second=" + secondEpoch);
                return;
            }
            if (PilotHudSession.end(pilot, chairPos, 1)
                    || PilotHudSession.activeEpoch(pilot) != secondEpoch) {
                h.fail("old session generation cancelled the restarted HUD session");
                return;
            }
            // A forced dismount invalidates the session without relying on a stop packet.
            pilot.setReportedVehicle(null);
            if (PilotHudSession.activeEpoch(pilot) != 0L
                    || CombatWalkerPilotHudPayload.cachedEpoch(playerId) != 0L
                    || CombatWalkerArmamentHudPayload.cachedEpoch(playerId) != 0L
                    || CombatWalkerAssistAimPayload.cachedEpoch(playerId) != 0L) {
                h.fail("invalidated seat session kept serving HUD snapshots");
                return;
            }
            h.succeed();
        } finally {
            pilot.setReportedVehicle(null);
            PilotHudSession.clearPlayer(playerId);
            PilotAuthority.clearPlayer(playerId);
            seat.discard();
        }
    }
}
