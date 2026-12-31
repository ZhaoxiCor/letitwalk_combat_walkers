package com.combatwalkers.client;

import com.combatwalkers.content.AimSource;
import com.combatwalkers.autonomy.ComputerPayload;
import com.combatwalkers.autonomy.WeaponBinding;
import com.combatwalkers.content.CannonDisplayText;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.CombatWalkerWeaponProxyMenu;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.MinerProxyInfo;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Weapon Proxy GUI.
 *
 * <p>Single unified page: the left panel is one scrollable column containing
 * the two hand rows (mech left / right, each with a weapon slot and an ammo
 * filter slot), the mounted weapon section and the cannon mount section. The
 * mouse wheel pages through that column one screen at a time. All ammo filter
 * slots line up in the same right-hand column. The right column holds the
 * player inventory and the page indicator. The whole logical canvas is
 * uniformly scaled to fit the current window, so the GUI stays usable at any
 * GUI scale.</p>
 *
 * <p>Cannon rows show type, installed component counts, clickable trigger/aim
 * binding buttons and the ghost ammo filter slot. Binding clicks are sent as
 * vanilla menu-button ids via
 * {@code MultiPlayerGameMode.handleInventoryButtonClick}; the server validates
 * and owns the binding/filter state. Only the rows on the current client page
 * are placed in the viewport; all existing rows stay active in the menu so
 * every page is fully interactive.</p>
 */
public class CombatWalkerWeaponProxyScreen extends AbstractContainerScreen<CombatWalkerWeaponProxyMenu> {
    public static final int GUI_W = 456;
    public static final int GUI_H = 248;
    private static final int SCREEN_MARGIN = 4;
    private static final int BOTTOM_MARGIN = 8;
    private static final int LEFT_PANEL_X = 8;
    private static final int LEFT_PANEL_Y = 22;
    private static final int LEFT_PANEL_W = 268;
    private static final int LEFT_PANEL_H = GUI_H - LEFT_PANEL_Y - BOTTOM_MARGIN;

    // Single scrollable column (hands + mounted weapons + cannon mounts), UI coordinates relative to topLeft.
    private static final int LIST_TOP = 40;
    private static final int LIST_BOTTOM = LEFT_PANEL_Y + LEFT_PANEL_H - BOTTOM_MARGIN;
    private static final int LIST_VIEW_H = LIST_BOTTOM - LIST_TOP;
    private static final int LIST_HEADER_H = 18;
    private static final int LIST_NOTE_H = 18;
    /** All ammo filter slots (hands, mounted weapons, cannons) share this column. */
    private static final int FILTER_SLOT_X = CombatWalkerWeaponProxyMenu.CANNON_AMMO_SLOT_X;
    private static final int LIST_TEXT_W = FILTER_SLOT_X - (LEFT_PANEL_X + 12) - 6;
    /** Vertical inset of a hand slot inside its 30 px row. */
    private static final int HAND_SLOT_VISIBLE_Y_OFFSET = 7;
    private static final int COLUMN_HEADER_Y = 29;

    // Cannon row geometry (UI coordinates relative to topLeft).
    private static final int CONTENT_X = LEFT_PANEL_X + 12;
    /** Right edge of the text column that sits left of the filter column. */
    private static final int CONTENT_RIGHT = 204;
    private static final int CONTENT_W = CONTENT_RIGHT - CONTENT_X;
    private static final int PAGE_X = CombatWalkerWeaponProxyMenu.PLAYER_SLOT_X;
    private static final int PAGE_Y = 30;
    private static final float PAGE_SCALE = 0.5F;

    private static final float NAME_SCALE = 0.68F;
    private static final float DETAIL_MAX_SCALE = 0.50F;
    private static final float DETAIL_MIN_SCALE = 0.42F;
    private static final float BUTTON_TEXT_SCALE = 0.55F;
    private static final float FILTER_LABEL_SCALE = 0.5F;
    private static final float SLOT_CAPTION_SCALE = 0.42F;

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
    /** Filter label is right-aligned against the left side of the filter slot. */
    private static final int FILTER_LABEL_RIGHT = FILTER_SLOT_X - 5;
    private static final int FILTER_LABEL_MAX_W = 34;

    private static final int COLOR_TEXT = 0xFFE4EDF8;
    private static final int COLOR_BRIGHT = 0xFFF2F7FF;
    private static final int COLOR_NAME = 0xFFDDEBFF;
    private static final int COLOR_DIM = 0xFF9FB3C8;
    private static final int COLOR_MUTED = 0xFF7A8694;
    private static final int COLOR_WARN = 0xFFE6C07A;

    private static final String KEY_PREFIX = "gui.letitwalk_combat_walkers.weapon_proxy.";
    private static final String HUD_CANNON_PREFIX = "hud.letitwalk_combat_walkers.cannon.";
    private static final String AUTOCANNON_NAME_PREFIX = HUD_CANNON_PREFIX + "autocannon.";
    private static final String BIG_CANNON_NAME_PREFIX = HUD_CANNON_PREFIX + "cannon.";
    private static final Set<String> KNOWN_AUTOCANNON_MATERIALS = Set.of("cast_iron", "bronze", "steel");
    private static final Set<String> KNOWN_BIG_CANNON_MATERIALS =
            Set.of("log", "wrought_iron", "cast_iron", "bronze", "steel", "nethersteel");
    private static final String CBC_NAMESPACE = "createbigcannons";

    private enum LowerKind {
        HAND_ROW,
        MOUNTED_HEADER,
        MOUNTED_ROW,
        MOUNTED_EMPTY,
        CANNON_HEADER,
        CANNON_LIMIT,
        CANNON_ROW,
        CANNON_EMPTY,
        MINER_HEADER,
        MINER_ROW,
        MINER_EMPTY
    }

    private record LowerItem(LowerKind kind, int index, int height) {
    }

    private record VisibleItem(LowerItem item, int top) {
    }

    private final List<LowerItem> lowerItems = new ArrayList<>();
    private final List<Integer> pageStarts = new ArrayList<>();
    private final List<VisibleItem> visibleItems = new ArrayList<>();
    /** Zero-based index into {@link #pageStarts} currently shown in the lower list. */
    private int listPage;
    private BlockPos selectedProxy;

    public CombatWalkerWeaponProxyScreen(CombatWalkerWeaponProxyMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = GUI_W;
        this.imageHeight = GUI_H;
    }

    @Override
    protected void init() {
        // The logical canvas always starts at (0,0); render() applies the
        // screen-space scale/translation and input is converted back to the
        // same logical space before reaching AbstractContainerScreen.
        this.leftPos = 0;
        this.topPos = 0;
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

    private record UiFrame(float scale, float originX, float originY) {
    }

    /**
     * Computes the logical-canvas fit for the current window: uniformly
     * scaled and centred on the whole screen.
     */
    private UiFrame uiFrame() {
        float availableW = Math.max(1.0F, this.width - SCREEN_MARGIN * 2.0F);
        float availableH = Math.max(1.0F, this.height - SCREEN_MARGIN * 2.0F);
        float scale = Math.max(0.05F, Math.min(1.0F, Math.min(availableW / GUI_W, availableH / GUI_H)));
        float originX = (this.width - GUI_W * scale) / 2.0F;
        float originY = (this.height - GUI_H * scale) / 2.0F;
        return new UiFrame(scale, originX, originY);
    }

    private static double logicalX(double screenX, UiFrame frame) {
        return (screenX - frame.originX()) / frame.scale();
    }

    private static double logicalY(double screenY, UiFrame frame) {
        return (screenY - frame.originY()) / frame.scale();
    }

    /** Number of lower-list pages at the current content; always at least one. */
    public int pageCount() {
        return Math.max(1, pageStarts.size());
    }

    /** Zero-based lower-list page currently shown on the client. */
    public int listPage() {
        return listPage;
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        UiFrame frame = uiFrame();
        int uiMouseX = (int) Math.floor(logicalX(mouseX, frame));
        int uiMouseY = (int) Math.floor(logicalY(mouseY, frame));

        // Dim layer covers the real screen; the rest of the container screen is
        // rendered in the uniformly scaled logical canvas. Like the controller
        // screen, render only our own canvas and slots instead of calling
        // Screen.render(), so external widgets such as FTB's docked sidebar
        // are never drawn on top of (or inside) this GUI.
        this.renderTransparentBackground(graphics);
        graphics.pose().pushPose();
        graphics.pose().translate(frame.originX(), frame.originY(), 0.0F);
        graphics.pose().scale(frame.scale(), frame.scale(), 1.0F);
        try {
            this.updateLowerListLayout();
            this.renderBg(graphics, partialTick, uiMouseX, uiMouseY);
            this.renderVisibleSlots(graphics, uiMouseX, uiMouseY);
            this.renderLabels(graphics, uiMouseX, uiMouseY);
            this.renderCarriedItem(graphics, uiMouseX, uiMouseY);
        } finally {
            graphics.pose().popPose();
        }

        this.renderHoverTooltips(graphics, uiMouseX, uiMouseY, mouseX, mouseY);
    }

    /**
     * Draws the items of the active, visible slots on our own canvas and
     * records which one is under the logical mouse cursor for tooltips and
     * the vanilla-style hover highlight. Off-page slots keep their sentinel
     * negative coordinates and are skipped here.
     */
    private void renderVisibleSlots(GuiGraphics graphics, int uiMouseX, int uiMouseY) {
        this.hoveredSlot = null;
        for (int i = 0; i < this.menu.slots.size(); i++) {
            Slot slot = this.menu.slots.get(i);
            if (!slot.isActive() || slot.x < 0 || slot.y < 0) {
                continue;
            }
            if (uiMouseX >= slot.x && uiMouseX < slot.x + 16
                    && uiMouseY >= slot.y && uiMouseY < slot.y + 16) {
                this.hoveredSlot = slot;
            }
            this.renderSlot(graphics, slot);
        }
        if (this.hoveredSlot != null && this.menu.getCarried().isEmpty()) {
            renderSlotHighlight(graphics, this.hoveredSlot.x, this.hoveredSlot.y, 0);
        }
    }

    private void renderCarriedItem(GuiGraphics graphics, int uiMouseX, int uiMouseY) {
        ItemStack carried = this.menu.getCarried();
        if (carried.isEmpty()) {
            return;
        }
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 232.0F);
        graphics.renderItem(carried, uiMouseX - 8, uiMouseY - 8);
        graphics.renderItemDecorations(this.font, carried, uiMouseX - 8, uiMouseY - 8);
        graphics.pose().popPose();
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // The unscaled dim gradient is drawn by render() before the canvas
        // transform; AbstractContainerScreen.render() reaches this method
        // inside the scaled canvas pass, where only renderBg belongs.
        this.renderBg(graphics, partialTick, mouseX, mouseY);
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

        renderLowerListBackground(graphics, x, y);

        // Player inventory is always visible and usable.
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

    private void renderLowerListBackground(GuiGraphics graphics, int x, int y) {
        for (VisibleItem visible : visibleItems) {
            LowerItem item = visible.item;
            int top = y + visible.top;
            if (item.kind == LowerKind.HAND_ROW) {
                boolean active = this.menu.isActiveHand(item.index);
                graphics.fill(x + LEFT_PANEL_X + 4, top,
                        x + LEFT_PANEL_X + LEFT_PANEL_W - 4, top + CombatWalkerWeaponProxyMenu.HAND_ROW_HEIGHT - 2,
                        active ? 0xFF1B222C : 0xFF12161B);
                int slotY = top + HAND_SLOT_VISIBLE_Y_OFFSET;
                drawSlotBox(graphics, x + CombatWalkerWeaponProxyMenu.WEAPON_SLOT_X, slotY, active);
                drawSlotBox(graphics, x + FILTER_SLOT_X, slotY, active);
            } else if (item.kind == LowerKind.MOUNTED_ROW) {
                graphics.fill(x + LEFT_PANEL_X + 4, top,
                        x + LEFT_PANEL_X + LEFT_PANEL_W - 4, top + CombatWalkerWeaponProxyMenu.MOUNTED_ROW_HEIGHT - 1,
                        0xFF1B222C);
                drawSlotBox(graphics, x + FILTER_SLOT_X, top + CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_Y_OFFSET, true);
            } else if (item.kind == LowerKind.CANNON_ROW) {
                CannonMountInfo info = this.menu.cannonAt(item.index);
                graphics.fill(x + LEFT_PANEL_X + 4, top,
                        x + LEFT_PANEL_X + LEFT_PANEL_W - 4, top + CombatWalkerWeaponProxyMenu.CANNON_ROW_HEIGHT,
                        0xFF1B222C);
                border(graphics, x + LEFT_PANEL_X + 4, top,
                        LEFT_PANEL_W - 8, CombatWalkerWeaponProxyMenu.CANNON_ROW_HEIGHT, 0xFF2A3442);
                drawSlotBox(graphics, x + FILTER_SLOT_X, top + CombatWalkerWeaponProxyMenu.CANNON_SLOT_Y_OFFSET, true);
                if (info != null && info.family() == CannonMountInfo.Family.BIG_CANNON) {
                    drawSlotBox(graphics, x + CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_X,
                            top + CombatWalkerWeaponProxyMenu.CANNON_SLOT_Y_OFFSET, true);
                }
            } else if (item.kind == LowerKind.MINER_ROW) {
                MinerProxyInfo info = this.menu.minerAt(item.index);
                graphics.fill(x + LEFT_PANEL_X + 4, top,
                        x + LEFT_PANEL_X + LEFT_PANEL_W - 4,
                        top + CombatWalkerWeaponProxyMenu.MINER_ROW_HEIGHT, 0xFF1B222C);
                border(graphics, x + LEFT_PANEL_X + 4, top,
                        LEFT_PANEL_W - 8, CombatWalkerWeaponProxyMenu.MINER_ROW_HEIGHT, 0xFF2A3442);
                if (info != null) {
                    for (int i = 0; i < info.filters().size(); i++) {
                        drawSlotBox(graphics,
                                x + CombatWalkerWeaponProxyMenu.minerFilterX(info.slot(), i),
                                top + CombatWalkerWeaponProxyMenu.MINER_SLOT_Y_OFFSET, true);
                    }
                }
            }
        }
    }

    @Override
    protected void renderSlot(GuiGraphics graphics, Slot slot) {
        // Lower-list slots that are not on the current page are parked at a
        // hidden sentinel position by updateLowerListLayout().
        if (slot.x < 0 || slot.y < 0) {
            return;
        }
        super.renderSlot(graphics, slot);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(this.font, this.title, 12, 8, 0xFFE8F1FF, false);
        renderColumnHeaders(graphics);
        renderListLabels(graphics, mouseX, mouseY);
        renderPageIndicator(graphics);
        if (menu.computer() != null) renderWirelessPanel(graphics, mouseX, mouseY);
        graphics.drawString(this.font,
                Component.translatable("gui.letitwalk_combat_walkers.weapon_proxy.inventory"),
                CombatWalkerWeaponProxyMenu.PLAYER_SLOT_X,
                CombatWalkerWeaponProxyMenu.PLAYER_MAIN_Y - 11, 0xFFCFE0F3, false);
    }

    private void renderColumnHeaders(GuiGraphics graphics) {
        drawScaled(graphics, this.font,
                Component.translatable(KEY_PREFIX + "col.weapon"),
                CombatWalkerWeaponProxyMenu.WEAPON_SLOT_X + 3, COLUMN_HEADER_Y, 0.55F, COLOR_DIM);
        drawRightAlignedClipped(graphics, this.font,
                Component.translatable(KEY_PREFIX + "col.ammo_filter"),
                FILTER_SLOT_X + 16, COLUMN_HEADER_Y, 0.55F, 72, COLOR_DIM);
    }

    private void renderListLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        for (VisibleItem visible : visibleItems) {
            LowerItem item = visible.item;
            int top = visible.top;
            switch (item.kind) {
                case HAND_ROW -> {
                    boolean active = this.menu.isActiveHand(item.index);
                    Component label = Component.translatable(item.index == 0
                            ? KEY_PREFIX + "hand_left"
                            : KEY_PREFIX + "hand_right");
                    if (!active) {
                        label = label.copy().append(Component.translatable(KEY_PREFIX + "hand_missing"));
                    }
                    drawScaledClipped(graphics, this.font, label,
                            CombatWalkerWeaponProxyMenu.WEAPON_SLOT_X + 27, top + 11, 0.66F,
                            LIST_TEXT_W - 27, active ? COLOR_TEXT : COLOR_MUTED);
                }
                case MOUNTED_HEADER -> drawScaled(graphics, this.font,
                        Component.translatable(KEY_PREFIX + "mounted_header"),
                        LEFT_PANEL_X + 12, top + 5, 0.68F, COLOR_TEXT);
                case MOUNTED_ROW -> {
                    BlockPos pos = this.menu.mountedAt(item.index);
                    drawScaledClipped(graphics, this.font, mountedName(pos, item.index),
                            LEFT_PANEL_X + 12, top + 5, 0.62F, LIST_TEXT_W, COLOR_NAME);
                }
                case MOUNTED_EMPTY -> drawScaled(graphics, this.font,
                        Component.translatable(KEY_PREFIX + "mounted_empty"),
                        LEFT_PANEL_X + 16, top + 4, 0.64F, COLOR_MUTED);
                case CANNON_HEADER -> drawScaledClipped(graphics, this.font,
                        Component.translatable(KEY_PREFIX + "cannon.header", this.menu.totalCannonCount()),
                        CONTENT_X, top + 5, 0.62F, LIST_TEXT_W, COLOR_TEXT);
                case CANNON_LIMIT -> drawScaledClipped(graphics, this.font,
                        Component.translatable(KEY_PREFIX + "cannon.limit",
                                CombatWalkerWeaponProxyMenu.MAX_CANNONS, this.menu.hiddenCannonCount()),
                        CONTENT_X, top + 4, 0.54F, LIST_TEXT_W, COLOR_WARN);
                case CANNON_ROW -> renderCannonRowLabels(graphics, item.index, top, mouseX, mouseY);
                case CANNON_EMPTY -> drawScaledClipped(graphics, this.font,
                        menu.computer() != null ? wireless("no_mounts") : Component.translatable(KEY_PREFIX + "cannons_empty"),
                        CONTENT_X, top + 4, 0.56F, LIST_TEXT_W, COLOR_MUTED);
                case MINER_HEADER -> drawScaled(graphics, this.font,
                        Component.translatable(KEY_PREFIX + "miner.header"),
                        LEFT_PANEL_X + 12, top + 5, 0.68F, COLOR_TEXT);
                case MINER_ROW -> renderMinerRowLabels(graphics, item.index, top);
                case MINER_EMPTY -> drawScaledClipped(graphics, this.font,
                        Component.translatable(KEY_PREFIX + "miner.empty"),
                        CONTENT_X, top + 4, 0.56F, LIST_TEXT_W, COLOR_MUTED);
            }
        }
        renderScrollbar(graphics);
    }

    private void renderScrollbar(GuiGraphics graphics) {
        int pages = pageCount();
        if (pages <= 1) {
            return;
        }
        int barX = LEFT_PANEL_X + LEFT_PANEL_W - 9;
        int trackTop = LIST_TOP + 2;
        int trackBottom = LIST_BOTTOM - 2;
        int trackH = trackBottom - trackTop;
        graphics.fill(barX, trackTop, barX + 3, trackBottom, 0x552A3442);
        int thumbH = Math.max(18, trackH / pages);
        int thumbY = trackTop + (trackH - thumbH) * listPage / (pages - 1);
        graphics.fill(barX, thumbY, barX + 3, thumbY + thumbH, 0xCC7FB4E8);
    }

    private void renderCannonRowLabels(GuiGraphics graphics, int row, int rowY, int mouseX, int mouseY) {
        CannonMountInfo info = this.menu.cannonAt(row);
        if (info == null) {
            return;
        }
        // Line 1: type summary using the same translation keys as the HUD readout.
        drawScaledClipped(graphics, this.font, cannonDisplayName(info),
                CONTENT_X, rowY + 2, NAME_SCALE, CONTENT_W, COLOR_NAME);
        // Line 2: detailed part counts and breech kind.
        drawFitted(graphics, this.font, CannonDisplayText.composition(info),
                CONTENT_X, rowY + 10, DETAIL_MAX_SCALE, DETAIL_MIN_SCALE, CONTENT_W, COLOR_DIM);
        // Line 3: two-axis configuration — trigger button (left) and aim-source button (right).
        int buttonY = rowY + BIND_BUTTON_Y_OFFSET;
        ComputerPayload.Row wirelessRow = menu.computer() == null ? null : menu.computer().rows().get(row);
        boolean hovered = isBindButtonHovered(row, mouseX, mouseY)
                || wirelessRow != null && wirelessRow.proxy().equals(selectedProxy);
        graphics.fill(TRIGGER_BUTTON_X, buttonY, TRIGGER_BUTTON_X + TRIGGER_BUTTON_WIDTH,
                buttonY + BIND_BUTTON_HEIGHT, hovered ? 0xFF2C4058 : 0xFF222D3A);
        border(graphics, TRIGGER_BUTTON_X, buttonY, TRIGGER_BUTTON_WIDTH, BIND_BUTTON_HEIGHT,
                hovered ? 0xFF7FB4E8 : 0xFF4C6380);
        boolean hasFrequency = wirelessRow != null && !wirelessRow.frequency().isEmpty();
        if (hasFrequency) {
            graphics.pose().pushPose();
            graphics.pose().translate(TRIGGER_BUTTON_X + TRIGGER_BUTTON_WIDTH - 18, buttonY + 1, 0);
            graphics.pose().scale(0.44F, 0.44F, 1);
            graphics.renderItem(wirelessRow.frequency().first(), 0, 0);
            graphics.renderItem(wirelessRow.frequency().second(), 19, 0);
            graphics.pose().popPose();
        }
        drawScaledClipped(graphics, this.font, wirelessRow == null ? bindingLabel(info.effectiveAssignment())
                        : wireless(wirelessRow.rule() == WeaponBinding.Rule.OFF ? "select" : "frequency"),
                TRIGGER_BUTTON_X + 4, buttonY + 2, BUTTON_TEXT_SCALE, TRIGGER_BUTTON_WIDTH - (hasFrequency ? 23 : 7),
                hovered ? COLOR_BRIGHT : COLOR_NAME);
        boolean aimHovered = isAimButtonHovered(row, mouseX, mouseY);
        boolean aimSelectable = wirelessRow == null && !info.fixedMount() && AimSource.allowedFor(info.family()).size() > 1;
        graphics.fill(AIM_BUTTON_X, buttonY, AIM_BUTTON_X + AIM_BUTTON_WIDTH,
                buttonY + BIND_BUTTON_HEIGHT, aimHovered && aimSelectable ? 0xFF2C4058 : 0xFF1B242E);
        border(graphics, AIM_BUTTON_X, buttonY, AIM_BUTTON_WIDTH, BIND_BUTTON_HEIGHT,
                !aimSelectable ? 0xFF39424E : aimHovered ? 0xFF7FB4E8 : 0xFF4C6380);
        drawScaledClipped(graphics, this.font, info.fixedMount()
                        ? Component.translatable(KEY_PREFIX + "cannon_aim.fixed_mount")
                        : wirelessRow != null ? wireless("aim") : aimSourceLabel(info.aimSource()),
                AIM_BUTTON_X + 4, buttonY + 2, BUTTON_TEXT_SCALE, AIM_BUTTON_WIDTH - 7,
                !aimSelectable ? COLOR_MUTED : aimHovered ? COLOR_BRIGHT : COLOR_NAME);
        // Filter column: big cannons get a second ghost slot for propellant.
        // Tiny captions directly above the slots distinguish projectile from
        // propellant without consuming row text width; autocannons keep the
        // existing single-filter caption to the left of their only slot.
        if (info.family() == CannonMountInfo.Family.BIG_CANNON) {
            int ammoX = CombatWalkerWeaponProxyMenu.CANNON_AMMO_SLOT_X;
            int propellantX = CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_X;
            drawRightAlignedClipped(graphics, this.font,
                    Component.translatable(KEY_PREFIX + "cannon.filter.projectile"),
                    ammoX + 16, rowY + 1, SLOT_CAPTION_SCALE, 16, COLOR_DIM);
            drawRightAlignedClipped(graphics, this.font,
                    Component.translatable(KEY_PREFIX + "cannon.filter.propellant"),
                    propellantX + 16, rowY + 1, SLOT_CAPTION_SCALE, 16, COLOR_DIM);
        } else {
            Component filterLabel = Component.translatable(KEY_PREFIX + "cannon.ammo_filter");
            drawRightAlignedClipped(graphics, this.font, filterLabel, FILTER_LABEL_RIGHT, rowY + 12,
                    FILTER_LABEL_SCALE, FILTER_LABEL_MAX_W, COLOR_DIM);
        }
    }

    private static Component wireless(String name, Object... args) {
        return Component.translatable("gui.letitwalk_combat_walkers.computer." + name, args);
    }

    private static Component ruleName(ComputerPayload.Row row) {
        return wireless(row.rule().name().toLowerCase(Locale.ROOT));
    }

    private ComputerPayload.Row selectedRow() {
        if (selectedProxy == null || menu.computer() == null) return null;
        for (var row : menu.computer().rows()) {
            if (row.proxy().equals(selectedProxy)) return row;
        }
        selectedProxy = null;
        return null;
    }

    private static boolean inside(double x, double y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    private static int frequencySlot(double x, double y) {
        if (inside(x, y, 302, 66, 18, 18)) return 0;
        if (inside(x, y, 339, 66, 18, 18)) return 1;
        return -1;
    }

    private void wirelessButton(GuiGraphics g, int x, int y, int w, Component text, boolean enabled, int mx, int my) {
        boolean hot = enabled && inside(mx, my, x, y, w, 13);
        g.fill(x, y, x + w, y + 13, hot ? 0xFF2C4058 : 0xFF1B242E);
        border(g, x, y, w, 13, !enabled ? 0xFF39424E : hot ? 0xFF7FB4E8 : 0xFF4C6380);
        drawScaledClipped(g, font, text, x + 4, y + 4, 0.62F, w - 7, enabled ? COLOR_NAME : COLOR_MUTED);
    }

    /** The editor uses the empty space above the inventory, leaving all slots on the original grid. */
    private void renderWirelessPanel(GuiGraphics g, int mx, int my) {
        var page = menu.computer();
        if (page.banks() > 1) {
            wirelessButton(g, 338, 26, 13, Component.literal("<"), page.bank() > 0, mx, my);
            drawScaledClipped(g, font, wireless("bank", page.bank() + 1, page.banks()), 357, 30, 0.56F, 72, COLOR_NAME);
            wirelessButton(g, 432, 26, 13, Component.literal(">"), page.bank() + 1 < page.banks(), mx, my);
        }
        var row = selectedRow();
        if (row == null) return;
        g.fill(283, 44, 445, 144, 0xF0161B23);
        border(g, 283, 44, 162, 100, 0xFF3C4758);
        drawScaledClipped(g, font, wireless("heading", cannonDisplayName(row.info())), 291, 51, 0.72F, 148, COLOR_TEXT);
        int slot = frequencySlot(mx, my);
        for (int i = 0; i < 2; i++) {
            int x = 303 + 37 * i;
            drawScaled(g, font, Component.literal(i == 0 ? "A" : "B"), x - 10, 72, 0.7F, COLOR_DIM);
            drawSlotBox(g, x, 67, true);
            if (slot == i) border(g, x - 1, 66, 18, 18, 0xFF7FB4E8);
            g.renderItem(i == 0 ? row.frequency().first() : row.frequency().second(), x, 67);
        }
        boolean enabled = row.rule() != WeaponBinding.Rule.OFF;
        drawScaledClipped(g, font, wireless(enabled ? "enabled" : "off"), 365, 72, 0.58F, 74,
                enabled ? 0xFF94D8B6 : COLOR_MUTED);
        wirelessButton(g, 291, 92, 148, row.frequency().isEmpty() ? wireless("need_frequency") : ruleName(row),
                !row.frequency().isEmpty(), mx, my);
        wirelessButton(g, 291, 109, 148, wireless(row.pulse() ? "pulse" : "hold"), true, mx, my);
        drawFitted(g, font, wireless("hint"), 291, 130, 0.58F, 0.46F, 148, COLOR_DIM);
    }

    private boolean clickWireless(double x, double y, int button) {
        var page = menu.computer();
        if (page.banks() > 1 && (inside(x, y, 338, 26, 13, 13) || inside(x, y, 432, 26, 13, 13))) {
            boolean forward = x >= 432;
            if (forward ? page.bank() + 1 < page.banks() : page.bank() > 0) {
                selectedProxy = null;
                listPage = 0;
                sendMenuButton(forward ? CombatWalkerWeaponProxyMenu.NEXT_BANK : CombatWalkerWeaponProxyMenu.PREVIOUS_BANK);
            }
            return true;
        }
        var row = selectedRow();
        if (row == null || !inside(x, y, 283, 44, 162, 100)) return false;
        ComputerPayload.Action action;
        int slot = frequencySlot(x, y);
        if (slot == 0) action = button == 1 ? ComputerPayload.Action.CLEAR_A : ComputerPayload.Action.SET_A;
        else if (slot == 1) action = button == 1 ? ComputerPayload.Action.CLEAR_B : ComputerPayload.Action.SET_B;
        else if (inside(x, y, 291, 92, 148, 13) && !row.frequency().isEmpty())
            action = button == 1 ? ComputerPayload.Action.PREV_RULE : ComputerPayload.Action.NEXT_RULE;
        else if (inside(x, y, 291, 109, 148, 13)) action = ComputerPayload.Action.PULSE;
        else return true;
        ComputerPayload.send(menu.containerId, row, action);
        return true;
    }

    private void renderPageIndicator(GuiGraphics graphics) {
        drawScaled(graphics, this.font,
                Component.translatable(KEY_PREFIX + "page", listPage + 1, pageCount()),
                PAGE_X, PAGE_Y, PAGE_SCALE, COLOR_NAME);
    }

    private void renderMinerRowLabels(GuiGraphics graphics, int row, int rowY) {
        MinerProxyInfo info = this.menu.minerAt(row);
        if (info == null) {
            return;
        }
        Component name = Component.translatable("block.letitwalk_combat_walkers."
                + info.slot().serializedName());
        drawScaledClipped(graphics, this.font, name, CONTENT_X, rowY + 2,
                NAME_SCALE, CONTENT_W, COLOR_NAME);
        Component stats = Component.translatable(KEY_PREFIX + "miner.row",
                info.configuredCount(), info.filters().size(),
                formatStat(info.slot().minerRange()), info.slot().maxConcurrentBlocks(),
                formatStat(info.slot().toolSpeed()));
        drawFitted(graphics, this.font, stats, CONTENT_X, rowY + 10,
                0.48F, 0.40F, LIST_TEXT_W, COLOR_DIM);
    }

    private static String formatStat(double value) {
        long rounded = Math.round(value);
        return Math.abs(value - rounded) < 1.0E-6D ? Long.toString(rounded) : Double.toString(value);
    }

    private void renderHoverTooltips(GuiGraphics graphics, int uiMouseX, int uiMouseY,
                                     int screenMouseX, int screenMouseY) {
        // Any occupied visible slot (hands, ammo marks, cannon filters, player
        // inventory) gets the same item tooltip as an inventory screen. Item
        // info takes precedence over the filter click hint for a filled ghost slot.
        if (this.menu.getCarried().isEmpty() && this.hoveredSlot != null && this.hoveredSlot.hasItem()) {
            this.renderTooltip(graphics, screenMouseX, screenMouseY);
            return;
        }
        Component tooltip = hoverTooltip(uiMouseX, uiMouseY);
        if (tooltip != null) {
            graphics.renderTooltip(this.font, tooltip, screenMouseX, screenMouseY);
        }
    }

    private Component mountedName(BlockPos pos, int index) {
        if (pos != null && this.minecraft != null && this.minecraft.level != null) {
            var state = this.minecraft.level.getBlockState(pos);
            if (!state.isAir()) {
                return state.getBlock().getName();
            }
        }
        return Component.translatable(KEY_PREFIX + "mounted_fallback", index + 1);
    }

    private Component hoverTooltip(int uiMouseX, int uiMouseY) {
        if (this.minecraft == null || this.minecraft.player == null) {
            return null;
        }
        if (menu.computer() != null) {
            var selected = selectedRow();
            if (selected != null) {
                int slot = frequencySlot(uiMouseX, uiMouseY);
                if (slot >= 0) {
                    ItemStack stack = slot == 0 ? selected.frequency().first() : selected.frequency().second();
                    return stack.isEmpty() ? wireless("hint") : stack.getHoverName();
                }
                if (inside(uiMouseX, uiMouseY, 291, 92, 148, 13)) {
                    return wireless(selected.frequency().isEmpty() ? "need_frequency" : "rule_help");
                }
            }
        }
        for (VisibleItem visible : visibleItems) {
            if (visible.item.kind != LowerKind.CANNON_ROW) {
                continue;
            }
            int row = visible.item.index;
            if (isBindButtonHovered(row, uiMouseX, uiMouseY)) {
                if (menu.computer() != null) {
                    var entry = menu.computer().rows().get(row);
                    return wireless("select_help", entry.proxy().toShortString(), ruleName(entry));
                }
                return Component.translatable(KEY_PREFIX + "cannon_cycle_help");
            }
            if (isAimButtonHovered(row, uiMouseX, uiMouseY)) {
                CannonMountInfo info = this.menu.cannonAt(row);
                if (menu.computer() != null && info != null && !info.fixedMount()) return wireless("aim_help");
                return Component.translatable(KEY_PREFIX + (info != null && info.fixedMount()
                        ? "cannon_aim.fixed_mount_help" : "cannon_aim_cycle_help"));
            }
            int slotX = CombatWalkerWeaponProxyMenu.CANNON_AMMO_SLOT_X;
            int slotY = visible.top + CombatWalkerWeaponProxyMenu.CANNON_SLOT_Y_OFFSET;
            CannonMountInfo info = this.menu.cannonAt(row);
            if (info != null && info.family() == CannonMountInfo.Family.BIG_CANNON) {
                int propellantX = CombatWalkerWeaponProxyMenu.CANNON_PROPELLANT_SLOT_X;
                if (uiMouseX >= propellantX - 1 && uiMouseX < propellantX + 17
                        && uiMouseY >= slotY - 1 && uiMouseY < slotY + 17) {
                    return menu.computer() == null ? Component.translatable(KEY_PREFIX + "cannon_propellant_filter_click_help")
                            : wireless("propellant_help");
                }
            }
            if (uiMouseX >= slotX - 1 && uiMouseX < slotX + 17
                    && uiMouseY >= slotY - 1 && uiMouseY < slotY + 17) {
                if (menu.computer() != null && info != null && info.family() == CannonMountInfo.Family.BIG_CANNON)
                    return wireless("shell_help");
                return Component.translatable(KEY_PREFIX + "cannon_filter_click_help");
            }
        }
        for (VisibleItem visible : visibleItems) {
            if (visible.item.kind != LowerKind.MINER_ROW) {
                continue;
            }
            MinerProxyInfo info = this.menu.minerAt(visible.item.index);
            if (info == null) {
                continue;
            }
            int slotY = visible.top + CombatWalkerWeaponProxyMenu.MINER_SLOT_Y_OFFSET;
            for (int i = 0; i < info.filters().size(); i++) {
                int slotX = CombatWalkerWeaponProxyMenu.minerFilterX(info.slot(), i);
                if (uiMouseX >= slotX - 1 && uiMouseX < slotX + 17
                        && uiMouseY >= slotY - 1 && uiMouseY < slotY + 17) {
                    return Component.translatable(KEY_PREFIX + "miner.filter_click_help");
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Unified scrollable-column layout and pagination
    // ------------------------------------------------------------------

    /**
     * Rebuilds the flattened hand + mounted + cannon list, snaps the current
     * page to item boundaries, places the visible slots and parks every other
     * list slot outside the GUI. Slot indices, containers and menu activity do
     * not change; only the client viewport moves.
     */
    private void updateLowerListLayout() {
        lowerItems.clear();
        boolean walker = menu.computer() == null || menu.computer().walker();
        if (walker) addWalkerWeapons();
        lowerItems.add(new LowerItem(LowerKind.CANNON_HEADER, -1, LIST_HEADER_H));
        if (menu.computer() == null && this.menu.hiddenCannonCount() > 0) {
            lowerItems.add(new LowerItem(LowerKind.CANNON_LIMIT, -1, LIST_NOTE_H));
        }
        int cannons = this.menu.cannonCount();
        if (cannons == 0) {
            lowerItems.add(new LowerItem(LowerKind.CANNON_EMPTY, -1, LIST_NOTE_H));
        } else {
            for (int i = 0; i < cannons; i++) {
                lowerItems.add(new LowerItem(LowerKind.CANNON_ROW, i,
                        CombatWalkerWeaponProxyMenu.CANNON_ROW_HEIGHT));
            }
        }
        if (walker) addMiners();
        paginateList();
    }

    private void addWalkerWeapons() {
        for (int i = 0; i < CombatWalkerWeaponProxyMenu.MAX_HANDS; i++) {
            lowerItems.add(new LowerItem(LowerKind.HAND_ROW, i, CombatWalkerWeaponProxyMenu.HAND_ROW_HEIGHT));
        }
        lowerItems.add(new LowerItem(LowerKind.MOUNTED_HEADER, -1, LIST_HEADER_H));
        int mounted = this.menu.mountedCount();
        if (mounted == 0) {
            lowerItems.add(new LowerItem(LowerKind.MOUNTED_EMPTY, -1, LIST_NOTE_H));
        } else {
            for (int i = 0; i < mounted; i++) {
                lowerItems.add(new LowerItem(LowerKind.MOUNTED_ROW, i,
                        CombatWalkerWeaponProxyMenu.MOUNTED_ROW_HEIGHT));
            }
        }
    }

    private void addMiners() {
        lowerItems.add(new LowerItem(LowerKind.MINER_HEADER, -1, LIST_HEADER_H));
        int miners = this.menu.minerCount();
        if (miners == 0) {
            lowerItems.add(new LowerItem(LowerKind.MINER_EMPTY, -1, LIST_NOTE_H));
        } else {
            for (int i = 0; i < miners; i++) {
                lowerItems.add(new LowerItem(LowerKind.MINER_ROW, i,
                        CombatWalkerWeaponProxyMenu.MINER_ROW_HEIGHT));
            }
        }

    }

    private void paginateList() {
        pageStarts.clear();
        int cursor = 0;
        while (cursor < lowerItems.size()) {
            pageStarts.add(cursor);
            int used = 0;
            while (cursor < lowerItems.size()) {
                int height = lowerItems.get(cursor).height();
                if (used > 0 && used + height > LIST_VIEW_H) {
                    break;
                }
                used += height;
                cursor++;
            }
            // Never strand a section heading alone at the bottom of a page:
            // carry it over so the heading stays with at least its first row.
            if (cursor - pageStarts.get(pageStarts.size() - 1) > 1
                    && isSectionHeader(lowerItems.get(cursor - 1).kind())) {
                cursor--;
            }
        }
        if (pageStarts.isEmpty()) {
            pageStarts.add(0);
        }
        if (listPage < 0) {
            listPage = 0;
        } else if (listPage >= pageStarts.size()) {
            listPage = pageStarts.size() - 1;
        }

        visibleItems.clear();
        int[] handWeaponYs = new int[CombatWalkerWeaponProxyMenu.MAX_HANDS];
        int[] handFilterYs = new int[CombatWalkerWeaponProxyMenu.MAX_HANDS];
        int[] mountedSlotYs = new int[CombatWalkerWeaponProxyMenu.MAX_MOUNTED_WEAPONS];
        int[] cannonSlotYs = new int[CombatWalkerWeaponProxyMenu.MAX_CANNONS];
        int[] cannonPropellantSlotYs = new int[CombatWalkerWeaponProxyMenu.MAX_CANNONS];
        int[] minerFilterYs = new int[CombatWalkerWeaponProxyMenu.MINER_FILTER_COUNT];
        Arrays.fill(handWeaponYs, CombatWalkerWeaponProxyMenu.HIDDEN_SLOT_COORD);
        Arrays.fill(handFilterYs, CombatWalkerWeaponProxyMenu.HIDDEN_SLOT_COORD);
        Arrays.fill(mountedSlotYs, CombatWalkerWeaponProxyMenu.HIDDEN_SLOT_COORD);
        Arrays.fill(cannonSlotYs, CombatWalkerWeaponProxyMenu.HIDDEN_SLOT_COORD);
        Arrays.fill(cannonPropellantSlotYs, CombatWalkerWeaponProxyMenu.HIDDEN_SLOT_COORD);
        Arrays.fill(minerFilterYs, CombatWalkerWeaponProxyMenu.HIDDEN_SLOT_COORD);
        if (lowerItems.isEmpty()) {
            this.menu.layoutClientSlots(handWeaponYs, handFilterYs, mountedSlotYs, cannonSlotYs,
                    cannonPropellantSlotYs, minerFilterYs);
            return;
        }
        int used = 0;
        int end = listPage + 1 < pageStarts.size() ? pageStarts.get(listPage + 1) : lowerItems.size();
        for (int i = pageStarts.get(listPage); i < end; i++) {
            LowerItem item = lowerItems.get(i);
            if (used + item.height() > LIST_VIEW_H) {
                break;
            }
            int top = LIST_TOP + used;
            visibleItems.add(new VisibleItem(item, top));
            if (item.kind() == LowerKind.HAND_ROW) {
                int slotY = top + HAND_SLOT_VISIBLE_Y_OFFSET;
                handWeaponYs[item.index()] = slotY;
                handFilterYs[item.index()] = slotY;
            } else if (item.kind() == LowerKind.MOUNTED_ROW) {
                mountedSlotYs[item.index()] = top + CombatWalkerWeaponProxyMenu.MOUNTED_SLOT_Y_OFFSET;
            } else if (item.kind() == LowerKind.CANNON_ROW) {
                cannonSlotYs[item.index()] = top + CombatWalkerWeaponProxyMenu.CANNON_SLOT_Y_OFFSET;
                CannonMountInfo info = this.menu.cannonAt(item.index());
                if (info != null && info.family() == CannonMountInfo.Family.BIG_CANNON) {
                    cannonPropellantSlotYs[item.index()] = top + CombatWalkerWeaponProxyMenu.CANNON_SLOT_Y_OFFSET;
                }
            } else if (item.kind() == LowerKind.MINER_ROW) {
                MinerProxyInfo info = this.menu.minerAt(item.index());
                if (info != null) {
                    for (int filterIndex = 0; filterIndex < info.filters().size(); filterIndex++) {
                        int global = CombatWalkerWeaponProxyMenu.minerFilterSlotIndex(
                                info.slot(), filterIndex);
                        minerFilterYs[global - CombatWalkerWeaponProxyMenu.MINER_FILTER_SLOT_START] =
                                top + CombatWalkerWeaponProxyMenu.MINER_SLOT_Y_OFFSET;
                    }
                }
            }
            used += item.height();
        }
        this.menu.layoutClientSlots(handWeaponYs, handFilterYs, mountedSlotYs, cannonSlotYs,
                cannonPropellantSlotYs, minerFilterYs);
    }

    private static boolean isSectionHeader(LowerKind kind) {
        return kind == LowerKind.MOUNTED_HEADER || kind == LowerKind.CANNON_HEADER
                || kind == LowerKind.MINER_HEADER;
    }

    private int visibleCannonRowTop(int row) {
        for (VisibleItem visible : visibleItems) {
            if (visible.item.kind == LowerKind.CANNON_ROW && visible.item.index == row) {
                return visible.top;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------
    // Input routing
    // ------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private List<GuiEventListener> mutableChildren() {
        return (List<GuiEventListener>) (List<?>) this.children();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        UiFrame frame = uiFrame();
        double uiX = logicalX(mouseX, frame);
        double uiY = logicalY(mouseY, frame);
        this.updateLowerListLayout();
        if (button == 0 || button == 1) {
            if (menu.computer() != null && clickWireless(uiX, uiY, button)) return true;
            // Fire-binding cycle buttons on visible cannon rows: consume the
            // click so it never reaches a slot; only the vanilla menu-button id is sent.
            for (int i = 0; i < this.menu.cannonCount(); i++) {
                if (isBindButtonHovered(i, uiX, uiY)) {
                    if (menu.computer() != null) {
                        var pos = menu.computer().rows().get(i).proxy();
                        selectedProxy = pos.equals(selectedProxy) ? null : pos;
                        return true;
                    }
                    boolean forward = button == 0 && !Screen.hasShiftDown();
                    int id = forward
                            ? CombatWalkerWeaponProxyMenu.BUTTON_CYCLE_FORWARD_BASE + i
                            : CombatWalkerWeaponProxyMenu.BUTTON_CYCLE_BACKWARD_BASE + i;
                    sendMenuButton(id);
                    return true;
                }
                if (isAimButtonHovered(i, uiX, uiY)) {
                    CannonMountInfo info = this.menu.cannonAt(i);
                    if (menu.computer() != null || info != null && info.fixedMount()) return true;
                    boolean forward = button == 0 && !Screen.hasShiftDown();
                    int id = forward
                            ? CombatWalkerWeaponProxyMenu.BUTTON_AIM_FORWARD_BASE + i
                            : CombatWalkerWeaponProxyMenu.BUTTON_AIM_BACKWARD_BASE + i;
                    sendMenuButton(id);
                    return true;
                }
            }
        }
        // External screen widgets (FTB's sidebar among them) are never drawn
        // on this custom canvas and must not receive input either. Detach all
        // foreign children while the vanilla slot path runs in logical space.
        List<GuiEventListener> children = mutableChildren();
        List<GuiEventListener> external = new ArrayList<>(children);
        // Ghost filter slots, hand slots and the player inventory use the vanilla slot click path.
        children.clear();
        try {
            return super.mouseClicked(uiX, uiY, button);
        } finally {
            children.addAll(external);
        }
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        UiFrame frame = uiFrame();
        List<GuiEventListener> children = mutableChildren();
        List<GuiEventListener> external = new ArrayList<>(children);
        children.clear();
        try {
            return super.mouseReleased(logicalX(mouseX, frame), logicalY(mouseY, frame), button);
        } finally {
            children.addAll(external);
        }
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        UiFrame frame = uiFrame();
        List<GuiEventListener> children = mutableChildren();
        List<GuiEventListener> external = new ArrayList<>(children);
        children.clear();
        try {
            return super.mouseDragged(
                    logicalX(mouseX, frame), logicalY(mouseY, frame), button, dragX, dragY);
        } finally {
            children.addAll(external);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        UiFrame frame = uiFrame();
        double uiX = logicalX(mouseX, frame);
        double uiY = logicalY(mouseY, frame);
        boolean overLeftPanel = uiX >= LEFT_PANEL_X && uiX < LEFT_PANEL_X + LEFT_PANEL_W
                && uiY >= LEFT_PANEL_Y && uiY < LEFT_PANEL_Y + LEFT_PANEL_H;
        if (scrollY != 0.0D && overLeftPanel) {
            this.updateLowerListLayout();
            int target = listPage + (scrollY < 0.0D ? 1 : -1);
            target = Math.max(0, Math.min(pageStarts.size() - 1, target));
            if (target != listPage) {
                listPage = target;
                selectedProxy = null;
                this.updateLowerListLayout();
                this.hoveredSlot = null;
                this.clearDraggingState();
            }
            return true;
        }
        List<GuiEventListener> children = mutableChildren();
        List<GuiEventListener> external = new ArrayList<>(children);
        children.clear();
        try {
            return super.mouseScrolled(uiX, uiY, scrollX, scrollY);
        } finally {
            children.addAll(external);
        }
    }

    private void sendMenuButton(int id) {
        if (this.minecraft != null && this.minecraft.gameMode != null && this.minecraft.player != null) {
            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
        }
    }

    // ------------------------------------------------------------------
    // Text helpers
    // ------------------------------------------------------------------

    private boolean isBindButtonHovered(int row, double uiX, double uiY) {
        int rowY = visibleCannonRowTop(row);
        if (rowY < 0) {
            return false;
        }
        int top = rowY + BIND_BUTTON_Y_OFFSET;
        return uiX >= TRIGGER_BUTTON_X && uiX < TRIGGER_BUTTON_X + TRIGGER_BUTTON_WIDTH
                && uiY >= top && uiY < top + BIND_BUTTON_HEIGHT;
    }

    private boolean isAimButtonHovered(int row, double uiX, double uiY) {
        int rowY = visibleCannonRowTop(row);
        if (rowY < 0) {
            return false;
        }
        int top = rowY + BIND_BUTTON_Y_OFFSET;
        return uiX >= AIM_BUTTON_X && uiX < AIM_BUTTON_X + AIM_BUTTON_WIDTH
                && uiY >= top && uiY < top + BIND_BUTTON_HEIGHT;
    }

    /**
     * Localised display name of a cannon mount, mirroring the armament readout
     * contract: {@code hud.letitwalk_combat_walkers.cannon.autocannon.<material>}
     * / {@code ...cannon.cannon.<material>} for bundled CBC materials, otherwise
     * {@code ...other} with {@code [displayLength, material display name]}.
     */
    public static Component cannonDisplayName(CannonMountInfo info) {
        boolean autocannon = info.family() == CannonMountInfo.Family.AUTOCANNON;
        ResourceLocation materialId = info.materialId();
        boolean known = CBC_NAMESPACE.equals(materialId.getNamespace())
                && (autocannon ? KNOWN_AUTOCANNON_MATERIALS : KNOWN_BIG_CANNON_MATERIALS)
                .contains(materialId.getPath());
        String prefix = autocannon ? AUTOCANNON_NAME_PREFIX : BIG_CANNON_NAME_PREFIX;
        String displayLength = Integer.toString(info.displayLength());
        if (known) {
            return Component.translatable(prefix + materialId.getPath(), displayLength);
        }
        return Component.translatable(prefix + "other", displayLength, materialDisplayName(materialId));
    }

    private static Component materialDisplayName(ResourceLocation materialId) {
        String path = materialId.getPath();
        if (CBC_NAMESPACE.equals(materialId.getNamespace())) {
            String key = "material." + path;
            return I18n.exists(key) ? Component.translatable(key) : Component.literal(path);
        }
        return Component.literal(materialId.toString());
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
