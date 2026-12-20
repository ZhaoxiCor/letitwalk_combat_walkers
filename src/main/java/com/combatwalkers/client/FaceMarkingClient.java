package com.combatwalkers.client;

import com.combatwalkers.content.FaceRef;
import com.combatwalkers.network.OpenChairMenuPayload;
import dev.ryanhcode.sable.Sable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * World face-marking mode: right-click a block face on the walker to add it to the
 * selected key's face-activation list; right-click an already configured face removes
 * it; Shift + right-click air clears all; ESC finishes and reopens the 104-key screen.
 * The HUD lists every face currently configured for the selected key.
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
            if (ChairKeymap.removeFace(glfwKey, face)) {
                int count = ChairKeymap.getFaces(glfwKey).size();
                showMessage(Component.translatable("gui.letitwalk_combat_walkers.face_mark_removed", keyCap, count));
                return;
            }
            boolean added = ChairKeymap.addFace(glfwKey, face);
            int count = ChairKeymap.getFaces(glfwKey).size();
            showMessage(added
                    ? Component.translatable("gui.letitwalk_combat_walkers.face_mark_added", keyCap, count)
                    : Component.translatable("gui.letitwalk_combat_walkers.face_mark_limit", count));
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

    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (!active || !event.getName().equals(VanillaGuiLayers.HOTBAR)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) {
            return;
        }
        renderFacePanel(event.getGuiGraphics(), mc);
    }

    private static void renderFacePanel(GuiGraphics graphics, Minecraft mc) {
        List<FaceRef> faces = ChairKeymap.getFaces(glfwKey);
        FaceRef aimed = aimedFace(mc);
        int maxRows = 12;
        int shown = Math.min(faces.size(), maxRows);
        Component title = Component.translatable("gui.letitwalk_combat_walkers.face_mark_panel_title", keyCap, faces.size());
        Component hint = Component.translatable("gui.letitwalk_combat_walkers.face_mark_panel_hint");
        Component empty = Component.translatable("gui.letitwalk_combat_walkers.face_mark_panel_empty");
        int width = Math.max(220, mc.font.width(title) + 16);
        width = Math.max(width, mc.font.width(hint) + 16);
        if (faces.isEmpty()) {
            width = Math.max(width, mc.font.width(empty) + 16);
        }
        for (int i = 0; i < shown; i++) {
            width = Math.max(width, mc.font.width(faceRowText(i, faces.get(i), faces.get(i).equals(aimed))) + 16);
        }
        int x = 10;
        int y = 10;
        int lineH = 11;
        int bodyRows = Math.max(1, shown) + (faces.size() > shown ? 1 : 0);
        int height = 22 + bodyRows * lineH + 14;
        graphics.fill(x, y, x + width, y + height, 0xC810141A);
        graphics.fill(x, y, x + width, y + 1, 0xFF4D7EA8);
        graphics.fill(x, y + height - 1, x + width, y + height, 0xFF4D7EA8);
        graphics.fill(x, y, x + 1, y + height, 0xFF4D7EA8);
        graphics.fill(x + width - 1, y, x + width, y + height, 0xFF4D7EA8);
        graphics.drawString(mc.font, title, x + 8, y + 6, 0xFFFFD45A, false);
        int rowY = y + 20;
        if (faces.isEmpty()) {
            graphics.drawString(mc.font, empty, x + 8, rowY, 0xFF9FB0C6, false);
        } else {
            for (int i = 0; i < shown; i++) {
                FaceRef face = faces.get(i);
                boolean isAimed = face.equals(aimed);
                graphics.drawString(mc.font, faceRowText(i, face, isAimed), x + 8, rowY,
                        isAimed ? 0xFF8CFF8C : 0xFFE8F1FF, false);
                rowY += lineH;
            }
            if (faces.size() > shown) {
                graphics.drawString(mc.font,
                        Component.translatable("gui.letitwalk_combat_walkers.face_mark_panel_more", faces.size() - shown),
                        x + 8, rowY, 0xFF9FB0C6, false);
            }
        }
        graphics.drawString(mc.font, hint, x + 8, y + height - 12, 0xFF9FB0C6, false);
    }

    private static Component faceRowText(int index, FaceRef face, boolean aimed) {
        Component direction = Component.translatable("gui.letitwalk_combat_walkers.direction." + face.face().getName());
        return Component.translatable(aimed
                        ? "gui.letitwalk_combat_walkers.face_mark_row_target"
                        : "gui.letitwalk_combat_walkers.face_mark_row",
                index + 1, face.pos().getX(), face.pos().getY(), face.pos().getZ(), direction);
    }

    @Nullable
    private static FaceRef aimedFace(Minecraft mc) {
        if (mc.level == null || !(mc.hitResult instanceof BlockHitResult hit)
                || mc.hitResult.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        if (Sable.HELPER.getContaining(mc.level, hit.getBlockPos()) == null
                || mc.level.getBlockState(hit.getBlockPos()).isAir()) {
            return null;
        }
        return new FaceRef(hit.getBlockPos(), hit.getDirection());
    }

    private static void showMessage(Component message) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.displayClientMessage(message, true);
        }
    }
}
