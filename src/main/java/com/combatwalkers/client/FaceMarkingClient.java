package com.combatwalkers.client;

import com.combatwalkers.content.FaceRef;
import com.combatwalkers.network.OpenChairMenuPayload;
import dev.ryanhcode.sable.Sable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * World face-marking mode: right-click a block face on the walker to add it to the
 * selected key's face-activation list; Shift + right-click air clears; ESC finishes
 * and reopens the 104-key screen.
 */
public final class FaceMarkingClient {
    private static boolean active;
    @Nullable
    private static BlockPos chairPos;
    private static int glfwKey;
    private static String keyCap = "";

    private FaceMarkingClient() {
    }

    public static boolean isActive() {
        return active;
    }

    public static void start(BlockPos chairPos, int glfwKey, String keyCap) {
        active = true;
        FaceMarkingClient.chairPos = chairPos.immutable();
        FaceMarkingClient.glfwKey = glfwKey;
        FaceMarkingClient.keyCap = keyCap;
        showMessage(Component.translatable("gui.letitwalk_combat_walkers.face_mark_start", keyCap));
    }

    private static void finish(boolean reopen) {
        if (!active) {
            return;
        }
        active = false;
        Minecraft mc = Minecraft.getInstance();
        if (reopen && chairPos != null && mc.player != null) {
            int count = ChairKeymap.getFaces(glfwKey).size();
            mc.player.displayClientMessage(
                    Component.translatable("gui.letitwalk_combat_walkers.face_mark_done", count), true);
            PacketDistributor.sendToServer(new OpenChairMenuPayload(chairPos));
        }
        chairPos = null;
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        if (!active) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.player.isDeadOrDying() || mc.player.isRemoved()) {
            finish(false);
        }
    }

    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (!active) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.isAttack()) {
            return;
        }
        if (!event.isUseItem()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        BlockHitResult hit = mc.hitResult instanceof BlockHitResult blockHit
                && mc.hitResult.getType() == HitResult.Type.BLOCK ? blockHit : null;
        if (hit != null) {
            if (Sable.HELPER.getContaining(mc.level, hit.getBlockPos()) == null
                    || mc.level.getBlockState(hit.getBlockPos()).isAir()) {
                showMessage(Component.translatable("gui.letitwalk_combat_walkers.face_mark_invalid"));
                return;
            }
            FaceRef face = new FaceRef(hit.getBlockPos(), hit.getDirection());
            boolean added = ChairKeymap.addFace(glfwKey, face);
            int count = ChairKeymap.getFaces(glfwKey).size();
            showMessage(added
                    ? Component.translatable("gui.letitwalk_combat_walkers.face_mark_added", keyCap, count)
                    : Component.translatable("gui.letitwalk_combat_walkers.face_mark_duplicate", count));
            return;
        }
        if (mc.player.isShiftKeyDown()) {
            ChairKeymap.clearFaces(glfwKey);
            showMessage(Component.translatable("gui.letitwalk_combat_walkers.face_mark_cleared", keyCap));
        }
    }

    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (!active) {
            return;
        }
        if (event.getNewScreen() instanceof PauseScreen) {
            event.setCanceled(true);
            finish(true);
        } else if (event.getNewScreen() != null) {
            event.setCanceled(true);
        }
    }

    private static void showMessage(Component message) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.displayClientMessage(message, true);
        }
    }
}
