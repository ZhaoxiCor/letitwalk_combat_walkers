package com.combatwalkers.client;

import com.combatwalkers.content.ControlChairMenu;
import com.combatwalkers.network.ControlChairConfigPayload;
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
    private static final int FUNC_ROW_H = 7;
    // Two-column function grid inside the right panel (PLAN 7.1). Left column
    // px+4..px+96, right column px+100..px+192, at most 18 rows per column so
    // all 35 functions stay above CONFIG_Y (list ends at PANEL_Y+20+18*7=170,
    // well clear of CONFIG_Y=PANEL_Y+222).
    private static final int FUNC_COL_LEFT_X = 4;
    private static final int FUNC_COL_RIGHT_X = 100;
    private static final int FUNC_COL_W = 92;
    private static final int FUNC_LABEL_PAD = 4;
    private static final float FUNC_LABEL_SCALE = 0.58F;
    private static final float FUNC_LABEL_MIN_SCALE = 0.56F;
    private static final int CONFIG_Y = PANEL_Y + 222;
    private static final int CONFIG_H = 18;
    private static final int PANEL_HINT_Y = PANEL_Y + 249;
    private static final int BUTTON_Y = 136;
    private static final int BUTTON_H = 18;
    private static final int BUTTON_W = 120;
    private static final int BUTTON_GAP = 8;
    private static final int FIRE_CONTROL_X = KB_X;
    private static final int FIRE_CONTROL_Y = 220;
    private static final int FIRE_CONTROL_W = KB_W;
    private static final int FIRE_CONTROL_H = 44;
    private static final int FIRE_CONTROL_TOGGLE_W = 96;
    private static final int FIRE_CONTROL_TOGGLE_H = 18;
    private static final int FIRE_CONTROL_TOGGLE_X = FIRE_CONTROL_X + FIRE_CONTROL_W - FIRE_CONTROL_TOGGLE_W - 8;
    private static final int FIRE_CONTROL_TOGGLE_Y = FIRE_CONTROL_Y + 13;

    private final ControlChairMenu menu;
    @Nullable
    private KeyboardLayout.KeyDef selectedKey;
    private boolean fireControlUnlocked;
    private boolean lastMenuFireControlUnlocked;

    public ControlChairScreen(ControlChairMenu menu, Inventory inventory, Component title) {
        super(title);
        this.menu = menu;
        this.fireControlUnlocked = menu.fireControlUnlocked();
        this.lastMenuFireControlUnlocked = this.fireControlUnlocked;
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
            return;
        }
        if (this.menu.fireControlUnlocked() != this.lastMenuFireControlUnlocked) {
            this.lastMenuFireControlUnlocked = this.menu.fireControlUnlocked();
            this.fireControlUnlocked = this.lastMenuFireControlUnlocked;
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
        graphics.drawString(this.font,
                Component.translatable("gui.letitwalk_combat_walkers.title.keyboard"),
                12, 7, 0xFFE8F1FF, false);
        renderKeyboard(graphics, 0, 0, uiMouseX, uiMouseY);
        renderFunctionPanel(graphics, 0, 0, uiMouseX, uiMouseY);
        renderButtons(graphics, uiMouseX, uiMouseY);
        renderHints(graphics, 0, 0);
        renderFireControlConfig(graphics, uiMouseX, uiMouseY);
        graphics.pose().popPose();

        renderTooltip(graphics, 0, 0, uiMouseX, uiMouseY, mouseX, mouseY);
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

    private void renderFireControlConfig(GuiGraphics graphics, int uiMouseX, int uiMouseY) {
        int x = FIRE_CONTROL_X;
        int y = FIRE_CONTROL_Y;
        graphics.fill(x, y, x + FIRE_CONTROL_W, y + FIRE_CONTROL_H, 0xF0161B23);
        border(graphics, x, y, FIRE_CONTROL_W, FIRE_CONTROL_H, 0xFF3C4758);
        drawScaled(graphics, this.font,
                Component.translatable("gui.letitwalk_combat_walkers.chair.fire_control"),
                x + 10, y + 8, 0.85F, 0xFFE4EDF8);
        drawScaled(graphics, this.font,
                Component.translatable(fireControlUnlocked
                        ? "gui.letitwalk_combat_walkers.chair.fire_control.desc.on"
                        : "gui.letitwalk_combat_walkers.chair.fire_control.desc.off"),
                x + 10, y + 25, 0.62F, 0xFFB9C6D8);

        boolean hovered = fireControlToggleHit(uiMouseX, uiMouseY);
        int fill = fireControlUnlocked
                ? (hovered ? 0xFF2E7D5B : 0xFF25634A)
                : (hovered ? 0xFF6A3B3B : 0xFF553030);
        int toggleBorder = fireControlUnlocked ? 0xFF6FE0A0 : 0xFFE07A7A;
        drawBox(graphics, FIRE_CONTROL_TOGGLE_X, FIRE_CONTROL_TOGGLE_Y,
                FIRE_CONTROL_TOGGLE_W, FIRE_CONTROL_TOGGLE_H, fill, toggleBorder);
        Component stateLabel = Component.translatable(fireControlUnlocked
                ? "gui.letitwalk_combat_walkers.chair.fire_control.on"
                : "gui.letitwalk_combat_walkers.chair.fire_control.off");
        float scale = Math.min(0.8F,
                (FIRE_CONTROL_TOGGLE_W - 8.0F) / Math.max(1, this.font.width(stateLabel)));
        float tw = this.font.width(stateLabel) * scale;
        drawScaled(graphics, this.font, stateLabel,
                FIRE_CONTROL_TOGGLE_X + (FIRE_CONTROL_TOGGLE_W - tw) / 2.0F,
                FIRE_CONTROL_TOGGLE_Y + (FIRE_CONTROL_TOGGLE_H - 9.0F * scale) / 2.0F,
                scale, 0xFFFFFFFF);
    }

    private static boolean fireControlToggleHit(double uiMouseX, double uiMouseY) {
        return uiMouseX >= FIRE_CONTROL_TOGGLE_X && uiMouseX < FIRE_CONTROL_TOGGLE_X + FIRE_CONTROL_TOGGLE_W
                && uiMouseY >= FIRE_CONTROL_TOGGLE_Y && uiMouseY < FIRE_CONTROL_TOGGLE_Y + FIRE_CONTROL_TOGGLE_H;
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
        PilotFunction[] functions = PilotFunction.values();
        int rows = functionRows();
        for (int i = 0; i < functions.length; i++) {
            PilotFunction function = functions[i];
            int col = i / rows;
            if (col > 1) {
                break;
            }
            int row = i % rows;
            int cellX = px + (col == 0 ? FUNC_COL_LEFT_X : FUNC_COL_RIGHT_X);
            int rowY = top + FUNC_LIST_Y + row * FUNC_ROW_H;
            boolean hovered = mouseX >= cellX && mouseX < cellX + FUNC_COL_W
                    && mouseY >= rowY && mouseY < rowY + FUNC_ROW_H;
            boolean activeRow = selectedFunction == function;
            if (activeRow) {
                graphics.fill(cellX, rowY, cellX + FUNC_COL_W, rowY + FUNC_ROW_H, 0x55306A9A);
            } else if (hovered) {
                graphics.fill(cellX, rowY, cellX + FUNC_COL_W, rowY + FUNC_ROW_H, 0x33FFFFFF);
            }
            int color = activeRow ? 0xFFFFFFFF : hovered ? 0xFFDDEBFF : 0xFFB9C6D8;
            drawFunctionLabel(graphics, function, cellX + FUNC_LABEL_PAD, rowY + 1, color);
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
        int px = left + PANEL_X;
        int configY = top + CONFIG_Y;
        ChairKeymap.KeyBinding selectedBinding = selectedKey != null ? ChairKeymap.getBinding(selectedKey.glfw()) : null;
        PilotFunction selectedFunction = selectedBinding != null ? selectedBinding.function() : null;
        if (fireControlToggleHit(mouseX, mouseY)) {
            graphics.renderComponentTooltip(this.font, List.of(
                    Component.translatable("gui.letitwalk_combat_walkers.chair.fire_control"),
                    Component.translatable(fireControlUnlocked
                            ? "gui.letitwalk_combat_walkers.chair.fire_control.desc.on"
                            : "gui.letitwalk_combat_walkers.chair.fire_control.desc.off")),
                    screenMouseX, screenMouseY);
            return;
        }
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
        if (button == 0 && fireControlToggleHit(uiMouseX, uiMouseY)) {
            setFireControlUnlocked(!fireControlUnlocked);
            return true;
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

    private void setFireControlUnlocked(boolean value) {
        if (fireControlUnlocked == value) {
            return;
        }
        fireControlUnlocked = value;
        PacketDistributor.sendToServer(new ControlChairConfigPayload(menu.chairPos(), value));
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

    /** Number of rows per column in the two-column function grid (18 for 35 functions). */
    private static int functionRows() {
        return Math.max(1, (PilotFunction.values().length + 1) / 2);
    }

    /**
     * Draws one function label inside a column cell, shrinking within the
     * allowed 0.56-0.58 scale band and then truncating to the column width.
     */
    private void drawFunctionLabel(GuiGraphics graphics, PilotFunction function, float x, float y, int color) {
        String raw = Component.translatable(function.fullKey()).getString();
        int available = FUNC_COL_W - FUNC_LABEL_PAD * 2;
        float scale = FUNC_LABEL_SCALE;
        int textWidth = this.font.width(raw);
        if (textWidth > 0 && textWidth * scale > available) {
            scale = Math.max(FUNC_LABEL_MIN_SCALE, available / (float) textWidth);
        }
        String label = fitLabel(this.font, raw, scale, available);
        drawScaled(graphics, this.font, Component.literal(label), x, y, scale, color);
    }

    /** Truncates {@code text} with an ellipsis so it fits {@code available} pixels at {@code scale}. */
    private static String fitLabel(Font font, String text, float scale, int available) {
        if (font.width(text) * scale <= available) {
            return text;
        }
        String ellipsis = "...";
        int budget = available - (int) Math.ceil(font.width(ellipsis) * scale);
        StringBuilder out = new StringBuilder();
        int used = 0;
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            String glyph = new String(Character.toChars(codePoint));
            int glyphWidth = font.width(glyph);
            if ((used + glyphWidth) * scale > budget) {
                break;
            }
            out.append(glyph);
            used += glyphWidth;
            i += Character.charCount(codePoint);
        }
        return out + ellipsis;
    }

    @Nullable
    private static PilotFunction hitFunction(double mouseX, double mouseY, int left, int top) {
        int px = left + PANEL_X;
        PilotFunction[] functions = PilotFunction.values();
        int rows = functionRows();
        for (int i = 0; i < functions.length; i++) {
            int col = i / rows;
            if (col > 1) {
                break;
            }
            int cellX = px + (col == 0 ? FUNC_COL_LEFT_X : FUNC_COL_RIGHT_X);
            double rowY = top + FUNC_LIST_Y + (i % rows) * FUNC_ROW_H;
            if (mouseX >= cellX && mouseX < cellX + FUNC_COL_W
                    && mouseY >= rowY && mouseY < rowY + FUNC_ROW_H) {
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
