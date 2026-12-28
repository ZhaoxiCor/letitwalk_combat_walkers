package com.combatwalkers.client;

import com.combatwalkers.content.CombatWalkerControllerMenu;
import com.combatwalkers.content.CombatWalkerCoreItem;
import com.combatwalkers.content.WalkerEquipmentSlot;
import com.combatwalkers.network.CombatWalkerControllerConfigPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Combat Walker Controller GUI with four pages:
 * <ul>
 *     <li>Walker Attributes: live health, armor, capacitance, heat, power grid and CPU
 *     rows with name, progress bar and current/max value.</li>
 *     <li>Walker Configuration: the original Construction Mode and torso height
 *     stabilization (gait stability) switches.</li>
 *     <li>Walker Core: one core storage slot plus the player inventory. Inserting a
 *     core item replaces the walker's attributes with the core's values.</li>
 *     <li>Equipment: dedicated radar controller and auxiliary lock controller
 *     slots plus the player inventory; each installed controller reserves
 *     5 CPU and 2 power grid.</li>
 * </ul>
 *
 * <p>Rendering is done on a fixed logical canvas that is scaled to fit the current
 * window. Mouse coordinates are converted to the same logical space before any hit
 * testing or container slot interaction.</p>
 */
public class CombatWalkerControllerScreen extends AbstractContainerScreen<CombatWalkerControllerMenu> {
    private enum Page {
        ATTRIBUTES,
        CONFIG,
        CORE,
        EQUIPMENT
    }

    private static final int GUI_W = 520;
    private static final int GUI_H = 252;
    private static final int SCREEN_MARGIN = 4;
    private static final int PANEL_X = 20;
    private static final int PANEL_W = 480;

    private static final int TAB_Y = 24;
    private static final int TAB_H = 24;
    private static final int TAB_W = 117;
    private static final int TAB_GAP = 2;

    private static final int CONTENT_Y = 54;
    private static final int CONTENT_H = 168;

    private static final int ATTR_TOP = 62;
    private static final int ATTR_ROW_H = 26;
    private static final int ATTR_ROW_INNER_H = 24;
    private static final int BAR_X = PANEL_X + 136;
    private static final int BAR_W = 250;
    private static final int BAR_H = 10;

    private static final int CONSTRUCTION_Y = 62;
    private static final int ROW_H = 38;
    private static final int ROW_GAP = 10;
    private static final int POSE_Y = CONSTRUCTION_Y + ROW_H + ROW_GAP;
    private static final int TOGGLE_W = 104;
    private static final int TOGGLE_H = 22;
    private static final int TOGGLE_X = PANEL_X + PANEL_W - 16 - TOGGLE_W;
    private static final int CONSTRUCTION_TOGGLE_Y = CONSTRUCTION_Y + (ROW_H - TOGGLE_H) / 2;
    private static final int POSE_TOGGLE_Y = POSE_Y + (ROW_H - TOGGLE_H) / 2;

    private static final int DONE_W = 120;
    private static final int DONE_H = 18;
    private static final int DONE_X = (GUI_W - DONE_W) / 2;
    private static final int DONE_Y = 228;

    private static final String LANG = "gui.letitwalk_combat_walkers.";

    private Page page = Page.ATTRIBUTES;
    private boolean constructionMode;
    private boolean gaitOptimization;
    private boolean lastMenuConstructionMode;
    private boolean lastMenuGaitOptimization;

    public CombatWalkerControllerScreen(CombatWalkerControllerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = GUI_W;
        this.imageHeight = GUI_H;
        this.constructionMode = menu.constructionMode();
        this.gaitOptimization = menu.gaitOptimization();
        this.lastMenuConstructionMode = this.constructionMode;
        this.lastMenuGaitOptimization = this.gaitOptimization;
    }

    @Override
    protected void init() {
        // The logical canvas always starts at (0,0); render() applies the
        // screen-space scale/translation, and mouse input is converted to the
        // same logical space before reaching AbstractContainerScreen.
        this.leftPos = 0;
        this.topPos = 0;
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

    private double logicalX(double screenX, float scale) {
        return (screenX - originX(scale)) / scale;
    }

    private double logicalY(double screenY, float scale) {
        return (screenY - originY(scale)) / scale;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (this.minecraft != null && this.minecraft.player != null && !this.menu.stillValid(this.minecraft.player)) {
            this.onClose();
            return;
        }
        if (this.menu.constructionMode() != this.lastMenuConstructionMode) {
            this.lastMenuConstructionMode = this.menu.constructionMode();
            this.constructionMode = this.lastMenuConstructionMode;
        }
        if (this.menu.gaitOptimization() != this.lastMenuGaitOptimization) {
            this.lastMenuGaitOptimization = this.menu.gaitOptimization();
            this.gaitOptimization = this.lastMenuGaitOptimization;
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
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        // Unused: render() below draws the whole logical canvas itself.
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        // Unused: render() below draws the whole logical canvas itself.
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
        renderTitle(graphics);
        renderTabs(graphics, uiMouseX, uiMouseY);
        renderButton(graphics, DONE_X, DONE_Y, DONE_W, DONE_H,
                Component.translatable(LANG + "done"), doneHit(uiMouseX, uiMouseY));

        this.hoveredSlot = null;
        switch (this.page) {
            case ATTRIBUTES -> renderAttributes(graphics);
            case CONFIG -> renderConfig(graphics, uiMouseX, uiMouseY);
            case CORE -> renderCore(graphics, uiMouseX, uiMouseY);
            case EQUIPMENT -> renderEquipment(graphics, uiMouseX, uiMouseY);
        }
        renderCarriedItem(graphics, uiMouseX, uiMouseY);

        graphics.pose().popPose();

        renderTooltips(graphics, uiMouseX, uiMouseY, mouseX, mouseY);
    }

    private void renderTitle(GuiGraphics graphics) {
        int titleColor = this.menu.destroyed() ? 0xFFFF8A8A : 0xFFE8F1FF;
        graphics.drawString(this.font,
                Component.translatable(LANG + "title.controller"),
                12, 8, titleColor, false);
        if (this.menu.destroyed()) {
            Component destroyed = Component.translatable(LANG + "controller.destroyed");
            graphics.drawString(this.font, destroyed, GUI_W - 12 - this.font.width(destroyed), 8,
                    0xFFFF8A8A, false);
        }
    }

    private void renderTabs(GuiGraphics graphics, int uiMouseX, int uiMouseY) {
        for (int i = 0; i < Page.values().length; i++) {
            int x = tabX(i);
            boolean active = this.page.ordinal() == i;
            boolean hovered = hitTab(i, uiMouseX, uiMouseY) && this.menu.getCarried().isEmpty();
            int fill = active ? 0xFF2B3D57 : (hovered ? 0xFF222D3E : 0xFF181F29);
            int borderColor = active ? 0xFF7FB8FF : 0xFF3C4758;
            graphics.fill(x, TAB_Y, x + TAB_W, TAB_Y + TAB_H, fill);
            border(graphics, x, TAB_Y, TAB_W, TAB_H, borderColor);
            if (active) {
                graphics.fill(x + 1, TAB_Y + TAB_H - 3, x + TAB_W - 1, TAB_Y + TAB_H - 1, 0xFF7FB8FF);
            }
            Component label = Component.translatable(tabKey(i));
            float scale = Math.min(0.78F, (TAB_W - 8.0F) / Math.max(1, this.font.width(label)));
            float textWidth = this.font.width(label) * scale;
            drawScaled(graphics, this.font, label,
                    x + (TAB_W - textWidth) / 2.0F,
                    TAB_Y + (TAB_H - 9.0F * scale) / 2.0F,
                    scale, active ? 0xFFFFFFFF : 0xFFB9C6D8);
        }
    }

    private void renderAttributes(GuiGraphics graphics) {
        graphics.fill(PANEL_X, CONTENT_Y, PANEL_X + PANEL_W, CONTENT_Y + CONTENT_H, 0xF0161B23);
        border(graphics, PANEL_X, CONTENT_Y, PANEL_W, CONTENT_H, 0xFF3C4758);
        renderAttributeRow(graphics, 0, LANG + "attr.health",
                this.menu.shield(), this.menu.maxShield(), 0xFFE05A6B);
        renderAttributeRow(graphics, 1, LANG + "attr.armor",
                this.menu.armor(), this.menu.maxArmor(), 0xFF6FA8FF);
        renderAttributeRow(graphics, 2, LANG + "attr.capacitance",
                this.menu.capacitance(), this.menu.maxCapacitance(), 0xFF4FD6E8);
        renderAttributeRow(graphics, 3, LANG + "attr.heat",
                this.menu.heat(), this.menu.maxHeat(), 0xFFFF9A4D);
        renderAttributeRow(graphics, 4, LANG + "attr.power_grid",
                this.menu.powerGrid(), this.menu.maxPowerGrid(), 0xFFFFD166);
        renderAttributeRow(graphics, 5, LANG + "attr.cpu",
                this.menu.cpu(), this.menu.maxCpu(), 0xFF7BE38B);
    }

    private void renderAttributeRow(GuiGraphics graphics, int index, String nameKey,
                                    double current, double maximum, int color) {
        int y = ATTR_TOP + index * ATTR_ROW_H;
        graphics.fill(PANEL_X + 8, y, PANEL_X + PANEL_W - 8, y + ATTR_ROW_INNER_H,
                index % 2 == 0 ? 0xFF1B222C : 0xFF171D26);
        Component name = Component.translatable(nameKey);
        graphics.drawString(this.font, name, PANEL_X + 20, y + 8, 0xFFE4EDF8, false);

        drawBox(graphics, BAR_X, y + 7, BAR_W, BAR_H, 0xFF0B0F14, 0xFF3C4758);
        double fraction = 0.0D;
        if (Double.isFinite(current) && Double.isFinite(maximum) && maximum > 0.0D) {
            fraction = Math.max(0.0D, Math.min(1.0D, current / maximum));
        }
        int innerWidth = BAR_W - 2;
        int fillWidth = (int) Math.round(innerWidth * fraction);
        if (fillWidth > 0) {
            graphics.fill(BAR_X + 1, y + 8, BAR_X + 1 + fillWidth, y + 8 + (BAR_H - 2), color);
        }
        for (int mark = 1; mark < 4; mark++) {
            int markX = BAR_X + 1 + (innerWidth * mark) / 4;
            graphics.fill(markX, y + 8, markX + 1, y + 8 + (BAR_H - 2), 0x33000000);
        }

        String value = fmt(current) + "/" + fmt(maximum);
        int valueWidth = this.font.width(value);
        graphics.drawString(this.font, value, PANEL_X + PANEL_W - 20 - valueWidth, y + 8,
                0xFFE4EDF8, false);
    }

    private void renderConfig(GuiGraphics graphics, int uiMouseX, int uiMouseY) {
        renderToggleRow(graphics, CONSTRUCTION_Y,
                Component.translatable(LANG + "controller.construction"),
                this.constructionMode, CONSTRUCTION_TOGGLE_Y,
                constructionToggleHit(uiMouseX, uiMouseY));
        renderToggleRow(graphics, POSE_Y,
                Component.translatable("gui.letitwalk_combat_walkers.pose.gait_optimization"),
                this.gaitOptimization, POSE_TOGGLE_Y,
                poseToggleHit(uiMouseX, uiMouseY));
    }

    private void renderToggleRow(GuiGraphics graphics, int y, Component title,
                                 boolean on, int toggleY, boolean hovered) {
        graphics.fill(PANEL_X, y, PANEL_X + PANEL_W, y + ROW_H, 0xF0161B23);
        border(graphics, PANEL_X, y, PANEL_W, ROW_H, 0xFF3C4758);
        drawScaled(graphics, this.font, title, PANEL_X + 16, y + 15, 0.92F, 0xFFE4EDF8);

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
    }

    private void renderCore(GuiGraphics graphics, int uiMouseX, int uiMouseY) {
        graphics.fill(PANEL_X, CONTENT_Y, PANEL_X + PANEL_W, CONTENT_Y + CONTENT_H, 0xF0161B23);
        border(graphics, PANEL_X, CONTENT_Y, PANEL_W, CONTENT_H, 0xFF3C4758);

        int slotX = CombatWalkerControllerMenu.CORE_SLOT_X;
        int slotY = CombatWalkerControllerMenu.CORE_SLOT_Y;
        boolean coreHovered = isOverSlot(this.menu.slots.get(CombatWalkerControllerMenu.CORE_SLOT),
                uiMouseX, uiMouseY);
        drawScaled(graphics, this.font,
                Component.translatable(LANG + "core.slot"),
                slotX - 12, slotY - 18, 0.78F, 0xFFE4EDF8);

        ItemStack installed = this.menu.slots.get(CombatWalkerControllerMenu.CORE_SLOT).getItem();
        Component coreStatus = installed.isEmpty()
                ? Component.translatable(LANG + "core.empty")
                : Component.translatable(LANG + "core.installed", installed.getHoverName());
        drawWrapped(graphics, this.font, coreStatus,
                slotX - 12, slotY + 22, 0.6F,
                installed.isEmpty() ? 0xFF7A8694 : 0xFFA8D8FF, 130, 9.5F);
        drawScaled(graphics, this.font,
                Component.translatable(LANG + "core.max_gear", this.menu.maxSpeedGear()),
                slotX - 12, slotY + 54, 0.62F, 0xFFFFD166);

        graphics.drawString(this.font,
                Component.translatable(LANG + "core.inventory"),
                CombatWalkerControllerMenu.PLAYER_SLOT_X, 130, 0xFFCFE0F3, false);

        // Slot frames first, then the items on top.
        border(graphics, slotX - 3, slotY - 3, 22, 22, coreHovered ? 0xFFA8D8FF : 0xFF4A5D78);
        for (int i = 0; i < this.menu.slots.size(); i++) {
            Slot slot = this.menu.slots.get(i);
            if (i == CombatWalkerControllerMenu.RADAR_SLOT
                    || i == CombatWalkerControllerMenu.AUXILIARY_LOCK_SLOT) {
                continue;
            }
            boolean hovered = isOverSlot(slot, uiMouseX, uiMouseY);
            drawSlotBox(graphics, slot.x, slot.y, hovered);
        }
        for (int i = 0; i < this.menu.slots.size(); i++) {
            Slot slot = this.menu.slots.get(i);
            if (i == CombatWalkerControllerMenu.RADAR_SLOT
                    || i == CombatWalkerControllerMenu.AUXILIARY_LOCK_SLOT) {
                continue;
            }
            if (!slot.isActive()) {
                continue;
            }
            renderSlot(graphics, slot);
            if (isOverSlot(slot, uiMouseX, uiMouseY)) {
                this.hoveredSlot = slot;
                renderSlotHighlight(graphics, slot.x, slot.y, 0);
            }
        }
    }

    private void renderEquipment(GuiGraphics graphics, int uiMouseX, int uiMouseY) {
        graphics.fill(PANEL_X, CONTENT_Y, PANEL_X + PANEL_W, CONTENT_Y + CONTENT_H, 0xF0161B23);
        border(graphics, PANEL_X, CONTENT_Y, PANEL_W, CONTENT_H, 0xFF3C4758);

        renderEquipmentRow(graphics, 26, 58, 234, CombatWalkerControllerMenu.RADAR_SLOT,
                "item.letitwalk_combat_walkers.radar_controller",
                LANG + "equipment.radar.desc", LANG + "equipment.radar.missing");
        renderEquipmentRow(graphics, 264, 58, 230, CombatWalkerControllerMenu.AUXILIARY_LOCK_SLOT,
                "item.letitwalk_combat_walkers.auxiliary_lock_controller",
                LANG + "equipment.auxiliary.desc", LANG + "equipment.auxiliary.missing");

        graphics.drawString(this.font,
                Component.translatable(LANG + "core.inventory"),
                CombatWalkerControllerMenu.PLAYER_SLOT_X, 130, 0xFFCFE0F3, false);

        for (int i = 0; i < this.menu.slots.size(); i++) {
            if (i == CombatWalkerControllerMenu.CORE_SLOT) {
                continue;
            }
            Slot slot = this.menu.slots.get(i);
            boolean hovered = isOverSlot(slot, uiMouseX, uiMouseY);
            drawSlotBox(graphics, slot.x, slot.y, hovered);
        }
        for (int i = 0; i < this.menu.slots.size(); i++) {
            if (i == CombatWalkerControllerMenu.CORE_SLOT) {
                continue;
            }
            Slot slot = this.menu.slots.get(i);
            if (!slot.isActive()) {
                continue;
            }
            renderSlot(graphics, slot);
            if (isOverSlot(slot, uiMouseX, uiMouseY)) {
                this.hoveredSlot = slot;
                renderSlotHighlight(graphics, slot.x, slot.y, 0);
            }
        }
    }

    private void renderEquipmentRow(GuiGraphics graphics, int left, int rowY, int width, int slotIndex,
                                    String nameKey, String descKey, String missingKey) {
        int right = left + width;
        int height = 72;
        graphics.fill(left, rowY, right, rowY + height, 0xFF1B222C);
        border(graphics, left, rowY, right - left, height, 0xFF2E3B4D);
        Slot slot = this.menu.slots.get(slotIndex);
        ItemStack installed = slot.getItem();
        Component state = Component.translatable(LANG + (installed.isEmpty()
                ? "equipment.empty" : "equipment.installed"));

        drawScaled(graphics, this.font, Component.translatable(nameKey),
                slot.x + 26, rowY + 8, 0.78F,
                installed.isEmpty() ? 0xFFAEB9C8 : 0xFFE8F1FF);
        float stateScale = 0.6F;
        float stateWidth = this.font.width(state) * stateScale;
        drawScaled(graphics, this.font, state,
                right - 8.0F - stateWidth, rowY + 11, stateScale,
                installed.isEmpty() ? 0xFF7A8694 : 0xFF7BE38B);
        drawScaled(graphics, this.font, Component.translatable(descKey),
                slot.x + 26, rowY + 24, 0.55F, 0xFFCFE0F3);
        drawScaled(graphics, this.font, Component.translatable(missingKey),
                slot.x + 26, rowY + 36, 0.55F, 0xFFE39A8E);
        drawScaled(graphics, this.font,
                Component.translatable(LANG + "equipment.load",
                        CombatWalkerCoreItem.fmt(WalkerEquipmentSlot.CPU_LOAD),
                        CombatWalkerCoreItem.fmt(WalkerEquipmentSlot.POWER_GRID_LOAD)),
                slot.x + 26, rowY + 49, 0.55F, 0xFFFFD166);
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

    private void renderTooltips(GuiGraphics graphics, int uiMouseX, int uiMouseY,
                                int screenMouseX, int screenMouseY) {
        if (this.page == Page.CORE) {
            if (this.hoveredSlot != null && this.hoveredSlot.hasItem()) {
                this.renderTooltip(graphics, screenMouseX, screenMouseY);
            }
            return;
        }
        if (this.page == Page.EQUIPMENT) {
            if (this.hoveredSlot != null && this.hoveredSlot.hasItem()) {
                this.renderTooltip(graphics, screenMouseX, screenMouseY);
                return;
            }
            int equipmentSlot = equipmentSlotAt(uiMouseX, uiMouseY);
            if (equipmentSlot >= 0) {
                boolean radar = equipmentSlot == CombatWalkerControllerMenu.RADAR_SLOT;
                String nameKey = radar
                        ? "item.letitwalk_combat_walkers.radar_controller"
                        : "item.letitwalk_combat_walkers.auxiliary_lock_controller";
                String descKey = LANG + (radar ? "equipment.radar.desc" : "equipment.auxiliary.desc");
                String missingKey = LANG + (radar ? "equipment.radar.missing" : "equipment.auxiliary.missing");
                List<Component> lines = new ArrayList<>();
                lines.add(Component.translatable(nameKey));
                lines.add(Component.translatable(descKey));
                lines.add(Component.translatable(missingKey));
                lines.add(Component.translatable(LANG + "equipment.load",
                        CombatWalkerCoreItem.fmt(WalkerEquipmentSlot.CPU_LOAD),
                        CombatWalkerCoreItem.fmt(WalkerEquipmentSlot.POWER_GRID_LOAD)));
                graphics.renderComponentTooltip(this.font, lines, screenMouseX, screenMouseY);
            }
            return;
        }
        if (this.page != Page.CONFIG) {
            return;
        }
        if (constructionToggleHit(uiMouseX, uiMouseY)) {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable(LANG + "controller.construction"));
            lines.add(Component.translatable("gui.letitwalk_combat_walkers.pose.toggle_hint"));
            graphics.renderComponentTooltip(this.font, lines, screenMouseX, screenMouseY);
            return;
        }
        if (poseToggleHit(uiMouseX, uiMouseY)) {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("gui.letitwalk_combat_walkers.pose.gait_optimization"));
            lines.add(Component.translatable("gui.letitwalk_combat_walkers.pose.toggle_hint"));
            graphics.renderComponentTooltip(this.font, lines, screenMouseX, screenMouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        float scale = uiScale();
        double uiMouseX = logicalX(mouseX, scale);
        double uiMouseY = logicalY(mouseY, scale);
        if (button == 0) {
            int tab = tabAt(uiMouseX, uiMouseY);
            if (tab >= 0) {
                if (this.menu.getCarried().isEmpty()) {
                    setPage(Page.values()[tab]);
                }
                return true;
            }
            if (doneHit(uiMouseX, uiMouseY)) {
                this.onClose();
                return true;
            }
            if (this.page == Page.CONFIG) {
                if (constructionToggleHit(uiMouseX, uiMouseY)) {
                    setConstructionMode(!this.constructionMode);
                    return true;
                }
                if (poseToggleHit(uiMouseX, uiMouseY)) {
                    setGaitOptimization(!this.gaitOptimization);
                    return true;
                }
            }
        }
        if (this.page == Page.CORE || this.page == Page.EQUIPMENT) {
            // Both pages share the same menu slots; swallow clicks that do
            // not land on a slot actually drawn on the current page so hidden
            // core/equipment slots can never be interacted with blindly.
            if (!isDisplayedSlotAt((int) Math.floor(uiMouseX), (int) Math.floor(uiMouseY))) {
                return true;
            }
            return super.mouseClicked(uiMouseX, uiMouseY, button);
        }
        // Pages without slots swallow mouse clicks so hidden slots can never be hit.
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        float scale = uiScale();
        double uiMouseX = logicalX(mouseX, scale);
        double uiMouseY = logicalY(mouseY, scale);
        return super.mouseReleased(uiMouseX, uiMouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        float scale = uiScale();
        double uiMouseX = logicalX(mouseX, scale);
        double uiMouseY = logicalY(mouseY, scale);
        if (this.page == Page.CORE || this.page == Page.EQUIPMENT) {
            return super.mouseDragged(uiMouseX, uiMouseY, button, dragX, dragY);
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        float scale = uiScale();
        if (this.page == Page.CORE || this.page == Page.EQUIPMENT) {
            return super.mouseScrolled(logicalX(mouseX, scale), logicalY(mouseY, scale), scrollX, scrollY);
        }
        return false;
    }

    private void setPage(Page next) {
        if (this.page == next) {
            return;
        }
        this.page = next;
        this.hoveredSlot = null;
        this.clearDraggingState();
    }

    private void setConstructionMode(boolean value) {
        if (this.constructionMode == value) {
            return;
        }
        this.constructionMode = value;
        sendConfig();
    }

    private void setGaitOptimization(boolean value) {
        if (this.gaitOptimization == value) {
            return;
        }
        this.gaitOptimization = value;
        sendConfig();
    }

    private void sendConfig() {
        PacketDistributor.sendToServer(new CombatWalkerControllerConfigPayload(
                this.menu.controllerPos(), this.constructionMode, this.gaitOptimization));
    }

    private static int tabX(int index) {
        return PANEL_X + index * (TAB_W + TAB_GAP);
    }

    private static String tabKey(int index) {
        return switch (index) {
            case 0 -> LANG + "tab.attributes";
            case 1 -> LANG + "tab.config";
            case 2 -> LANG + "tab.core";
            default -> LANG + "tab.equipment";
        };
    }

    private static boolean hitTab(int index, double mouseX, double mouseY) {
        int x = tabX(index);
        return mouseX >= x && mouseX < x + TAB_W && mouseY >= TAB_Y && mouseY < TAB_Y + TAB_H;
    }

    private static int tabAt(double mouseX, double mouseY) {
        for (int i = 0; i < Page.values().length; i++) {
            if (hitTab(i, mouseX, mouseY)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isOverSlot(Slot slot, int mouseX, int mouseY) {
        return mouseX >= slot.x - 1 && mouseX < slot.x + 17
                && mouseY >= slot.y - 1 && mouseY < slot.y + 17;
    }

    private boolean isDisplayedSlotAt(int mouseX, int mouseY) {
        for (int i = 0; i < this.menu.slots.size(); i++) {
            if (!isSlotShownOnCurrentPage(i)) {
                continue;
            }
            Slot slot = this.menu.slots.get(i);
            if (isOverSlot(slot, mouseX, mouseY)) {
                return true;
            }
        }
        return false;
    }

    private boolean isSlotShownOnCurrentPage(int slotIndex) {
        if (this.page == Page.CORE) {
            return slotIndex != CombatWalkerControllerMenu.RADAR_SLOT
                    && slotIndex != CombatWalkerControllerMenu.AUXILIARY_LOCK_SLOT;
        }
        if (this.page == Page.EQUIPMENT) {
            return slotIndex != CombatWalkerControllerMenu.CORE_SLOT;
        }
        return false;
    }

    private static int equipmentSlotAt(int mouseX, int mouseY) {
        if (hitSlot(mouseX, mouseY, CombatWalkerControllerMenu.RADAR_SLOT_X,
                CombatWalkerControllerMenu.RADAR_SLOT_Y)) {
            return CombatWalkerControllerMenu.RADAR_SLOT;
        }
        if (hitSlot(mouseX, mouseY, CombatWalkerControllerMenu.AUXILIARY_LOCK_SLOT_X,
                CombatWalkerControllerMenu.AUXILIARY_LOCK_SLOT_Y)) {
            return CombatWalkerControllerMenu.AUXILIARY_LOCK_SLOT;
        }
        return -1;
    }

    private static boolean hitSlot(int mouseX, int mouseY, int slotX, int slotY) {
        return mouseX >= slotX - 1 && mouseX < slotX + 17
                && mouseY >= slotY - 1 && mouseY < slotY + 17;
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

    private static void drawSlotBox(GuiGraphics graphics, int x, int y, boolean hovered) {
        int border = hovered ? 0xFF7FB8FF : 0xFF3C4758;
        graphics.fill(x - 1, y - 1, x + 17, y + 17, border);
        graphics.fill(x, y, x + 16, y + 16, 0xFF0B0F14);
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
