package com.combatwalkers.client;

import com.combatwalkers.content.CombatWalkerWeaponProxyMenu;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * Weapon Proxy GUI.
 *
 * Left panel: two fixed hand rows (mech left / mech right), each with a
 * weapon slot and an ammo mark slot; below them the mounted weapon list with
 * one ammo mark slot per mounted weapon. Right side: player inventory.
 */
public class CombatWalkerWeaponProxyScreen extends AbstractContainerScreen<CombatWalkerWeaponProxyMenu> {
    public static final int GUI_W = 456;
    public static final int GUI_H = 356;
    private static final int LEFT_PANEL_X = 8;
    private static final int LEFT_PANEL_Y = 22;
    private static final int LEFT_PANEL_W = 268;
    private static final int LEFT_PANEL_H = 326;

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

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;
        graphics.fill(x, y, x + GUI_W, y + GUI_H, 0xE612161C);
        border(graphics, x, y, GUI_W, GUI_H, 0xFF3C4758);
        graphics.fill(x + LEFT_PANEL_X, y + LEFT_PANEL_Y,
                x + LEFT_PANEL_X + LEFT_PANEL_W, y + LEFT_PANEL_Y + LEFT_PANEL_H, 0xF0161B23);
        border(graphics, x + LEFT_PANEL_X, y + LEFT_PANEL_Y, LEFT_PANEL_W, LEFT_PANEL_H, 0xFF3C4758);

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

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(this.font,
                Component.translatable("gui.letitwalk_combat_walkers.title.weapon_proxy"),
                12, 8, 0xFFE8F1FF, false);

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

        graphics.drawString(this.font,
                Component.translatable("gui.letitwalk_combat_walkers.weapon_proxy.inventory"),
                CombatWalkerWeaponProxyMenu.PLAYER_SLOT_X,
                CombatWalkerWeaponProxyMenu.PLAYER_MAIN_Y - 11, 0xFFCFE0F3, false);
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
}
