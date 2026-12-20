package com.combatwalkers.client;

import com.combatwalkers.content.ControlChairMenu;
import com.combatwalkers.network.PoseConfigPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 104-key ANSI keyboard layout screen. Each key has one assignable function.
 * REDSTONE_CHANNEL keys configure a pair of Create Redstone Link frequency items;
 * FACE_ACTIVATION keys configure one or more marked walker block faces.
 */
public class ControlChairScreen extends Screen implements MenuAccess<ControlChairMenu> {
    private static final int GUI_W = 608;
    private static final int GUI_H = 296;
    private static final int UNIT = 16;
    private static final int KB_X = 12;
    private static final int KB_Y = 24;
    private static final int KB_W = 376;
    private static final int PANEL_X = 400;
    private static final int PANEL_Y = 24;
    private static final int PANEL_W = 196;
    private static final int PANEL_H = 260;
    private static final int FUNC_LIST_Y = PANEL_Y + 20;
    private static final int FUNC_ROW_H = 9;
    private static final int CONFIG_Y = PANEL_Y + 222;
    private static final int CONFIG_H = 18;
    private static final int PANEL_HINT_Y = PANEL_Y + 249;
    private static final int BUTTON_Y = 136;
    private static final int BUTTON_H = 18;
    private static final int BUTTON_W = 120;
    private static final int BUTTON_GAP = 8;
    private static final int TAB_Y = 4;
    private static final int TAB_H = 16;
    private static final int TAB_W = 96;
    private static final int TAB_GAP = 4;
    private static final int TAB_POSE_X = PANEL_X + PANEL_W - TAB_W;
    private static final int TAB_KEYBOARD_X = TAB_POSE_X - TAB_W - TAB_GAP;
    private static final int POSE_PANEL_X = 104;
    private static final int POSE_PANEL_Y = 44;
    private static final int POSE_PANEL_W = 400;
    private static final int POSE_PANEL_H = 176;
    private static final int POSE_TOGGLE_W = 104;
    private static final int POSE_TOGGLE_H = 22;
    private static final int POSE_TOGGLE_X = POSE_PANEL_X + POSE_PANEL_W - 16 - POSE_TOGGLE_W;
    private static final int POSE_TOGGLE_Y = POSE_PANEL_Y + 16;
    private static final int POSE_DONE_X = (GUI_W - BUTTON_W) / 2;
    private static final int POSE_DONE_Y = POSE_PANEL_Y + POSE_PANEL_H + 18;

    private enum Page {
        KEYBOARD,
        POSE
    }

    private final ControlChairMenu menu;
    private Page page = Page.KEYBOARD;
    private boolean torsoHeightStabilization;
    @Nullable
    private KeyboardLayout.KeyDef selectedKey;

    public ControlChairScreen(ControlChairMenu menu, Inventory inventory, Component title) {
        super(title);
        this.menu = menu;
        this.torsoHeightStabilization = menu.torsoHeightStabilization();
    }

    @Override
    public ControlChairMenu getMenu() {
        return menu;
    }

    private static final int SCREEN_MARGIN = 4;

    /** Logical canvas -> screen scale so the whole 608x296 UI always fits the current window. */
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
        ChairKeymap.ensureLoaded();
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
        Component pageTitle = Component.translatable(page == Page.KEYBOARD
                ? "gui.letitwalk_combat_walkers.title.keyboard"
                : "gui.letitwalk_combat_walkers.title.pose");
        graphics.drawString(this.font, pageTitle, 12, 7, 0xFFE8F1FF, false);
        renderTabs(graphics, uiMouseX, uiMouseY);

        if (page == Page.KEYBOARD) {
            renderKeyboard(graphics, 0, 0, uiMouseX, uiMouseY);
            renderFunctionPanel(graphics, 0, 0, uiMouseX, uiMouseY);
            renderButtons(graphics, uiMouseX, uiMouseY);
            renderHints(graphics, 0, 0);
        } else {
            renderPosePage(graphics, uiMouseX, uiMouseY);
        }
        graphics.pose().popPose();

        renderTooltip(graphics, 0, 0, uiMouseX, uiMouseY, mouseX, mouseY);
    }

    private void renderTabs(GuiGraphics graphics, int uiMouseX, int uiMouseY) {
        for (Page tab : Page.values()) {
            int x = tab == Page.KEYBOARD ? TAB_KEYBOARD_X : TAB_POSE_X;
            boolean active = page == tab;
            boolean hovered = tabHit(tab, uiMouseX, uiMouseY);
            int fill = active ? 0xFF2B3D52 : hovered ? 0xFF25303E : 0xFF1B222C;
            int borderColor = active ? 0xFF70CFFF : hovered ? 0xFF9AC7EE : 0xFF3C4758;
            drawBox(graphics, x, TAB_Y, TAB_W, TAB_H, fill, borderColor);
            Component label = Component.translatable(tab == Page.KEYBOARD
                    ? "gui.letitwalk_combat_walkers.page.keyboard"
                    : "gui.letitwalk_combat_walkers.page.pose");
            float textScale = Math.min(0.8F, (TAB_W - 8.0F) / Math.max(1, this.font.width(label)));
            float tw = this.font.width(label) * textScale;
            drawScaled(graphics, this.font, label, x + (TAB_W - tw) / 2.0F,
                    TAB_Y + (TAB_H - 9.0F * textScale) / 2.0F, textScale,
                    active ? 0xFFFFFFFF : hovered ? 0xFFDDEBFF : 0xFF9FB0C6);
        }
    }

    private static boolean tabHit(Page tab, double mouseX, double mouseY) {
        int x = tab == Page.KEYBOARD ? TAB_KEYBOARD_X : TAB_POSE_X;
        return mouseX >= x && mouseX < x + TAB_W && mouseY >= TAB_Y && mouseY < TAB_Y + TAB_H;
    }

    @Nullable
    private static Page hitTab(double mouseX, double mouseY) {
        for (Page tab : Page.values()) {
            if (tabHit(tab, mouseX, mouseY)) {
                return tab;
            }
        }
        return null;
    }

    private void setTorsoHeightStabilization(boolean value) {
        if (torsoHeightStabilization == value) {
            return;
        }
        torsoHeightStabilization = value;
        PacketDistributor.sendToServer(new PoseConfigPayload(menu.chairPos(), value));
    }

    private static boolean poseToggleHit(double mouseX, double mouseY) {
        return mouseX >= POSE_TOGGLE_X && mouseX < POSE_TOGGLE_X + POSE_TOGGLE_W
                && mouseY >= POSE_TOGGLE_Y && mouseY < POSE_TOGGLE_Y + POSE_TOGGLE_H;
    }

    private static boolean poseDoneHit(double mouseX, double mouseY) {
        return mouseX >= POSE_DONE_X && mouseX < POSE_DONE_X + BUTTON_W
                && mouseY >= POSE_DONE_Y && mouseY < POSE_DONE_Y + BUTTON_H;
    }

    private void renderPosePage(GuiGraphics graphics, int uiMouseX, int uiMouseY) {
        graphics.fill(POSE_PANEL_X, POSE_PANEL_Y, POSE_PANEL_X + POSE_PANEL_W, POSE_PANEL_Y + POSE_PANEL_H, 0xF0161B23);
        border(graphics, POSE_PANEL_X, POSE_PANEL_Y, POSE_PANEL_W, POSE_PANEL_H, 0xFF3C4758);
        drawScaled(graphics, this.font,
                Component.translatable("gui.letitwalk_combat_walkers.pose.torso_height_stabilization"),
                POSE_PANEL_X + 16, POSE_PANEL_Y + 22, 0.92F, 0xFFE4EDF8);

        boolean on = torsoHeightStabilization;
        boolean hovered = poseToggleHit(uiMouseX, uiMouseY);
        int fill = on ? (hovered ? 0xFF2E7D5B : 0xFF25634A)
                : (hovered ? 0xFF6A3B3B : 0xFF553030);
        int toggleBorder = on ? 0xFF6FE0A0 : 0xFFE07A7A;
        drawBox(graphics, POSE_TOGGLE_X, POSE_TOGGLE_Y, POSE_TOGGLE_W, POSE_TOGGLE_H, fill, toggleBorder);
        Component toggleLabel = Component.translatable(on
                ? "gui.letitwalk_combat_walkers.pose.toggle.on"
                : "gui.letitwalk_combat_walkers.pose.toggle.off");
        float toggleScale = Math.min(0.9F, (POSE_TOGGLE_W - 8.0F) / Math.max(1, this.font.width(toggleLabel)));
        float tw = this.font.width(toggleLabel) * toggleScale;
        drawScaled(graphics, this.font, toggleLabel,
                POSE_TOGGLE_X + (POSE_TOGGLE_W - tw) / 2.0F,
                POSE_TOGGLE_Y + (POSE_TOGGLE_H - 9.0F * toggleScale) / 2.0F,
                toggleScale, 0xFFFFFFFF);

        graphics.fill(POSE_PANEL_X + 16, POSE_PANEL_Y + 48,
                POSE_PANEL_X + POSE_PANEL_W - 16, POSE_PANEL_Y + 49, 0xFF2F3A48);
        drawWrapped(graphics, this.font,
                Component.translatable(on
                        ? "gui.letitwalk_combat_walkers.pose.torso_height.desc.on"
                        : "gui.letitwalk_combat_walkers.pose.torso_height.desc.off"),
                POSE_PANEL_X + 16, POSE_PANEL_Y + 58, 0.72F, 0xFFB9C6D8,
                POSE_PANEL_W - 32, 11.0F);
        drawWrapped(graphics, this.font,
                Component.translatable(on
                        ? "gui.letitwalk_combat_walkers.pose.torso_height.hint.on"
                        : "gui.letitwalk_combat_walkers.pose.torso_height.hint.off"),
                POSE_PANEL_X + 16, POSE_PANEL_Y + 130, 0.66F, 0xFF8FA0B8,
                POSE_PANEL_W - 32, 10.0F);

        renderButton(graphics, POSE_DONE_X, POSE_DONE_Y, BUTTON_W, BUTTON_H,
                Component.translatable("gui.letitwalk_combat_walkers.done"),
                poseDoneHit(uiMouseX, uiMouseY));
    }

    private static void drawWrapped(GuiGraphics graphics, Font font, Component text,
                                    float x, float y, float scale, int color, int maxWidth, float lineHeight) {
        List<net.minecraft.util.FormattedCharSequence> lines = font.split(text, (int) (maxWidth / scale));
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        for (int i = 0; i < lines.size(); i++) {
            graphics.drawString(font, lines.get(i), 0, Math.round(i * lineHeight), color, false);
        }
        graphics.pose().popPose();
    }

    private void renderButton(GuiGraphics graphics, int x, int y, int w, int h, Component label, boolean hovered) {
        drawBox(graphics, x, y, w, h, hovered ? 0xFF4C5E75 : 0xFF3B4759,
                hovered ? 0xFFA8D8FF : 0xFF6B7C93);
        float scale = Math.min(1.0F, (w - 8.0F) / Math.max(1, this.font.width(label)));
        float tw = this.font.width(label) * scale;
        float ty = y + (h - 9.0F * scale) / 2.0F;
        drawScaled(graphics, this.font, label, x + (w - tw) / 2.0F, ty, scale,
                hovered ? 0xFFFFFFFF : 0xFFE4EDF8);
    }

    private void renderButtons(GuiGraphics graphics, int uiMouseX, int uiMouseY) {
        int bx = KB_X;
        String[] keys = {
                "gui.letitwalk_combat_walkers.reset_defaults",
                "gui.letitwalk_combat_walkers.clear_key",
                "gui.letitwalk_combat_walkers.done"
        };
        for (int i = 0; i < 3; i++) {
            int x = bx + (BUTTON_W + BUTTON_GAP) * i;
            boolean hovered = uiMouseX >= x && uiMouseX < x + BUTTON_W
                    && uiMouseY >= BUTTON_Y && uiMouseY < BUTTON_Y + BUTTON_H;
            renderButton(graphics, x, BUTTON_Y, BUTTON_W, BUTTON_H, Component.translatable(keys[i]), hovered);
        }
    }

    private void renderKeyboard(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        int originX = left + KB_X;
        int originY = top + KB_Y;
        ChairKeymap.KeyBinding selectedBinding = selectedKey != null ? ChairKeymap.getBinding(selectedKey.glfw()) : null;
        PilotFunction selectedFunction = selectedBinding != null ? selectedBinding.function() : null;
        for (KeyboardLayout.KeyDef key : KeyboardLayout.keys()) {
            int x = keyX(key, originX);
            int y = keyY(key, originY);
            int w = keyW(key);
            int h = keyH(key);
            boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
            boolean selected = selectedKey != null && selectedKey.glfw() == key.glfw();
            ChairKeymap.KeyBinding binding = ChairKeymap.getBinding(key.glfw());
            PilotFunction function = binding != null ? binding.function() : null;
            boolean hasFaces = binding != null && !binding.faces().isEmpty();
            boolean hasFrequencies = binding != null && !binding.channelPair().isEmpty();

            int fill = function != null ? 0xFF26384A : 0xFF1D222A;
            int border = 0xFF3A4350;
            if (function == PilotFunction.REDSTONE_CHANNEL) {
                border = hasFrequencies ? 0xFFE07A7A : 0xFFB05A5A;
            } else if (function == PilotFunction.FACE_ACTIVATION) {
                border = hasFaces ? 0xFFE09A4F : 0xFFB07A3F;
            } else if (function != null) {
                border = 0xFF4F8FC0;
                if (selectedFunction == function) {
                    border = 0xFF70CFFF;
                }
            }
            if (hovered) {
                border = 0xFFA8D8FF;
                fill = function != null ? 0xFF2E455C : 0xFF252C38;
            }
            if (selected) {
                border = 0xFFFFD45A;
                fill = function != null ? 0xFF354F68 : 0xFF2A3140;
            }
            drawBox(graphics, x, y, w, h, fill, border);

            float capScale = Math.min(0.55F, (w - 3) / (float) Math.max(1, this.font.width(key.cap())));
            drawScaled(graphics, this.font, Component.literal(key.cap()), x + 2, y + 2, capScale,
                    function != null ? 0xFFE6EEF8 : 0xFF9AA6B8);

            Component label = keyLabel(binding);
            if (label != null) {
                float scale = Math.min(0.55F, (w - 3) / (float) Math.max(1, this.font.width(label)));
                float sx = x + (w - this.font.width(label) * scale) / 2.0F;
                float sy = y + h - 1 - 9.0F * scale;
                int color = function == PilotFunction.FACE_ACTIVATION ? 0xFFFFC477
                        : function == PilotFunction.REDSTONE_CHANNEL ? 0xFFFF9C9C : 0xFF7FE0FF;
                drawScaled(graphics, this.font, label, sx, sy, scale, color);
            }
        }
    }

    @Nullable
    private static Component keyLabel(@Nullable ChairKeymap.KeyBinding binding) {
        if (binding == null) {
            return null;
        }
        PilotFunction function = binding.function();
        if (function == PilotFunction.FACE_ACTIVATION) {
            int count = binding.faces().size();
            String base = Component.translatable(function.shortKey()).getString();
            return Component.literal(count > 0 ? base + count : base);
        }
        if (function != null) {
            return Component.translatable(function.shortKey());
        }
        return null;
    }

    private void renderFunctionPanel(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        int px = left + PANEL_X;
        int py = top + PANEL_Y;
        graphics.fill(px, py, px + PANEL_W, py + PANEL_H, 0xF0161B23);
        border(graphics, px, py, PANEL_W, PANEL_H, 0xFF3C4758);
        drawScaled(graphics, this.font, Component.translatable("gui.letitwalk_combat_walkers.function_panel"),
                px + 8, py + 5, 0.8F, 0xFFB7C8DE);

        ChairKeymap.KeyBinding selectedBinding = selectedKey != null ? ChairKeymap.getBinding(selectedKey.glfw()) : null;
        PilotFunction selectedFunction = selectedBinding != null ? selectedBinding.function() : null;
        List<PilotFunction> functions = List.of(PilotFunction.values());
        for (int i = 0; i < functions.size(); i++) {
            PilotFunction function = functions.get(i);
            int rowY = top + FUNC_LIST_Y + i * FUNC_ROW_H;
            boolean hovered = mouseX >= px + 4 && mouseX < px + PANEL_W - 4
                    && mouseY >= rowY && mouseY < rowY + FUNC_ROW_H;
            boolean activeRow = selectedFunction == function;
            if (activeRow) {
                graphics.fill(px + 4, rowY, px + PANEL_W - 4, rowY + FUNC_ROW_H, 0x55306A9A);
            } else if (hovered) {
                graphics.fill(px + 4, rowY, px + PANEL_W - 4, rowY + FUNC_ROW_H, 0x33FFFFFF);
            }
            int color = activeRow ? 0xFFFFFFFF : hovered ? 0xFFDDEBFF : 0xFFB9C6D8;
            drawScaled(graphics, this.font, Component.translatable(function.fullKey()),
                    px + 8, rowY + 1, 0.72F, color);
        }

        int configY = top + CONFIG_Y;
        if (selectedFunction == PilotFunction.FACE_ACTIVATION) {
            int faceCount = selectedKey != null ? ChairKeymap.getFaces(selectedKey.glfw()).size() : 0;
            drawMiniButton(graphics, this.font, px + 6, configY, 86, CONFIG_H,
                    Component.translatable("gui.letitwalk_combat_walkers.faces_mark", faceCount), true, 0.68F);
            drawMiniButton(graphics, this.font, px + PANEL_W - 92, configY, 86, CONFIG_H,
                    Component.translatable("gui.letitwalk_combat_walkers.faces_clear"), faceCount > 0, 0.68F);
            drawScaled(graphics, this.font, Component.translatable("gui.letitwalk_combat_walkers.face_help"),
                    px + 8, top + PANEL_HINT_Y, 0.62F, 0xFF8FA0B8);
        } else if (selectedFunction == PilotFunction.REDSTONE_CHANNEL) {
            for (int slot = 0; slot < 2; slot++) {
                int sx = px + 8 + slot * 24;
                int sy = configY;
                boolean hovered = mouseX >= sx && mouseX < sx + CONFIG_H && mouseY >= sy && mouseY < sy + CONFIG_H;
                drawBox(graphics, sx, sy, CONFIG_H, CONFIG_H, hovered ? 0xFF2E455C : 0xFF1F2A36,
                        hovered ? 0xFFA8D8FF : 0xFF5B92C4);
                ItemStack stack = selectedKey != null ? ChairKeymap.getFrequency(selectedKey.glfw(), slot) : ItemStack.EMPTY;
                if (!stack.isEmpty()) {
                    graphics.renderItem(stack, sx + 1, sy + 1);
                }
                drawScaled(graphics, this.font, Component.literal(slot == 0 ? "A" : "B"),
                        sx + 2, sy + CONFIG_H - 6, 0.5F, 0xFF9FB0C6);
            }
            drawScaled(graphics, this.font, Component.translatable("gui.letitwalk_combat_walkers.redstone_help"),
                    px + 60, configY + 4, 0.62F, 0xFF8FA0B8);
        } else {
            drawScaled(graphics, this.font, Component.translatable("gui.letitwalk_combat_walkers.function_tip"),
                    px + 8, top + CONFIG_Y + 4, 0.62F, 0xFF8FA0B8);
        }
    }

    private void renderHints(GuiGraphics graphics, int left, int top) {
        int x = left + KB_X;
        int y = top + 162;
        drawScaled(graphics, this.font, Component.translatable("gui.letitwalk_combat_walkers.hint.select"),
                x, y, 0.75F, 0xFFAAB7C8);
        drawScaled(graphics, this.font, Component.translatable("gui.letitwalk_combat_walkers.hint.clear"),
                x, y + 11, 0.75F, 0xFFAAB7C8);
        Component selectedText;
        if (selectedKey == null) {
            selectedText = Component.translatable("gui.letitwalk_combat_walkers.selected_none");
        } else {
            ChairKeymap.KeyBinding binding = ChairKeymap.getBinding(selectedKey.glfw());
            PilotFunction function = binding != null ? binding.function() : null;
            Component functionName = function != null
                    ? Component.translatable(function.fullKey())
                    : Component.translatable("gui.letitwalk_combat_walkers.unassigned");
            selectedText = Component.translatable("gui.letitwalk_combat_walkers.selected",
                    Component.literal(selectedKey.cap()), functionName);
        }
        drawScaled(graphics, this.font, selectedText, x, y + 22, 0.75F, 0xFFFFE08A);
        drawScaled(graphics, this.font, Component.translatable("gui.letitwalk_combat_walkers.hint.mouse"),
                x, y + 34, 0.75F, 0xFF8FA0B8);
        drawScaled(graphics, this.font, Component.translatable("gui.letitwalk_combat_walkers.hint.exit"),
                x, y + 45, 0.75F, 0xFF8FA0B8);
    }

    private void renderTooltip(GuiGraphics graphics, int left, int top, int mouseX, int mouseY,
                               int screenMouseX, int screenMouseY) {
        if (page == Page.POSE) {
            if (poseToggleHit(mouseX, mouseY)) {
                List<Component> lines = new ArrayList<>();
                lines.add(Component.translatable("gui.letitwalk_combat_walkers.pose.torso_height_stabilization"));
                lines.add(Component.translatable(torsoHeightStabilization
                        ? "gui.letitwalk_combat_walkers.pose.torso_height.desc.on"
                        : "gui.letitwalk_combat_walkers.pose.torso_height.desc.off"));
                lines.add(Component.translatable("gui.letitwalk_combat_walkers.pose.toggle_hint"));
                graphics.renderComponentTooltip(this.font, lines, screenMouseX, screenMouseY);
            }
            return;
        }
        int px = left + PANEL_X;
        int configY = top + CONFIG_Y;
        ChairKeymap.KeyBinding selectedBinding = selectedKey != null ? ChairKeymap.getBinding(selectedKey.glfw()) : null;
        PilotFunction selectedFunction = selectedBinding != null ? selectedBinding.function() : null;
        if (selectedKey != null && selectedFunction == PilotFunction.REDSTONE_CHANNEL) {
            for (int slot = 0; slot < 2; slot++) {
                int sx = px + 8 + slot * 24;
                if (mouseX >= sx && mouseX < sx + CONFIG_H && mouseY >= configY && mouseY < configY + CONFIG_H) {
                    ItemStack stack = ChairKeymap.getFrequency(selectedKey.glfw(), slot);
                    List<Component> lines = new ArrayList<>();
                    lines.add(Component.translatable("gui.letitwalk_combat_walkers.frequency_slot", slot == 0 ? "A" : "B"));
                    lines.add(stack.isEmpty()
                            ? Component.translatable("gui.letitwalk_combat_walkers.unassigned")
                            : stack.getHoverName());
                    lines.add(Component.translatable("gui.letitwalk_combat_walkers.frequency_help"));
                    graphics.renderComponentTooltip(this.font, lines, screenMouseX, screenMouseY);
                    return;
                }
            }
        }
        KeyboardLayout.KeyDef key = hitKey(mouseX, mouseY, left, top);
        if (key != null) {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.literal(key.cap()));
            ChairKeymap.KeyBinding binding = ChairKeymap.getBinding(key.glfw());
            PilotFunction function = binding != null ? binding.function() : null;
            lines.add(function != null
                    ? Component.translatable(function.fullKey())
                    : Component.translatable("gui.letitwalk_combat_walkers.unassigned"));
            if (function == PilotFunction.REDSTONE_CHANNEL && binding != null) {
                ItemStack first = binding.frequency(0);
                ItemStack second = binding.frequency(1);
                lines.add(Component.translatable("gui.letitwalk_combat_walkers.frequency_summary",
                        first.isEmpty() ? "-" : first.getHoverName().getString(),
                        second.isEmpty() ? "-" : second.getHoverName().getString()));
            } else if (function == PilotFunction.FACE_ACTIVATION && binding != null) {
                lines.add(Component.translatable("gui.letitwalk_combat_walkers.face_count", binding.faces().size()));
            }
            lines.add(Component.translatable("gui.letitwalk_combat_walkers.key_help"));
            graphics.renderComponentTooltip(this.font, lines, screenMouseX, screenMouseY);
            return;
        }
        PilotFunction function = hitFunction(mouseX, mouseY, left, top);
        if (function != null) {
            graphics.renderComponentTooltip(this.font, List.of(
                    Component.translatable(function.fullKey()),
                    Component.translatable("gui.letitwalk_combat_walkers.function_help")), screenMouseX, screenMouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        float scale = uiScale();
        double uiMouseX = (mouseX - originX(scale)) / scale;
        double uiMouseY = (mouseY - originY(scale)) / scale;
        if (button == 0) {
            Page hit = hitTab(uiMouseX, uiMouseY);
            if (hit != null) {
                page = hit;
                return true;
            }
        }
        if (page == Page.POSE) {
            if (button == 0 && poseToggleHit(uiMouseX, uiMouseY)) {
                setTorsoHeightStabilization(!torsoHeightStabilization);
                return true;
            }
            if (button == 0 && poseDoneHit(uiMouseX, uiMouseY)) {
                this.onClose();
                return true;
            }
            return super.mouseClicked(uiMouseX, uiMouseY, button);
        }
        if (button == 0 && uiMouseY >= BUTTON_Y && uiMouseY < BUTTON_Y + BUTTON_H) {
            int bx = KB_X;
            if (uiMouseX >= bx && uiMouseX < bx + BUTTON_W) {
                ChairKeymap.resetDefaults();
                return true;
            }
            if (uiMouseX >= bx + BUTTON_W + BUTTON_GAP && uiMouseX < bx + BUTTON_W * 2 + BUTTON_GAP) {
                if (selectedKey != null) {
                    ChairKeymap.setFunction(selectedKey.glfw(), null);
                }
                return true;
            }
            if (uiMouseX >= bx + (BUTTON_W + BUTTON_GAP) * 2 && uiMouseX < bx + BUTTON_W * 3 + BUTTON_GAP * 2) {
                this.onClose();
                return true;
            }
        }
        mouseX = uiMouseX;
        mouseY = uiMouseY;
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        int left = 0;
        int top = 0;
        int px = left + PANEL_X;
        int configY = top + CONFIG_Y;

        if (selectedKey != null) {
            ChairKeymap.KeyBinding binding = ChairKeymap.getBinding(selectedKey.glfw());
            PilotFunction function = binding != null ? binding.function() : null;
            if (function == PilotFunction.REDSTONE_CHANNEL && mouseY >= configY && mouseY < configY + CONFIG_H) {
                for (int slot = 0; slot < 2; slot++) {
                    int sx = px + 8 + slot * 24;
                    if (mouseX >= sx && mouseX < sx + CONFIG_H) {
                        if (button == 1) {
                            ChairKeymap.setFrequency(selectedKey.glfw(), slot, ItemStack.EMPTY);
                        } else if (button == 0 && this.minecraft != null && this.minecraft.player != null) {
                            ItemStack held = this.minecraft.player.getMainHandItem();
                            ChairKeymap.setFrequency(selectedKey.glfw(), slot,
                                    held.isEmpty() ? ItemStack.EMPTY : held.copyWithCount(1));
                        }
                        return true;
                    }
                }
            } else if (function == PilotFunction.FACE_ACTIVATION && mouseY >= configY && mouseY < configY + CONFIG_H) {
                if (button == 0 && mouseX >= px + 6 && mouseX < px + 92) {
                    FaceMarkingClient.start(menu.chairPos(), selectedKey.glfw(), selectedKey.cap());
                    this.onClose();
                    return true;
                }
                if (button == 0 && mouseX >= px + PANEL_W - 92 && mouseX < px + PANEL_W - 6) {
                    ChairKeymap.clearFaces(selectedKey.glfw());
                    return true;
                }
            }
        }

        KeyboardLayout.KeyDef key = hitKey(mouseX, mouseY, left, top);
        if (key != null) {
            if (button == 0) {
                selectedKey = key;
            } else if (button == 1) {
                ChairKeymap.setFunction(key.glfw(), null);
            }
            return true;
        }
        PilotFunction function = hitFunction(mouseX, mouseY, left, top);
        if (function != null && button == 0) {
            if (selectedKey != null) {
                ChairKeymap.setFunction(selectedKey.glfw(), function);
            }
            return true;
        }
        return false;
    }

    @Nullable
    private static KeyboardLayout.KeyDef hitKey(double mouseX, double mouseY, int left, int top) {
        int originX = left + KB_X;
        int originY = top + KB_Y;
        for (KeyboardLayout.KeyDef key : KeyboardLayout.keys()) {
            int x = keyX(key, originX);
            int y = keyY(key, originY);
            int w = keyW(key);
            int h = keyH(key);
            if (mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h) {
                return key;
            }
        }
        return null;
    }

    @Nullable
    private static PilotFunction hitFunction(double mouseX, double mouseY, int left, int top) {
        int px = left + PANEL_X;
        if (mouseX < px + 4 || mouseX >= px + PANEL_W - 4) {
            return null;
        }
        PilotFunction[] functions = PilotFunction.values();
        for (int i = 0; i < functions.length; i++) {
            double rowY = top + FUNC_LIST_Y + i * FUNC_ROW_H;
            if (mouseY >= rowY && mouseY < rowY + FUNC_ROW_H) {
                return functions[i];
            }
        }
        return null;
    }

    private static int keyX(KeyboardLayout.KeyDef key, int originX) {
        return originX + Math.round(key.x() * UNIT);
    }

    private static int keyY(KeyboardLayout.KeyDef key, int originY) {
        return originY + Math.round(key.y() * UNIT);
    }

    private static int keyW(KeyboardLayout.KeyDef key) {
        return Math.round(key.w() * UNIT) - 2;
    }

    private static int keyH(KeyboardLayout.KeyDef key) {
        return Math.round(key.h() * UNIT) - 2;
    }

    private static void drawMiniButton(GuiGraphics graphics, Font font, int x, int y, int w, int h,
                                       Component label, boolean enabled, float scale) {
        drawBox(graphics, x, y, w, h, enabled ? 0xFF273B4D : 0xFF1A2028,
                enabled ? 0xFF5B92C4 : 0xFF323A46);
        drawScaled(graphics, font, label, x + 4, y + 2, scale,
                enabled ? 0xFFDCEBFA : 0xFF5C6776);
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
