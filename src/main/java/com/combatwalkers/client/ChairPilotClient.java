package com.combatwalkers.client;

import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.network.ExitChairPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Starts/stops the control chair's pilot controller while the local player is seated,
 * and turns ESC or Shift into a dismount without opening the pause menu.
 */
public final class ChairPilotClient {
    private static boolean piloting;
    private static boolean exiting;
    private static boolean resumeSoundNextTick;
    private static BlockPos pilotedChair;
    private static int waitingPosition;

    private ChairPilotClient() {
    }

    public static void onScreenOpening(ScreenEvent.Opening event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null
                || !(mc.player.getVehicle() instanceof ControlChairSeatEntity)
                || !(event.getNewScreen() instanceof PauseScreen)) {
            return;
        }
        // ESC while seated: stay in the game, dismount, and let the next tick undo
        // the sound pause that Minecraft.pauseGame applies before/after setScreen.
        event.setCanceled(true);
        exitChair(mc);
    }

    private static void exitChair(Minecraft mc) {
        exiting = true;
        waitingPosition = 0;
        piloting = false;
        pilotedChair = null;
        ChairPilotControl.stop(true);
        resumeSoundNextTick = true;
        PacketDistributor.sendToServer(new ExitChairPayload());
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (resumeSoundNextTick) {
            resumeSoundNextTick = false;
            mc.getSoundManager().resume();
        }

        LocalPlayer player = mc.player;
        if (player == null) {
            stopPiloting();
            waitingPosition = 0;
            exiting = false;
            return;
        }

        Entity vehicle = player.getVehicle();
        if (vehicle instanceof ControlChairSeatEntity seat) {
            if (exiting) {
                return;
            }
            if (mc.screen == null && ChairPilotControl.isShiftExitDown(mc)) {
                exitChair(mc);
                return;
            }
            if (seat.pilotPosition() > 1) {
                if (piloting) {
                    stopPiloting();
                }
                if (waitingPosition != seat.pilotPosition() || player.tickCount % 40 == 0) {
                    waitingPosition = seat.pilotPosition();
                    player.displayClientMessage(Component.translatable(
                            "message.letitwalk_combat_walkers.pilot.waiting", waitingPosition - 1), true);
                }
                return;
            }
            BlockPos chair = seat.chairPos();
            if (chair == null || mc.screen != null) {
                return;
            }
            if (!piloting || !chair.equals(pilotedChair) || !ChairPilotControl.isActive()) {
                if (ChairPilotControl.isActive()) {
                    ChairPilotControl.stop();
                }
                boolean promoted = waitingPosition > 1 && seat.pilotPosition() == 1;
                ChairPilotControl.start(chair, promoted);
                if (promoted) {
                    player.displayClientMessage(Component.translatable(
                            "message.letitwalk_combat_walkers.pilot.promoted"), true);
                }
                waitingPosition = 0;
                piloting = true;
                pilotedChair = chair;
            }
        } else {
            exiting = false;
            waitingPosition = 0;
            stopPiloting();
        }
    }

    private static void stopPiloting() {
        if (piloting) {
            ChairPilotControl.stop();
        }
        CombatWalkerPilotHud.clear();
        WalkerPilotHeading.clear();
        piloting = false;
        pilotedChair = null;
    }
}
