package com.combatwalkers.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * Renders the combat walker pilot HUD while seated on a Control Chair linked to
 * a combat walker. Replaces the hotbar and experience bar with two horizontal
 * bars (upper blue shield, lower red armor), flanked by a vertical yellow
 * capacitance bar on the left and a vertical orange heat bar on the right.
 * Vanilla player health, hunger and armor layers stay visible; let_it_walk's
 * gear / charge bar is rendered separately above the armor row.
 *
 * Also draws jet-assist toggle indicators on the left edge and a fighter-style
 * instrument cluster in the screen center (altitude, foot clearance, attitude).
 */
public final class CombatWalkerPilotHud {
    private static boolean active;
    private static double armor;
    private static double maxArmor = 1.0D;
    private static double shield;
    private static double maxShield = 1.0D;
    private static double capacitance;
    private static double maxCapacitance = 1.0D;
    private static double heat;
    private static double maxHeat = 1.0D;

    private static float altitudeY;
    private static float footClearance = -1.0F;
    private static float tiltDeg;
    private static float pitchDeg;
    private static float rollDeg;

    private static final int VERTICAL_BAR_LENGTH_SCALE = 18; // 1.8x in tenths
    private static final int TOGGLE_PANEL_W = 96;
    private static final int TOGGLE_PANEL_H = 14;
    private static final int TELEMETRY_PANEL_W = 174;
    private static final int TELEMETRY_PANEL_H = 60;

    private CombatWalkerPilotHud() {
    }

    public static void apply(boolean active, double armor, double maxArmor,
                             double shield, double maxShield,
                             double capacitance, double maxCapacitance,
                             double heat, double maxHeat) {
        CombatWalkerPilotHud.active = active;
        if (!active) {
            return;
        }
        CombatWalkerPilotHud.armor = armor;
        CombatWalkerPilotHud.maxArmor = maxArmor;
        CombatWalkerPilotHud.shield = shield;
        CombatWalkerPilotHud.maxShield = maxShield;
        CombatWalkerPilotHud.capacitance = capacitance;
        CombatWalkerPilotHud.maxCapacitance = maxCapacitance;
        CombatWalkerPilotHud.heat = heat;
        CombatWalkerPilotHud.maxHeat = maxHeat;
    }

    public static void applyTelemetry(float altitudeY, float footClearance,
                                      float tiltDeg, float pitchDeg, float rollDeg) {
        if (!active) {
            return;
        }
        CombatWalkerPilotHud.altitudeY = altitudeY;
        CombatWalkerPilotHud.footClearance = footClearance;
        CombatWalkerPilotHud.tiltDeg = tiltDeg;
        CombatWalkerPilotHud.pitchDeg = pitchDeg;
        CombatWalkerPilotHud.rollDeg = rollDeg;
    }

    public static void clear() {
        active = false;
        footClearance = -1.0F;
    }

    public static boolean isActive() {
        return active;
    }

    public static void render(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (!active || mc.options.hideGui) {
            return;
        }
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        Font font = mc.font;

        int x = width / 2 - 91;
        int barW = 182;
        // Two 14px bars plus a 2px gap occupy the 30px between the vanilla
        // health row and the screen bottom.
        int barH = 14;
        int shieldY = height - 30;
        int armorY = height - 14;

        int verticalW = 12; // 6px originally; +100% thickness
        int barBottom = armorY + barH;
        int baseVerticalH = barBottom - shieldY;
        int verticalH = Math.round(baseVerticalH * VERTICAL_BAR_LENGTH_SCALE / 10.0F);
        int verticalY = barBottom - verticalH;
        int capacityX = x - 4 - verticalW;
        int heatX = x + barW + 4;
        drawVerticalBar(graphics, capacityX, verticalY, verticalW, verticalH, capacitance, maxCapacitance, 0xFFFFD54F);
        drawVerticalBar(graphics, heatX, verticalY, verticalW, verticalH, heat, maxHeat, 0xFFFF8C1A);

        drawHorizontalBar(graphics, font, x, shieldY, barW, barH, shield, maxShield,
                "hud.letitwalk_combat_walkers.shield", 0xFF3A8DFF);
        drawHorizontalBar(graphics, font, x, armorY, barW, barH, armor, maxArmor,
                "hud.letitwalk_combat_walkers.armor", 0xFFE53935);

        renderJetAssistIndicators(graphics, font, height);
        renderCenterInstrumentHud(graphics, font, width, height);
    }

    private static void renderJetAssistIndicators(GuiGraphics graphics, Font font, int height) {
        int x = 6;
        int y = height / 2 - TOGGLE_PANEL_H - 3;
        renderToggleIndicator(graphics, font, x, y,
                "hud.letitwalk_combat_walkers.jet_boost",
                ChairPilotControl.isJetAssistBoostEnabled(), 0xFF5CD6FF);
        renderToggleIndicator(graphics, font, x, y + TOGGLE_PANEL_H + 3,
                "hud.letitwalk_combat_walkers.jet_steer",
                ChairPilotControl.isJetAssistSteerEnabled(), 0xFF7DFFA0);
    }

    private static void renderToggleIndicator(GuiGraphics graphics, Font font, int x, int y,
                                              String labelKey, boolean on, int onColor) {
        int textColor = on ? onColor : 0xFF7E8A97;
        graphics.fill(x, y, x + TOGGLE_PANEL_W, y + TOGGLE_PANEL_H, 0x9910161F);
        graphics.fill(x, y, x + 2, y + TOGGLE_PANEL_H, on ? onColor : 0xFF4B5563);
        String label = Component.translatable(labelKey).getString();
        String state = Component.translatable(on
                ? "hud.letitwalk_combat_walkers.on"
                : "hud.letitwalk_combat_walkers.off").getString();
        graphics.drawString(font, label, x + 7, y + 3, on ? 0xFFE8F4FF : 0xFF9AA5B1, true);
        graphics.drawString(font, state, x + TOGGLE_PANEL_W - 4 - font.width(state), y + 3, textColor, true);
    }

    private static void renderCenterInstrumentHud(GuiGraphics graphics, Font font, int width, int height) {
        int cx = width / 2;
        int cy = height / 2;
        int left = cx - TELEMETRY_PANEL_W / 2;
        int top = cy - TELEMETRY_PANEL_H / 2;
        graphics.fill(left, top, left + TELEMETRY_PANEL_W, top + TELEMETRY_PANEL_H, 0x9910161F);
        int border = 0xCC5A8FB8;
        graphics.fill(left, top, left + TELEMETRY_PANEL_W, top + 1, border);
        graphics.fill(left, top + TELEMETRY_PANEL_H - 1, left + TELEMETRY_PANEL_W, top + TELEMETRY_PANEL_H, border);
        graphics.fill(left, top, left + 1, top + TELEMETRY_PANEL_H, border);
        graphics.fill(left + TELEMETRY_PANEL_W - 1, top, left + TELEMETRY_PANEL_W, top + TELEMETRY_PANEL_H, border);

        int textX = left + 8;
        drawTelemetryLine(graphics, font, textX, top + 11,
                "hud.letitwalk_combat_walkers.altitude", fmt(altitudeY) + "m", 0xFF7FE7FF);
        drawTelemetryLine(graphics, font, textX, top + 25,
                "hud.letitwalk_combat_walkers.foot_clearance",
                footClearance >= 0.0F ? fmt(footClearance) + "m" : "--", 0xFF8CFF9E);
        int tiltColor = tiltDeg > 20.0F ? 0xFFFF8A65 : 0xFFFFD54F;
        drawTelemetryLine(graphics, font, textX, top + 39,
                "hud.letitwalk_combat_walkers.tilt", fmt(tiltDeg) + "°", tiltColor);

        int indicatorCx = left + TELEMETRY_PANEL_W - 36;
        int indicatorCy = cy;
        drawAttitudeIndicator(graphics, indicatorCx, indicatorCy, 22, pitchDeg, rollDeg);
    }

    private static void drawTelemetryLine(GuiGraphics graphics, Font font, int x, int y,
                                          String labelKey, String value, int valueColor) {
        String label = Component.translatable(labelKey).getString();
        graphics.drawString(font, label, x, y, 0xFFB8C4D0, true);
        graphics.drawString(font, value, x + 44, y, valueColor, true);
    }

    private static void drawAttitudeIndicator(GuiGraphics graphics, int cx, int cy, int radius,
                                              float pitchDeg, float rollDeg) {
        int ringColor = 0xCC88D8FF;
        for (int dy = -radius; dy <= radius; dy++) {
            int dx = (int) Math.round(Math.sqrt(Math.max(0.0D, (double) radius * radius - (double) dy * dy)));
            int py = cy + dy;
            graphics.fill(cx - dx, py, cx - dx + 2, py + 1, ringColor);
            graphics.fill(cx + dx - 1, py, cx + dx + 1, py + 1, ringColor);
        }

        double rollRad = Math.toRadians(rollDeg);
        double pitchOffset = clamp(pitchDeg * 0.4D, -radius * 0.7D, radius * 0.7D);
        double dirX = Math.cos(rollRad);
        double dirY = Math.sin(rollRad);
        double lineRadius = radius - 2.0D;
        double b = pitchOffset * dirY;
        double c = pitchOffset * pitchOffset - lineRadius * lineRadius;
        double discriminant = b * b - c;
        if (discriminant >= 0.0D) {
            double root = Math.sqrt(discriminant);
            double t0 = -b - root;
            double t1 = -b + root;
            drawLine(graphics,
                    cx + t0 * dirX, cy + pitchOffset + t0 * dirY,
                    cx + t1 * dirX, cy + pitchOffset + t1 * dirY,
                    0xFF7FE7FF);
        }

        // Fixed aircraft reference symbol.
        graphics.fill(cx - radius + 4, cy, cx - 5, cy + 1, 0xFFE8F4FF);
        graphics.fill(cx + 5, cy, cx + radius - 4, cy + 1, 0xFFE8F4FF);
        graphics.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFFFFD54F);
        graphics.fill(cx, cy + 4, cx + 1, cy + 8, 0xFFFFD54F);
    }

    private static void drawLine(GuiGraphics graphics,
                                 double x0, double y0, double x1, double y1, int color) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        int steps = (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)));
        if (steps <= 0) {
            int x = (int) Math.round(x0);
            int y = (int) Math.round(y0);
            graphics.fill(x, y, x + 1, y + 1, color);
            return;
        }
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / (double) steps;
            int x = (int) Math.round(x0 + dx * t);
            int y = (int) Math.round(y0 + dy * t);
            graphics.fill(x, y, x + 1, y + 1, color);
        }
    }

    private static void drawHorizontalBar(GuiGraphics graphics, Font font, int x, int y, int w, int h,
                                          double value, double max, String labelKey, int fillColor) {
        graphics.fill(x, y, x + w, y + h, 0xFF0F141B);
        graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF252C36);
        int innerW = w - 2;
        int filled = (int) Math.round(innerW * ratio(value, max));
        if (filled > 0) {
            graphics.fill(x + 1, y + 1, x + 1 + filled, y + h - 1, fillColor);
        }
        String text = Component.translatable(labelKey).getString()
                + " " + fmt(value) + "/" + fmt(max);
        int textX = x + (w - font.width(text)) / 2;
        graphics.drawString(font, text, textX, y + (h - 8) / 2, 0xFFFFFFFF, true);
    }

    private static void drawVerticalBar(GuiGraphics graphics, int x, int y, int w, int h,
                                        double value, double max, int fillColor) {
        graphics.fill(x, y, x + w, y + h, 0xFF0F141B);
        graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF252C36);
        int innerH = h - 2;
        int filled = (int) Math.round(innerH * ratio(value, max));
        if (filled > 0) {
            graphics.fill(x + 1, y + h - 1 - filled, x + w - 1, y + h - 1, fillColor);
        }
    }

    private static double ratio(double value, double max) {
        if (!Double.isFinite(value) || !Double.isFinite(max) || max <= 0.0D) {
            return 0.0D;
        }
        return Math.max(0.0D, Math.min(1.0D, value / max));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
