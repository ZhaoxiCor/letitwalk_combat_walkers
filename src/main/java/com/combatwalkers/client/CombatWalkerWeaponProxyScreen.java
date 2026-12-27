package com.combatwalkers.client;

import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.CombatWalkerWeaponProxyMenu;
import com.combatwalkers.content.FireAssignment;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Weapon Proxy GUI.
 *
 * <p>Hands page (legacy look and behaviour): two fixed hand rows (mech left /
 * mech right), each with a weapon slot and an ammo mark slot; below them the
 * mounted weapon list with one ammo mark slot per mounted weapon. Right side:
 * player inventory.</p>
 *
 * <p>Cannon page (PLAN 7.3 / S3): two tabs in the title strip switch between
 * “手部与挂载” and “火炮底座”. The cannon page lists up to eight assembled CBC
 * cannon mounts with their type, part counts, breech kind, auto/manual loading
 * status, a clickable fire-binding button and the ghost ammo filter slot. Tab
 * and binding clicks are sent as vanilla menu-button ids via
 * {@code MultiPlayerGameMode.handleInventoryButtonClick}; the server validates
 * and owns the page/binding/filter state. Filter slot clicks fall through to
 * the vanilla slot click path and are handled server-side without ever taking
 * or consuming the carried stack.</p>
 */
public class CombatWalkerWeaponProxyScreen extends AbstractContainerScreen<CombatWalkerWeaponProxyMenu> {
    public static final int GUI_W = 456;
    public static final int GUI_H = 356;
    private static final int LEFT_PANEL_X = 8;
    private static final int LEFT_PANEL_Y = 22;
    private static final int LEFT_PANEL_W = 268;
    private static final int LEFT_PANEL_H = 326;

    // Title strip tabs (UI coordinates relative to topLeft).
    public static final int TAB_Y = 4;
    public static final int TAB_HEIGHT = 16;
    private static final int TAB_GAP = 4;
    private static final float TAB_TEXT_SCALE = 0.66F;
    private static final int TAB_MIN_WIDTH = 52;

    // Cannon page row geometry (UI coordinates relative to topLeft).
    private static final int ROW_HEIGHT = 28;
    private static final int CONTENT_X = LEFT_PANEL_X + 12;
    /** Right edge of the text column that sits left of the filter column. */
    private static final int CONTENT_RIGHT = 204;
    private static final int CONTENT_W = CONTENT_RIGHT - CONTENT_X;
    private static final int HELP_WIDTH = 248;
    private static final int HELP_START_Y = 304;
    private static final float HELP_SCALE = 0.5F;
    private static final int HELP_LINE_STEP = 6;
    private static final int HELP_MAX_LINES = 7;

    private static final float NAME_SCALE = 0.68F;
    private static final float DETAIL_MAX_SCALE = 0.50F;
    private static final float DETAIL_MIN_SCALE = 0.42F;
    private static final float BUTTON_TEXT_SCALE = 0.55F;
    private static final float STATUS_TEXT_SCALE = 0.5F;
    private static final float FILTER_LABEL_SCALE = 0.5F;

    /** Binding button rectangle relative to the top of a cannon row. */
    public static final int BIND_BUTTON_X = CONTENT_X;
    public static final int BIND_BUTTON_WIDTH = 118;
    public static final int BIND_BUTTON_Y_OFFSET = 17;
    public static final int BIND_BUTTON_HEIGHT = 9;
    /** Trigger-axis button (left segment of the binding row). */
    public static final int TRIGGER_BUTTON_X = BIND_BUTTON_X;
    public static final int TRIGGER_BUTTON_WIDTH = 66;
    /** Aim-source-axis button (right segment of the binding row). */
    public static final int AIM_BUTTON_X = BIND_BUTTON_X + 68;
    public static final int AIM_BUTTON_WIDTH = BIND_BUTTON_WIDTH - 68;
    /** Auto-load / manual-only indicator to the right of the binding button. */
    private static final int STATUS_X = BIND_BUTTON_X + BIND_BUTTON_WIDTH + 6;
    /** Filter label is right-aligned against the left side of the filter slot. */
    private static final int FILTER_LABEL_RIGHT = CombatWalkerWeaponProxyMenu.CANNON_AMMO_SLOT_X - 5;
    private static final int FILTER_LABEL_MAX_W = 34;

    private static final int COLOR_TEXT = 0xFFE4EDF8;
    private static final int COLOR_BRIGHT = 0xFFF2F7FF;
    private static final int COLOR_NAME = 0xFFDDEBFF;
    private static final int COLOR_DIM = 0xFF9FB3C8;
    private static final int COLOR_MUTED = 0xFF7A8694;
    private static final int COLOR_WARN = 0xFFE6C07A;
    private static final int COLOR_AUTO = 0xFF7FE39A;

    private static final String KEY_PREFIX = "gui.letitwalk_combat_walkers.weapon_proxy.";
    private static final String HUD_CANNON_PREFIX = "hud.letitwalk_combat_walkers.cannon.";
    private static final String AUTOCANNON_NAME_PREFIX = HUD_CANNON_PREFIX + "autocannon.";
    private static final String BIG_CANNON_NAME_PREFIX = HUD_CANNON_PREFIX + "cannon.";
    private static final Set<String> KNOWN_AUTOCANNON_MATERIALS = Set.of("cast_iron", "bronze", "steel");
    private static final Set<String> KNOWN_BIG_CANNON_MATERIALS =
            Set.of("log", "wrought_iron", "cast_iron", "bronze", "steel", "nethersteel");
    private static final String CBC_NAMESPACE = "createbigcannons";

    /**
     * Locally selected page for rendering. The server-authoritative page is
     * {@link CombatWalkerWeaponProxyMenu#activePage()} (synced through a menu
     * data slot); slot activation always follows the server value.
     */
    private int page = CombatWalkerWeaponProxyMenu.PAGE_HANDS;

    public CombatWalkerWeaponProxyScreen(CombatWalkerWeaponProxyMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = GUI_W;
        this.imageHeight = GUI_H;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.closeContainer();
        }
        super.onClose();
    }

    /** Current client-rendered page (0 hands/mounted, 1 cannons). */
    public int page() {
        return page;
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        // Any occupied slot (hands, ammo marks, cannon filters, player inventory)
        // gets the same item tooltip as an inventory screen, including the slot's
        // own tooltip image and advanced lines. Item info takes precedence over
        // the filter click hint when a ghost filter holds a stack.
        if (this.menu.getCarried().isEmpty() && this.hoveredSlot != null && this.hoveredSlot.hasItem()) {
            this.renderTooltip(graphics, mouseX, mouseY);
            return;
        }
        Component tooltip = hoverTooltip(mouseX, mouseY);
        if (tooltip != null) {
            graphics.renderTooltip(this.font, tooltip, mouseX, mouseY);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;
        graphics.fill(x, y, x + GUI_W, y + GUI_H, 0xE612161C);
        border(graphics, x, y, GUI_W, GUI_H, 0xFF3C4758);
        graphics.fill(x + LEFT_PANEL_X, y + LEFT_PANEL_Y,
                x + LEFT_PANEL_X + LEFT_PANEL_W, y + LEFT_PANEL_Y + LEFT_PANEL_H, 0xF0161B23);
        border(graphics, x + LEFT_PANEL_X, y + LEFT_PANEL_Y, LEFT_PANEL_W, LEFT_PANEL_H, 0xFF3C4758);

        if (page == CombatWalkerWeaponProxyMenu.PAGE_HANDS) {
            renderHandsBackground(graphics, x, y);
        } else {
            renderCannonsBackground(graphics, x, y);
        }

        // Player inventory is visible and usable on both pages.
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                drawSlotBox(graphics,
                        x + CombatWalkerWeaponProxyMenu.PLAYER_SLOT_X + col * 18,
                        y + CombatWalkerWeaponProxyMenu.PLAYER_MAIN_Y + row * 18, true);
            }
        }
        for (int col = 0; col < 9; col++) {
            drawSlotBox(graphics,
                    x + CombatWalkerWeaponProxyMenu.PLAYER_SLOT_X + col * 18,
                    y + CombatWalkerWeaponProxyMenu.PLAYER_HOTBAR_Y, true);
        }
    }

    private void renderHandsBackground(GuiGraphics graphics, int x, int y) {
        for (int i = 0; i < CombatWalkerWeaponProxyMenu.MAX_HANDS; i++) {
            int rowY = y + CombatWalkerWeaponProxyMenu.HAND_ROW_START_Y
                    + i * CombatWalkerWeaponProxyMenu.HAND_ROW_HEIGHT;
            boolean active = this.menu.isActiveHand(i);
            graphics.fill(x + LEFT_PANEL_X + 4, rowY,
                    x + LEFT_PANEL_X + LEFT_PANEL_W - 4, rowY + CombatWalkerWeaponProxyMenu.HAND_ROW_HEIGHT - 2,
                    active ? 0xFF1B222C : 0xFF12161B);
            int slotY = rowY + CombatWalkerWeaponProxyMenu.HAND_SLOT_Y_OFFSET;
            drawSlotBox(graphics, x + CombatWalkerWeaponProxyMenu.WEAPON_SLOT_X, slotY, active);
            drawSlotBox(graphics, x + CombatWalkerWeaponProxyMenu.HAND_AMMO_SLOT_X, slotY, active);
        }

        for (int i = 0; i < this.menu.mountedCount(); i++) {
            int rowY = y + CombatWalkerWeaponProxyMenu.MOUNTED_ROW_START_Y
                    + i * CombatWalkerWeaponProxyMenu.MOUNTED_ROW_HEIGHT;
            graphics.fill(x + LEFT_PANEL_X + 4, rowY,
                    x + LEFT_PANEL_X + LEFT_PANEL_W - 4, rowY + CombatWalkerWeaponProxyMenu.MOUNTED_ROW_HEIGHT - 1,
                    0xFF1B222C);
            drawSlotBox(graphics, x + CombatWalkerWeaponProxyMenu.MOUNTED_AMMO_SLOT_X,
                    rowY + CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_Y_OFFSET, true);
        }
    }

    private void renderCannonsBackground(GuiGraphics graphics, int x, int y) {
        for (int i = 0; i < this.menu.cannonCount(); i++) {
            CannonMountInfo info = this.menu.cannonAt(i);
            if (info == null) {
                continue;
            }
            int rowY = y + CombatWalkerWeaponProxyMenu.CANNON_ROW_START_Y
                    + i * CombatWalkerWeaponProxyMenu.CANNON_ROW_HEIGHT;
            graphics.fill(x + LEFT_PANEL_X + 4, rowY,
                    x + LEFT_PANEL_X + LEFT_PANEL_W - 4, rowY + ROW_HEIGHT, 0xFF1B222C);
            border(graphics, x + LEFT_PANEL_X + 4, rowY,
                    LEFT_PANEL_W - 8, ROW_HEIGHT, 0xFF2A3442);
            drawSlotBox(graphics, x + CombatWalkerWeaponProxyMenu.CANNON_AMMO_SLOT_X,
                    rowY + CombatWalkerWeaponProxyMenu.CANNON_SLOT_Y_OFFSET, true);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(this.font,
                Component.translatable("gui.letitwalk_combat_walkers.title.weapon_proxy"),
                12, 8, 0xFFE8F1FF, false);
        renderTabs(graphics, mouseX, mouseY);
        if (page == CombatWalkerWeaponProxyMenu.PAGE_HANDS) {
            renderHandsLabels(graphics);
        } else {
            renderCannonsLabels(graphics, mouseX, mouseY);
        }
        graphics.drawString(this.font,
                Component.translatable("gui.letitwalk_combat_walkers.weapon_proxy.inventory"),
                CombatWalkerWeaponProxyMenu.PLAYER_SLOT_X,
                CombatWalkerWeaponProxyMenu.PLAYER_MAIN_Y - 11, 0xFFCFE0F3, false);
    }

    private void renderHandsLabels(GuiGraphics graphics) {
        drawScaled(graphics, this.font,
                Component.translatable("gui.letitwalk_combat_walkers.weapon_proxy.col.weapon"),
                CombatWalkerWeaponProxyMenu.WEAPON_SLOT_X + 3, 28, 0.55F, 0xFF9FB3C8);
        drawScaled(graphics, this.font,
                Component.translatable("gui.letitwalk_combat_walkers.weapon_proxy.col.ammo_mark"),
                CombatWalkerWeaponProxyMenu.HAND_AMMO_SLOT_X - 6, 28, 0.55F, 0xFF9FB3C8);

        for (int i = 0; i < CombatWalkerWeaponProxyMenu.MAX_HANDS; i++) {
            int rowY = CombatWalkerWeaponProxyMenu.HAND_ROW_START_Y
                    + i * CombatWalkerWeaponProxyMenu.HAND_ROW_HEIGHT;
            boolean active = this.menu.isActiveHand(i);
            Component label = Component.translatable(i == 0
                    ? "gui.letitwalk_combat_walkers.weapon_proxy.hand_left"
                    : "gui.letitwalk_combat_walkers.weapon_proxy.hand_right");
            if (!active) {
                label = label.copy().append(Component.translatable(
                        "gui.letitwalk_combat_walkers.weapon_proxy.hand_missing"));
            }
            drawScaled(graphics, this.font, label,
                    LEFT_PANEL_X + 12, rowY + 1, 0.66F, active ? 0xFFE4EDF8 : 0xFF7A8694);
        }

        drawScaled(graphics, this.font,
                Component.translatable("gui.letitwalk_combat_walkers.weapon_proxy.mounted_header"),
                LEFT_PANEL_X + 12, 108, 0.68F, 0xFFE4EDF8);
        drawScaled(graphics, this.font,
                Component.translatable("gui.letitwalk_combat_walkers.weapon_proxy.col.ammo_mark"),
                CombatWalkerWeaponProxyMenu.MOUNTED_AMMO_SLOT_X - 6, 108, 0.55F, 0xFF9FB3C8);

        if (this.menu.mountedCount() == 0) {
            drawScaled(graphics, this.font,
                    Component.translatable("gui.letitwalk_combat_walkers.weapon_proxy.mounted_empty"),
                    LEFT_PANEL_X + 16, CombatWalkerWeaponProxyMenu.MOUNTED_ROW_START_Y + 4,
                    0.64F, 0xFF7A8694);
        } else {
            for (int i = 0; i < this.menu.mountedCount(); i++) {
                BlockPos pos = this.menu.mountedAt(i);
                int rowY = CombatWalkerWeaponProxyMenu.MOUNTED_ROW_START_Y
                        + i * CombatWalkerWeaponProxyMenu.MOUNTED_ROW_HEIGHT;
                Component name = mountedName(pos, i);
                drawScaled(graphics, this.font, name,
                        LEFT_PANEL_X + 12, rowY + 5, 0.62F, 0xFFDDEBFF);
            }
        }

        drawScaled(graphics, this.font,
                Component.translatable("gui.letitwalk_combat_walkers.weapon_proxy.filter_help"),
                LEFT_PANEL_X + 12, 290, 0.56F, 0xFF9FB3C8);
        drawScaled(graphics, this.font,
                Component.translatable("gui.letitwalk_combat_walkers.weapon_proxy.ammo_help"),
                LEFT_PANEL_X + 12, 302, 0.56F, 0xFF9FB3C8);
    }

    private void renderTabs(GuiGraphics graphics, int mouseX, int mouseY) {
        int uiMouseX = mouseX - this.leftPos;
        int uiMouseY = mouseY - this.topPos;
        for (int i = 0; i < CombatWalkerWeaponProxyMenu.PAGE_COUNT; i++) {
            int[] rect = tabRect(i);
            boolean selected = page == i;
            boolean hovered = inRect(uiMouseX, uiMouseY, rect);
            int background = selected ? 0xFF2B3D52 : hovered ? 0xFF222E3C : 0xFF171D26;
            int frame = selected ? 0xFF7FB4E8 : hovered ? 0xFF56708C : 0xFF3C4758;
            graphics.fill(rect[0], rect[1], rect[0] + rect[2], rect[1] + rect[3], background);
            border(graphics, rect[0], rect[1], rect[2], rect[3], frame);
            Component label = tabLabel(i);
            int textWidth = Math.round(this.font.width(label) * TAB_TEXT_SCALE);
            int textX = rect[0] + Math.max(3, (rect[2] - textWidth) / 2);
            int color = selected ? COLOR_BRIGHT : hovered ? COLOR_NAME : COLOR_DIM;
            drawScaledClipped(graphics, this.font, label, textX, rect[1] + 5, TAB_TEXT_SCALE,
                    rect[2] - 6, color);
        }
    }

    private void renderCannonsLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        int uiMouseX = mouseX - this.leftPos;
        int uiMouseY = mouseY - this.topPos;

        drawScaledClipped(graphics, this.font,
                Component.translatable(KEY_PREFIX + "cannon.header", this.menu.totalCannonCount()),
                CONTENT_X, 28, 0.62F, HELP_WIDTH, COLOR_TEXT);
        if (this.menu.cannonCount() == 0) {
            drawScaledClipped(graphics, this.font,
                    Component.translatable(KEY_PREFIX + "cannons_empty"),
                    CONTENT_X, 40, 0.56F, HELP_WIDTH, COLOR_MUTED);
        } else if (this.menu.hiddenCannonCount() > 0) {
            drawScaledClipped(graphics, this.font,
                    Component.translatable(KEY_PREFIX + "cannon.limit",
                            CombatWalkerWeaponProxyMenu.MAX_CANNONS, this.menu.hiddenCannonCount()),
                    CONTENT_X, 40, 0.54F, HELP_WIDTH, COLOR_WARN);
        }

        for (int i = 0; i < this.menu.cannonCount(); i++) {
            CannonMountInfo info = this.menu.cannonAt(i);
            if (info == null) {
                continue;
            }
            int rowY = CombatWalkerWeaponProxyMenu.CANNON_ROW_START_Y
                    + i * CombatWalkerWeaponProxyMenu.CANNON_ROW_HEIGHT;
            // Line 1: type summary using the same translation keys as the HUD readout.
            drawScaledClipped(graphics, this.font, cannonDisplayName(info),
                    CONTENT_X, rowY + 2, NAME_SCALE, CONTENT_W, COLOR_NAME);
            // Line 2: detailed part counts and breech kind.
            drawFitted(graphics, this.font, cannonDetailText(info),
                    CONTENT_X, rowY + 10, DETAIL_MAX_SCALE, DETAIL_MIN_SCALE, CONTENT_W, COLOR_DIM);
            // Line 3: two-axis configuration — trigger button (left) and aim-source button (right).
            int buttonY = rowY + BIND_BUTTON_Y_OFFSET;
            boolean hovered = isBindButtonHovered(i, uiMouseX, uiMouseY);
            graphics.fill(TRIGGER_BUTTON_X, buttonY, TRIGGER_BUTTON_X + TRIGGER_BUTTON_WIDTH,
                    buttonY + BIND_BUTTON_HEIGHT, hovered ? 0xFF2C4058 : 0xFF222D3A);
            border(graphics, TRIGGER_BUTTON_X, buttonY, TRIGGER_BUTTON_WIDTH, BIND_BUTTON_HEIGHT,
                    hovered ? 0xFF7FB4E8 : 0xFF4C6380);
            drawScaledClipped(graphics, this.font, bindingLabel(info.effectiveAssignment()),
                    TRIGGER_BUTTON_X + 4, buttonY + 2, BUTTON_TEXT_SCALE, TRIGGER_BUTTON_WIDTH - 7,
                    hovered ? COLOR_BRIGHT : COLOR_NAME);
            boolean aimHovered = isAimButtonHovered(i, uiMouseX, uiMouseY);
            boolean aimSelectable = AimSource.allowedFor(info.family()).size() > 1;
            graphics.fill(AIM_BUTTON_X, buttonY, AIM_BUTTON_X + AIM_BUTTON_WIDTH,
                    buttonY + BIND_BUTTON_HEIGHT, aimHovered && aimSelectable ? 0xFF2C4058 : 0xFF1B242E);
            border(graphics, AIM_BUTTON_X, buttonY, AIM_BUTTON_WIDTH, BIND_BUTTON_HEIGHT,
                    !aimSelectable ? 0xFF39424E : aimHovered ? 0xFF7FB4E8 : 0xFF4C6380);
            drawScaledClipped(graphics, this.font, aimSourceLabel(info.aimSource()),
                    AIM_BUTTON_X + 4, buttonY + 2, BUTTON_TEXT_SCALE, AIM_BUTTON_WIDTH - 7,
                    !aimSelectable ? COLOR_MUTED : aimHovered ? COLOR_BRIGHT : COLOR_NAME);
            // Auto-load / manual-only indicator next to the button, never overlapping it.
            boolean autoLoad = info.breechKind() == CannonMountInfo.BreechKind.QUICKFIRING
                    && info.autoLoadable();
            int statusY = buttonY + 2;
            graphics.fill(STATUS_X, statusY + 2, STATUS_X + 4, statusY + 6,
                    autoLoad ? 0xFF52D273 : 0xFFE0A84A);
            drawScaledClipped(graphics, this.font,
                    Component.translatable(KEY_PREFIX + (autoLoad ? "cannon.autoload" : "cannon.manual_only")),
                    STATUS_X + 7, statusY, STATUS_TEXT_SCALE,
                    CONTENT_RIGHT - (STATUS_X + 7) + 1, autoLoad ? COLOR_AUTO : COLOR_WARN);
            // Filter column: small right-aligned caption followed by the ghost slot.
            Component filterLabel = Component.translatable(KEY_PREFIX + "cannon.ammo_filter");
            drawRightAlignedClipped(graphics, this.font, filterLabel, FILTER_LABEL_RIGHT, rowY + 12,
                    FILTER_LABEL_SCALE, FILTER_LABEL_MAX_W, COLOR_DIM);
        }

        // Help block below the rows (wrapped, bounded so it never runs past the panel).
        int y = HELP_START_Y;
        y = drawWrapped(graphics, Component.translatable(KEY_PREFIX + "cannon_help"),
                CONTENT_X - 6, y, HELP_WIDTH, HELP_MAX_LINES);
        y = drawWrapped(graphics, Component.translatable(KEY_PREFIX + "cannon_filter_help"),
                CONTENT_X - 6, y, HELP_WIDTH, HELP_MAX_LINES);
        drawWrapped(graphics, Component.translatable(KEY_PREFIX + "cannon_filter_click_help"),
                CONTENT_X - 6, y, HELP_WIDTH, HELP_MAX_LINES);
    }

    private int drawWrapped(GuiGraphics graphics, Component text, int x, int startY, int maxWidthUi,
                            int remainingLines) {
        int maxFontWidth = Math.max(1, Mth.floor(maxWidthUi / HELP_SCALE));
        List<String> lines = wrapText(this.font, text.getString(), maxFontWidth);
        int y = startY;
        int drawn = 0;
        for (String line : lines) {
            if (drawn >= remainingLines) {
                break;
            }
            drawScaled(graphics, this.font, Component.literal(line), x, y, HELP_SCALE, COLOR_DIM);
            y += HELP_LINE_STEP;
            drawn++;
        }
        return y + 1;
    }

    private Component mountedName(BlockPos pos, int index) {
        if (pos != null && this.minecraft != null && this.minecraft.level != null) {
            var state = this.minecraft.level.getBlockState(pos);
            if (!state.isAir()) {
                return state.getBlock().getName();
            }
        }
        return Component.translatable("gui.letitwalk_combat_walkers.weapon_proxy.mounted_fallback", index + 1);
    }

    private Component hoverTooltip(int mouseX, int mouseY) {
        if (this.minecraft == null || this.minecraft.player == null) {
            return null;
        }
        int uiMouseX = mouseX - this.leftPos;
        int uiMouseY = mouseY - this.topPos;
        if (page == CombatWalkerWeaponProxyMenu.PAGE_CANNONS) {
            for (int i = 0; i < this.menu.cannonCount(); i++) {
                int rowY = CombatWalkerWeaponProxyMenu.CANNON_ROW_START_Y
                        + i * CombatWalkerWeaponProxyMenu.CANNON_ROW_HEIGHT;
                if (isBindButtonHovered(i, uiMouseX, uiMouseY)) {
                    return Component.translatable(KEY_PREFIX + "cannon_cycle_help");
                }
                if (isAimButtonHovered(i, uiMouseX, uiMouseY)) {
                    return Component.translatable(KEY_PREFIX + "cannon_aim_cycle_help");
                }
                int slotX = CombatWalkerWeaponProxyMenu.CANNON_AMMO_SLOT_X;
                int slotY = rowY + CombatWalkerWeaponProxyMenu.CANNON_SLOT_Y_OFFSET;
                if (uiMouseX >= slotX - 1 && uiMouseX < slotX + 17 && uiMouseY >= slotY - 1 && uiMouseY < slotY + 17) {
                    return Component.translatable(KEY_PREFIX + "cannon_filter_click_help");
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Input routing
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double uiX = mouseX - this.leftPos;
        double uiY = mouseY - this.topPos;
        if (button == 0 || button == 1) {
            // Tabs sit in the title strip above/away from every slot: consume the click.
            if (button == 0) {
                for (int i = 0; i < CombatWalkerWeaponProxyMenu.PAGE_COUNT; i++) {
                    if (inRect(uiX, uiY, tabRect(i))) {
                        selectPage(i);
                        return true;
                    }
                }
            }
            // Fire-binding cycle buttons on the cannon page: consume the click so
            // it never reaches a slot; only the vanilla menu-button id is sent.
            if (page == CombatWalkerWeaponProxyMenu.PAGE_CANNONS) {
                for (int i = 0; i < this.menu.cannonCount(); i++) {
                    if (isBindButtonHovered(i, uiX, uiY)) {
                        boolean forward = button == 0 && !Screen.hasShiftDown();
                        int id = forward
                                ? CombatWalkerWeaponProxyMenu.BUTTON_CYCLE_FORWARD_BASE + i
                                : CombatWalkerWeaponProxyMenu.BUTTON_CYCLE_BACKWARD_BASE + i;
                        sendMenuButton(id);
                        return true;
                    }
                    if (isAimButtonHovered(i, uiX, uiY)) {
                        boolean forward = button == 0 && !Screen.hasShiftDown();
                        int id = forward
                                ? CombatWalkerWeaponProxyMenu.BUTTON_AIM_FORWARD_BASE + i
                                : CombatWalkerWeaponProxyMenu.BUTTON_AIM_BACKWARD_BASE + i;
                        sendMenuButton(id);
                        return true;
                    }
                }
            }
        }
        // Ghost filter slots and the player inventory use the vanilla slot click path.
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** Switches the locally rendered page and asks the server to make it authoritative. */
    private void selectPage(int target) {
        if (target < 0 || target >= CombatWalkerWeaponProxyMenu.PAGE_COUNT || target == page) {
            return;
        }
        page = target;
        // The server validates this page id and syncs menu.activePage() back through a data slot.
        sendMenuButton(target == CombatWalkerWeaponProxyMenu.PAGE_CANNONS
                ? CombatWalkerWeaponProxyMenu.BUTTON_PAGE_CANNONS
                : CombatWalkerWeaponProxyMenu.BUTTON_PAGE_HANDS);
    }

    private void sendMenuButton(int id) {
        if (this.minecraft != null && this.minecraft.gameMode != null && this.minecraft.player != null) {
            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
        }
    }

    /** Server-synced page following the data slot (useful for tests/diagnostics; slots use this). */
    public int serverPage() {
        return this.menu.activePage();
    }

    // ------------------------------------------------------------------
    // Text helpers
    // ------------------------------------------------------------------

    private int[] tabRect(int index) {
        int[] widths = new int[CombatWalkerWeaponProxyMenu.PAGE_COUNT];
        int total = TAB_GAP * (CombatWalkerWeaponProxyMenu.PAGE_COUNT - 1);
        for (int i = 0; i < widths.length; i++) {
            widths[i] = Math.max(TAB_MIN_WIDTH,
                    Mth.ceil(this.font.width(tabLabel(i)) * TAB_TEXT_SCALE) + 14);
            total += widths[i];
        }
        int titleWidth = this.font.width(this.title);
        int start = 12 + titleWidth + 12;
        int latest = GUI_W - 6 - total;
        if (start > latest) {
            start = Math.max(12 + titleWidth + 4, latest);
        }
        int x = start;
        for (int i = 0; i < index; i++) {
            x += widths[i] + TAB_GAP;
        }
        return new int[]{x, TAB_Y, widths[index], TAB_HEIGHT};
    }

    private static Component tabLabel(int index) {
        return Component.translatable(KEY_PREFIX + (index == CombatWalkerWeaponProxyMenu.PAGE_CANNONS
                ? "tab.cannons" : "tab.hands"));
    }

    private static boolean inRect(double x, double y, int[] rect) {
        return x >= rect[0] && x < rect[0] + rect[2] && y >= rect[1] && y < rect[1] + rect[3];
    }

    private static boolean isBindButtonHovered(int row, double uiX, double uiY) {
        if (row < 0) {
            return false;
        }
        int rowY = CombatWalkerWeaponProxyMenu.CANNON_ROW_START_Y
                + row * CombatWalkerWeaponProxyMenu.CANNON_ROW_HEIGHT;
        int top = rowY + BIND_BUTTON_Y_OFFSET;
        return uiX >= TRIGGER_BUTTON_X && uiX < TRIGGER_BUTTON_X + TRIGGER_BUTTON_WIDTH
                && uiY >= top && uiY < top + BIND_BUTTON_HEIGHT;
    }

    private static boolean isAimButtonHovered(int row, double uiX, double uiY) {
        if (row < 0) {
            return false;
        }
        int rowY = CombatWalkerWeaponProxyMenu.CANNON_ROW_START_Y
                + row * CombatWalkerWeaponProxyMenu.CANNON_ROW_HEIGHT;
        int top = rowY + BIND_BUTTON_Y_OFFSET;
        return uiX >= AIM_BUTTON_X && uiX < AIM_BUTTON_X + AIM_BUTTON_WIDTH
                && uiY >= top && uiY < top + BIND_BUTTON_HEIGHT;
    }

    /**
     * Localised display name of a cannon mount, mirroring the armament readout
     * contract: {@code hud.letitwalk_combat_walkers.cannon.autocannon.<material>}
     * / {@code ...cannon.cannon.<material>} for bundled CBC materials, otherwise
     * {@code ...other} with {@code [barrelCount, material display name]}.
     */
    public static Component cannonDisplayName(CannonMountInfo info) {
        boolean autocannon = info.family() == CannonMountInfo.Family.AUTOCANNON;
        ResourceLocation materialId = info.materialId();
        boolean known = CBC_NAMESPACE.equals(materialId.getNamespace())
                && (autocannon ? KNOWN_AUTOCANNON_MATERIALS : KNOWN_BIG_CANNON_MATERIALS)
                .contains(materialId.getPath());
        String prefix = autocannon ? AUTOCANNON_NAME_PREFIX : BIG_CANNON_NAME_PREFIX;
        String barrels = Integer.toString(info.barrelCount());
        if (known) {
            return Component.translatable(prefix + materialId.getPath(), barrels);
        }
        return Component.translatable(prefix + "other", barrels, materialDisplayName(materialId));
    }

    private static Component materialDisplayName(ResourceLocation materialId) {
        String path = materialId.getPath();
        if (CBC_NAMESPACE.equals(materialId.getNamespace())) {
            String key = "material." + path;
            return I18n.exists(key) ? Component.translatable(key) : Component.literal(path);
        }
        return Component.literal(materialId.toString());
    }

    private static Component cannonDetailText(CannonMountInfo info) {
        List<Component> parts = new ArrayList<>(5);
        parts.add(Component.translatable(KEY_PREFIX + "cannon.detail.barrels", info.barrelCount()));
        parts.add(Component.translatable(KEY_PREFIX + "cannon.detail.chambers", info.chamberCount()));
        parts.add(Component.translatable(KEY_PREFIX + "cannon.detail.breech", breechLabel(info.breechKind())));
        parts.add(Component.translatable(KEY_PREFIX + "cannon.detail.muzzles", info.muzzleCount()));
        parts.add(Component.translatable(KEY_PREFIX + "cannon.detail.springs", info.recoilSpringCount()));
        MutableComponent line = Component.empty();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                line.append(Component.literal(" · "));
            }
            line.append(parts.get(i));
        }
        return line;
    }

    private static Component breechLabel(CannonMountInfo.BreechKind kind) {
        return switch (kind) {
            case AUTOCANNON -> Component.translatable(KEY_PREFIX + "cannon.breech.autocannon");
            case QUICKFIRING -> Component.translatable(KEY_PREFIX + "cannon.breech.quickfiring");
            case SLIDING -> Component.translatable(KEY_PREFIX + "cannon.breech.sliding");
            case SCREW -> Component.translatable(KEY_PREFIX + "cannon.breech.screw");
            case UNKNOWN -> Component.translatable(KEY_PREFIX + "cannon.breech.unknown");
        };
    }

    /** Binding button label; one translation key per {@link FireAssignment} constant. */
    public static Component bindingLabel(FireAssignment assignment) {
        return switch (assignment) {
            case FOLLOW_LEFT -> Component.translatable(KEY_PREFIX + "cannon_mode.follow_left");
            case FOLLOW_RIGHT -> Component.translatable(KEY_PREFIX + "cannon_mode.follow_right");
            case AUTONOMOUS_1 -> Component.translatable(KEY_PREFIX + "cannon_mode.autonomous_1");
            case AUTONOMOUS_2 -> Component.translatable(KEY_PREFIX + "cannon_mode.autonomous_2");
            case AUTONOMOUS_3 -> Component.translatable(KEY_PREFIX + "cannon_mode.autonomous_3");
            case AUTONOMOUS_4 -> Component.translatable(KEY_PREFIX + "cannon_mode.autonomous_4");
            case FIRE_GROUP_1 -> Component.translatable(KEY_PREFIX + "cannon_mode.fire_group_1");
            case FIRE_GROUP_2 -> Component.translatable(KEY_PREFIX + "cannon_mode.fire_group_2");
            case FIRE_GROUP_3 -> Component.translatable(KEY_PREFIX + "cannon_mode.fire_group_3");
            case FIRE_GROUP_4 -> Component.translatable(KEY_PREFIX + "cannon_mode.fire_group_4");
        };
    }

    /** Aim-source button label; one translation key per {@link AimSource} constant. */
    public static Component aimSourceLabel(AimSource source) {
        return Component.translatable(KEY_PREFIX + "cannon_aim." + source.serializedName());
    }

    /**
     * Greedy wrap that breaks Latin text at spaces and CJK text between
     * characters, so help lines never exceed {@code maxWidth} font pixels.
     */
    static List<String> wrapText(Font font, String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\n') {
                lines.add(line.toString());
                line.setLength(0);
                continue;
            }
            String ch = new String(Character.toChars(cp));
            if (line.length() == 0 && ch.isBlank()) {
                continue;
            }
            if (font.width(line.toString() + ch) <= maxWidth) {
                line.append(ch);
                continue;
            }
            if (ch.isBlank()) {
                lines.add(line.toString());
                line.setLength(0);
                continue;
            }
            int lastSpace = line.lastIndexOf(" ");
            boolean latinWord = cp < 0x2E80 && lastSpace > 0 && lastSpace < line.length() - 1;
            if (latinWord) {
                String carry = line.substring(lastSpace + 1);
                lines.add(line.substring(0, lastSpace));
                line.setLength(0);
                if (font.width(carry + ch) > maxWidth) {
                    lines.add(carry);
                } else {
                    line.append(carry);
                }
            } else {
                lines.add(line.toString());
                line.setLength(0);
            }
            line.append(ch);
        }
        if (line.length() > 0) {
            lines.add(line.toString());
        }
        return lines;
    }

    private static void drawSlotBox(GuiGraphics graphics, int x, int y, boolean active) {
        graphics.fill(x - 1, y - 1, x + 17, y + 17, active ? 0xFF3C4758 : 0xFF252C36);
        graphics.fill(x, y, x + 16, y + 16, active ? 0xFF0B0F14 : 0xFF11151A);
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

    /** Draws scaled text clipped with an ellipsis so it never exceeds {@code maxWidthUi} UI pixels. */
    private static void drawScaledClipped(GuiGraphics graphics, Font font, Component text,
                                          float x, float y, float scale, float maxWidthUi, int color) {
        String raw = text.getString();
        if (raw.isEmpty()) {
            return;
        }
        int maxFontWidth = Math.max(1, Mth.floor(maxWidthUi / scale));
        String shown = raw;
        if (font.width(raw) > maxFontWidth) {
            int ellipsis = font.width("…");
            shown = font.plainSubstrByWidth(raw, Math.max(0, maxFontWidth - ellipsis), false) + "…";
            if (font.width(shown) > maxFontWidth) {
                shown = font.plainSubstrByWidth(shown, maxFontWidth, false);
            }
        }
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, shown, 0, 0, color, false);
        graphics.pose().popPose();
    }

    /** Draws text right-aligned at {@code rightX}, shrinking no further than the clip width. */
    private static void drawRightAlignedClipped(GuiGraphics graphics, Font font, Component text,
                                                int rightX, float y, float scale, int maxWidthUi, int color) {
        int textWidth = font.width(text);
        float scaleToFit = scale;
        if (textWidth > 0 && textWidth * scaleToFit > maxWidthUi) {
            scaleToFit = Math.max(0.4F, maxWidthUi / (float) textWidth);
        }
        int shownWidth = Math.min(maxWidthUi, Mth.ceil(textWidth * scaleToFit));
        drawScaledClipped(graphics, font, text, rightX - shownWidth, y, scaleToFit, maxWidthUi, color);
    }

    /** Draws text at the largest scale in [{@code minScale}, {@code maxScale}] that fits the width. */
    private static void drawFitted(GuiGraphics graphics, Font font, Component text, float x, float y,
                                   float maxScale, float minScale, int maxWidthUi, int color) {
        int textWidth = font.width(text);
        float scale = maxScale;
        if (textWidth > 0 && textWidth * scale > maxWidthUi) {
            scale = Math.max(minScale, maxWidthUi / (float) textWidth);
        }
        drawScaledClipped(graphics, font, text, x, y, scale, maxWidthUi, color);
    }
}
