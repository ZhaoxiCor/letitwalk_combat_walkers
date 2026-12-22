package com.combatwalkers.client;

import com.combatwalkers.content.CombatWalkerControllerMenu;
import com.combatwalkers.network.CombatWalkerControllerConfigPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Combat Walker Controller GUI: displays combat stats and hosts the Construction
 * Mode and torso height stabilization switches.
 */
public class CombatWalkerControllerScreen extends Screen implements MenuAccess<CombatWalkerControllerMenu> {
    private static final int GUI_W = 520;
    private static final int GUI_H = 252;
    private static final int SCREEN_MARGIN = 4;
    private static final int PANEL_X = 20;
    private static final int PANEL_W = 480;
    private static final int STATUS_Y = 28;
    private static final int STATUS_H = 38;
    private static final int CONSTRUCTION_Y = 74;
    private static final int POSE_Y = 148;
    private static final int ROW_H = 68;
    private static final int TOGGLE_W = 104;
    private static final int TOGGLE_H = 22;
    private static final int TOGGLE_X = PANEL_X + PANEL_W - 16 - TOGGLE_W;
    private static final int CONSTRUCTION_TOGGLE_Y = CONSTRUCTION_Y + 8;
    private static final int POSE_TOGGLE_Y = POSE_Y + 8;
    private static final int DONE_W = 120;
    private static final int DONE_H = 18;
    private static final int DONE_X = (GUI_W - DONE_W) / 2;
    private static final int DONE_Y = 226;

    private final CombatWalkerControllerMenu menu;
    private boolean constructionMode;
    private boolean torsoHeightStabilization;
    private boolean lastMenuConstructionMode;
    private boolean lastMenuTorsoHeightStabilization;

    public CombatWalkerControllerScreen(CombatWalkerControllerMenu menu, Inventory inventory, Component title) {
        super(title);
        this.menu = menu;
        this.constructionMode = menu.constructionMode();
        this.torsoHeightStabilization = menu.torsoHeightStabilization();
        this.lastMenuConstructionMode = this.constructionMode;
        this.lastMenuTorsoHeightStabilization = this.torsoHeightStabilization;
    }

    @Override
    public CombatWalkerControllerMenu getMenu() {
        return menu;
    }

    private float uiScale() {
        float availableW = Math.max(1.0F, this.width - SCREEN_MARGIN * 2.0F);
        float availableH = Math.max(1.0F, this.height - SCREEN_MARGIN * 2.0F);
        return Math.max(0.05F, Math.min(1.0F, Math.min(availableW / GUI_W, availableH / GUI_H)));
    }

    private float originX(float scale) {
        return (this.width - GUI_W * scale) / 2.0F;
    }

    private float originY(float scale) {
        return (this.height - GUI_H * scale) / 2.0F;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.minecraft != null && this.minecraft.player != null && !this.menu.stillValid(this.minecraft.player)) {
            this.onClose();
            return;
        }
        if (this.menu.constructionMode() != this.lastMenuConstructionMode) {
            this.lastMenuConstructionMode = this.menu.constructionMode();
            this.constructionMode = this.lastMenuConstructionMode;
        }
        if (this.menu.torsoHeightStabilization() != this.lastMenuTorsoHeightStabilization) {
            this.lastMenuTorsoHeightStabilization = this.menu.torsoHeightStabilization();
            this.torsoHeightStabilization = this.lastMenuTorsoHeightStabilization;
        }
    }

    @Override
    public void onClose() {
        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.closeContainer();
        }
        super.onClose();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        float scale = uiScale();
        float originX = originX(scale);
        float originY = originY(scale);
        int uiMouseX = (int) Math.floor((mouseX - originX) / scale);
        int uiMouseY = (int) Math.floor((mouseY - originY) / scale);

        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.fill(0, 0, GUI_W, GUI_H, 0xE612161C);
        border(graphics, 0, 0, GUI_W, GUI_H, 0xFF3C4758);
        graphics.drawString(this.font,
                Component.translatable("gui.letitwalk_combat_walkers.title.controller"),
                12, 8, 0xFFE8F1FF, false);

        renderStatus(graphics);
        renderToggleRow(graphics, CONSTRUCTION_Y,
                Component.translatable("gui.letitwalk_combat_walkers.controller.construction"),
                Component.translatable(constructionMode
                        ? "gui.letitwalk_combat_walkers.controller.construction.desc.on"
                        : "gui.letitwalk_combat_walkers.controller.construction.desc.off"),
                constructionMode, CONSTRUCTION_TOGGLE_Y,
                constructionToggleHit(uiMouseX, uiMouseY));
        renderToggleRow(graphics, POSE_Y,
                Component.translatable("gui.letitwalk_combat_walkers.pose.torso_height_stabilization"),
                Component.translatable(torsoHeightStabilization
                        ? "gui.letitwalk_combat_walkers.pose.torso_height.desc.on"
                        : "gui.letitwalk_combat_walkers.pose.torso_height.desc.off"),
                torsoHeightStabilization, POSE_TOGGLE_Y,
                poseToggleHit(uiMouseX, uiMouseY));

        renderButton(graphics, DONE_X, DONE_Y, DONE_W, DONE_H,
                Component.translatable("gui.letitwalk_combat_walkers.done"),
                doneHit(uiMouseX, uiMouseY));
        graphics.pose().popPose();

        renderTooltip(graphics, uiMouseX, uiMouseY, mouseX, mouseY);
    }

    private void renderStatus(GuiGraphics graphics) {
        graphics.fill(PANEL_X, STATUS_Y, PANEL_X + PANEL_W, STATUS_Y + STATUS_H, 0xF0161B23);
        border(graphics, PANEL_X, STATUS_Y, PANEL_W, STATUS_H, 0xFF3C4758);
        Component status = Component.translatable("message.letitwalk_combat_walkers.combat_status",
                fmt(menu.armor()), fmt(menu.maxArmor()),
                fmt(menu.shield()), fmt(menu.maxShield()),
                fmt(menu.capacitance()), fmt(menu.maxCapacitance()),
                fmt(menu.cpu()), fmt(menu.maxCpu()),
                fmt(menu.powerGrid()), fmt(menu.maxPowerGrid()),
                fmt(menu.heat()), fmt(menu.maxHeat()));
        if (menu.destroyed()) {
            status = status.copy().append(Component.translatable(
                    "message.letitwalk_combat_walkers.combat_status.destroyed"));
        }
        drawWrapped(graphics, this.font, status, PANEL_X + 16, STATUS_Y + 13, 0.68F,
                menu.destroyed() ? 0xFFFF8A8A : 0xFFDDEBFF, PANEL_W - 32, 10.0F);
    }

    private void renderToggleRow(GuiGraphics graphics, int y, Component title, Component description,
                                 boolean on, int toggleY, boolean hovered) {
        graphics.fill(PANEL_X, y, PANEL_X + PANEL_W, y + ROW_H, 0xF0161B23);
        border(graphics, PANEL_X, y, PANEL_W, ROW_H, 0xFF3C4758);
        drawScaled(graphics, this.font, title, PANEL_X + 16, y + 9, 0.92F, 0xFFE4EDF8);

        int fill = on ? (hovered ? 0xFF2E7D5B : 0xFF25634A)
                : (hovered ? 0xFF6A3B3B : 0xFF553030);
        int toggleBorder = on ? 0xFF6FE0A0 : 0xFFE07A7A;
        drawBox(graphics, TOGGLE_X, toggleY, TOGGLE_W, TOGGLE_H, fill, toggleBorder);
        Component toggleLabel = Component.translatable(on
                ? "gui.letitwalk_combat_walkers.pose.toggle.on"
                : "gui.letitwalk_combat_walkers.pose.toggle.off");
        float toggleScale = Math.min(0.9F, (TOGGLE_W - 8.0F) / Math.max(1, this.font.width(toggleLabel)));
        float tw = this.font.width(toggleLabel) * toggleScale;
        drawScaled(graphics, this.font, toggleLabel,
                TOGGLE_X + (TOGGLE_W - tw) / 2.0F,
                toggleY + (TOGGLE_H - 9.0F * toggleScale) / 2.0F,
                toggleScale, 0xFFFFFFFF);

        graphics.fill(PANEL_X + 16, y + 32, PANEL_X + PANEL_W - 16, y + 33, 0xFF2F3A48);
        drawWrapped(graphics, this.font, description, PANEL_X + 16, y + 40, 0.64F,
                0xFFB9C6D8, PANEL_W - 32, 10.0F);
    }

    private void renderTooltip(GuiGraphics graphics, int uiMouseX, int uiMouseY,
                               int screenMouseX, int screenMouseY) {
        if (constructionToggleHit(uiMouseX, uiMouseY)) {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("gui.letitwalk_combat_walkers.controller.construction"));
            lines.add(Component.translatable(constructionMode
                    ? "gui.letitwalk_combat_walkers.controller.construction.desc.on"
                    : "gui.letitwalk_combat_walkers.controller.construction.desc.off"));
            lines.add(Component.translatable("gui.letitwalk_combat_walkers.pose.toggle_hint"));
            graphics.renderComponentTooltip(this.font, lines, screenMouseX, screenMouseY);
            return;
        }
        if (poseToggleHit(uiMouseX, uiMouseY)) {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("gui.letitwalk_combat_walkers.pose.torso_height_stabilization"));
            lines.add(Component.translatable(torsoHeightStabilization
                    ? "gui.letitwalk_combat_walkers.pose.torso_height.desc.on"
                    : "gui.letitwalk_combat_walkers.pose.torso_height.desc.off"));
            lines.add(Component.translatable("gui.letitwalk_combat_walkers.pose.toggle_hint"));
            graphics.renderComponentTooltip(this.font, lines, screenMouseX, screenMouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        float scale = uiScale();
        double uiMouseX = (mouseX - originX(scale)) / scale;
        double uiMouseY = (mouseY - originY(scale)) / scale;
        if (button == 0) {
            if (constructionToggleHit(uiMouseX, uiMouseY)) {
                setConstructionMode(!constructionMode);
                return true;
            }
            if (poseToggleHit(uiMouseX, uiMouseY)) {
                setTorsoHeightStabilization(!torsoHeightStabilization);
                return true;
            }
            if (doneHit(uiMouseX, uiMouseY)) {
                this.onClose();
                return true;
            }
        }
        return super.mouseClicked(uiMouseX, uiMouseY, button);
    }

    private void setConstructionMode(boolean value) {
        if (constructionMode == value) {
            return;
        }
        constructionMode = value;
        sendConfig();
    }

    private void setTorsoHeightStabilization(boolean value) {
        if (torsoHeightStabilization == value) {
            return;
        }
        torsoHeightStabilization = value;
        sendConfig();
    }

    private void sendConfig() {
        PacketDistributor.sendToServer(new CombatWalkerControllerConfigPayload(
                menu.controllerPos(), constructionMode, torsoHeightStabilization));
    }

    private static boolean constructionToggleHit(double mouseX, double mouseY) {
        return mouseX >= TOGGLE_X && mouseX < TOGGLE_X + TOGGLE_W
                && mouseY >= CONSTRUCTION_TOGGLE_Y && mouseY < CONSTRUCTION_TOGGLE_Y + TOGGLE_H;
    }

    private static boolean poseToggleHit(double mouseX, double mouseY) {
        return mouseX >= TOGGLE_X && mouseX < TOGGLE_X + TOGGLE_W
                && mouseY >= POSE_TOGGLE_Y && mouseY < POSE_TOGGLE_Y + TOGGLE_H;
    }

    private static boolean doneHit(double mouseX, double mouseY) {
        return mouseX >= DONE_X && mouseX < DONE_X + DONE_W
                && mouseY >= DONE_Y && mouseY < DONE_Y + DONE_H;
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private void renderButton(GuiGraphics graphics, int x, int y, int w, int h, Component label, boolean hovered) {
        drawBox(graphics, x, y, w, h, hovered ? 0xFF4C5E75 : 0xFF3B4759,
                hovered ? 0xFFA8D8FF : 0xFF6B7C93);
        float scale = Math.min(1.0F, (w - 8.0F) / Math.max(1, this.font.width(label)));
        float tw = this.font.width(label) * scale;
        drawScaled(graphics, this.font, label, x + (w - tw) / 2.0F,
                y + (h - 9.0F * scale) / 2.0F, scale,
                hovered ? 0xFFFFFFFF : 0xFFE4EDF8);
    }

    private static void drawWrapped(GuiGraphics graphics, Font font, Component text,
                                    float x, float y, float scale, int color, int maxWidth, float lineHeight) {
        List<FormattedCharSequence> lines = font.split(text, (int) (maxWidth / scale));
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        for (int i = 0; i < lines.size(); i++) {
            graphics.drawString(font, lines.get(i), 0, Math.round(i * lineHeight), color, false);
        }
        graphics.pose().popPose();
    }

    private static void drawBox(GuiGraphics graphics, int x, int y, int w, int h, int fill, int borderColor) {
        graphics.fill(x, y, x + w, y + h, borderColor);
        graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    private static void border(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        graphics.fill(x, y, x + w, y + 1, color);
        graphics.fill(x, y + h - 1, x + w, y + h, color);
        graphics.fill(x, y, x + 1, y + h, color);
        graphics.fill(x + w - 1, y, x + w, y + h, color);
    }

    private static void drawScaled(GuiGraphics graphics, Font font, Component text,
                                   float x, float y, float scale, int color) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text, 0, 0, color, false);
        graphics.pose().popPose();
    }
}
