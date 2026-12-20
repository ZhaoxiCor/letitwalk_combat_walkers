package com.combatwalkers.client;

import com.combatwalkers.content.ControlChairMenu;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 104-key ANSI keyboard layout screen. Each key shows its pilot function, redstone channel
 * and face-activation markers. Click a key, then assign a function, adjust its channel,
 * or enter face-marking mode to mark walker block faces.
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
    private static final int CHANNEL_Y = PANEL_Y + 204;
    private static final int CHANNEL_H = 14;
    private static final int FACES_Y = PANEL_Y + 222;
    private static final int FACES_H = 14;
    private static final int PANEL_HINT_Y = PANEL_Y + 241;
    private static final int BUTTON_Y = 136;
    private static final int BUTTON_H = 18;
    private static final int BUTTON_W = 120;
    private static final int BUTTON_GAP = 8;

    private final ControlChairMenu menu;
    @Nullable
    private KeyboardLayout.KeyDef selectedKey;

    public ControlChairScreen(ControlChairMenu menu, Inventory inventory, Component title) {
        super(title);
        this.menu = menu;
    }

    @Override
    public ControlChairMenu getMenu() {
        return menu;
    }

    private int left() {
        return (this.width - GUI_W) / 2;
    }

    private int top() {
        return (this.height - GUI_H) / 2;
    }

    @Override
    protected void init() {
        int left = left();
        int top = top();
        int bx = left + KB_X;

        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.letitwalk_combat_walkers.reset_defaults"),
                        button -> ChairKeymap.resetDefaults())
                .bounds(bx, top + BUTTON_Y, BUTTON_W, BUTTON_H).build());

        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.letitwalk_combat_walkers.clear_key"),
                        button -> {
                            if (selectedKey != null) {
                                ChairKeymap.setFunction(selectedKey.glfw(), null);
                            }
                        })
                .bounds(bx + BUTTON_W + BUTTON_GAP, top + BUTTON_Y, BUTTON_W, BUTTON_H).build());

        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.letitwalk_combat_walkers.done"),
                        button -> this.onClose())
                .bounds(bx + (BUTTON_W + BUTTON_GAP) * 2, top + BUTTON_Y, BUTTON_W, BUTTON_H).build());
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
        int left = left();
        int top = top();

        graphics.fill(left, top, left + GUI_W, top + GUI_H, 0xE612161C);
        border(graphics, left, top, GUI_W, GUI_H, 0xFF3C4758);
        graphics.drawString(this.font, this.title, left + 12, top + 7, 0xFFE8F1FF, false);

        renderKeyboard(graphics, left, top, mouseX, mouseY);
        renderFunctionPanel(graphics, left, top, mouseX, mouseY);
        renderHints(graphics, left, top);

        for (Renderable renderable : this.renderables) {
            renderable.render(graphics, mouseX, mouseY, partialTick);
        }
        renderTooltip(graphics, left, top, mouseX, mouseY);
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
            boolean hasChannel = binding != null && binding.channel() > 0;

            int fill = function != null || hasFaces || hasChannel ? 0xFF26384A : 0xFF1D222A;
            int border = function != null ? 0xFF4F8FC0 : 0xFF3A4350;
            if (hasFaces) {
                border = 0xFFE09A4F;
            }
            if (hasChannel) {
                border = 0xFFB07CFF;
            }
            if (function != null && selectedFunction == function) {
                border = 0xFF70CFFF;
            }
            if (hovered) {
                border = 0xFFA8D8FF;
                fill = function != null || hasFaces || hasChannel ? 0xFF2E455C : 0xFF252C38;
            }
            if (selected) {
                border = 0xFFFFD45A;
                fill = function != null || hasFaces || hasChannel ? 0xFF354F68 : 0xFF2A3140;
            }
            drawBox(graphics, x, y, w, h, fill, border);

            float capScale = Math.min(0.55F, (w - 3) / (float) Math.max(1, this.font.width(key.cap())));
            drawScaled(graphics, this.font, Component.literal(key.cap()), x + 2, y + 2, capScale,
                    function != null || hasFaces || hasChannel ? 0xFFE6EEF8 : 0xFF9AA6B8);

            Component label = keyLabel(binding);
            if (label != null) {
                float scale = Math.min(0.55F, (w - 3) / (float) Math.max(1, this.font.width(label)));
                float sx = x + (w - this.font.width(label) * scale) / 2.0F;
                float sy = y + h - 1 - 9.0F * scale;
                drawScaled(graphics, this.font, label, sx, sy, scale, hasFaces ? 0xFFFFC477 : 0xFF7FE0FF);
            }
        }
    }

    @Nullable
    private static Component keyLabel(@Nullable ChairKeymap.KeyBinding binding) {
        if (binding == null) {
            return null;
        }
        PilotFunction function = binding.function();
        if (function != null) {
            return Component.translatable(function.shortKey());
        }
        if (!binding.faces().isEmpty()) {
            return Component.literal("面" + binding.faces().size());
        }
        if (binding.channel() > 0) {
            return Component.literal("红" + binding.channel());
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
                    px + 8, rowY + 1, 0.75F, color);
        }

        // Redstone channel selector row
        int channelY = top + CHANNEL_Y;
        int channel = selectedKey != null ? ChairKeymap.getChannel(selectedKey.glfw()) : 0;
        int channelBg = selectedKey != null ? 0xFF1F2A36 : 0xFF181D24;
        graphics.fill(px + 4, channelY, px + PANEL_W - 4, channelY + CHANNEL_H, channelBg);
        drawMiniButton(graphics, this.font, px + 6, channelY + 1, 14, CHANNEL_H - 2, "-", selectedKey != null);
        drawMiniButton(graphics, this.font, px + PANEL_W - 20, channelY + 1, 14, CHANNEL_H - 2, "+", selectedKey != null);
        Component channelText = selectedKey == null
                ? Component.translatable("gui.letitwalk_combat_walkers.channel_none")
                : Component.translatable("gui.letitwalk_combat_walkers.channel",
                channel == 0 ? Component.translatable("gui.letitwalk_combat_walkers.channel_off") : Component.literal(Integer.toString(channel)));
        drawScaled(graphics, this.font, channelText, px + 24, channelY + 3, 0.72F, 0xFFD9C5FF);

        // Face activation row
        int facesY = top + FACES_Y;
        int faceCount = selectedKey != null ? ChairKeymap.getFaces(selectedKey.glfw()).size() : 0;
        boolean canEditFaces = selectedKey != null;
        drawMiniButton(graphics, this.font, px + 6, facesY + 1, 86, FACES_H - 2,
                Component.translatable("gui.letitwalk_combat_walkers.faces_mark", faceCount), canEditFaces, 0.68F);
        drawMiniButton(graphics, this.font, px + PANEL_W - 92, facesY + 1, 86, FACES_H - 2,
                Component.translatable("gui.letitwalk_combat_walkers.faces_clear"), canEditFaces && faceCount > 0, 0.68F);

        drawScaled(graphics, this.font, Component.translatable("gui.letitwalk_combat_walkers.channel_tip"),
                px + 8, top + PANEL_HINT_Y, 0.62F, 0xFF8FA0B8);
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

    private void renderTooltip(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        KeyboardLayout.KeyDef key = hitKey(mouseX, mouseY, left, top);
        if (key != null) {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.literal(key.cap()));
            ChairKeymap.KeyBinding binding = ChairKeymap.getBinding(key.glfw());
            PilotFunction function = binding != null ? binding.function() : null;
            lines.add(function != null
                    ? Component.translatable(function.fullKey())
                    : Component.translatable("gui.letitwalk_combat_walkers.unassigned"));
            if (binding != null && binding.channel() > 0) {
                lines.add(Component.translatable("gui.letitwalk_combat_walkers.channel",
                        Component.literal(Integer.toString(binding.channel()))));
            }
            if (binding != null && !binding.faces().isEmpty()) {
                lines.add(Component.translatable("gui.letitwalk_combat_walkers.face_count", binding.faces().size()));
            }
            lines.add(Component.translatable("gui.letitwalk_combat_walkers.key_help"));
            graphics.renderComponentTooltip(this.font, lines, mouseX, mouseY);
            return;
        }
        PilotFunction function = hitFunction(mouseX, mouseY, left, top);
        if (function != null) {
            graphics.renderComponentTooltip(this.font, List.of(
                    Component.translatable(function.fullKey()),
                    Component.translatable("gui.letitwalk_combat_walkers.function_help")), mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        int left = left();
        int top = top();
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
        if (selectedKey != null && button == 0) {
            int px = left + PANEL_X;
            int channelY = top + CHANNEL_Y;
            if (mouseY >= channelY && mouseY < channelY + CHANNEL_H) {
                int channel = ChairKeymap.getChannel(selectedKey.glfw());
                if (mouseX >= px + 6 && mouseX < px + 20) {
                    ChairKeymap.setChannel(selectedKey.glfw(), channel <= 0 ? 0 : channel - 1);
                    return true;
                }
                if (mouseX >= px + PANEL_W - 20 && mouseX < px + PANEL_W - 6) {
                    ChairKeymap.setChannel(selectedKey.glfw(), Math.min(ChairKeymap.MAX_CHANNEL, channel + 1));
                    return true;
                }
            }
            int facesY = top + FACES_Y;
            if (mouseY >= facesY && mouseY < facesY + FACES_H) {
                if (mouseX >= px + 6 && mouseX < px + 92) {
                    FaceMarkingClient.start(menu.chairPos(), selectedKey.glfw(), selectedKey.cap());
                    this.onClose();
                    return true;
                }
                if (mouseX >= px + PANEL_W - 92 && mouseX < px + PANEL_W - 6) {
                    ChairKeymap.clearFaces(selectedKey.glfw());
                    return true;
                }
            }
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
                                       String label, boolean enabled) {
        drawBox(graphics, x, y, w, h, enabled ? 0xFF273B4D : 0xFF1A2028,
                enabled ? 0xFF5B92C4 : 0xFF323A46);
        drawScaled(graphics, font, Component.literal(label), x + 4, y + 2, 0.6F,
                enabled ? 0xFFDCEBFA : 0xFF5C6776);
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
