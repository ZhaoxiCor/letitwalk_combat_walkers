package com.combatwalkers.client;

import com.combatwalkers.content.CombatWalkerGear;
import com.combatwalkers.firecontrol.track.AssistAimTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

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
    private static boolean flying;
    private static boolean fireControlUnlocked;
    private static boolean aimAssistEnabled;
    private static boolean hasAssistTarget;
    private static double assistMinX;
    private static double assistMinY;
    private static double assistMinZ;
    private static double assistMaxX;
    private static double assistMaxY;
    private static double assistMaxZ;
    @Nullable
    private static Matrix4f worldProjection;
    @Nullable
    private static Matrix4f worldModelView;
    private static double assistCameraX;
    private static double assistCameraY;
    private static double assistCameraZ;
    private static double armor;
    private static double maxArmor = 1.0D;
    private static double shield;
    private static double maxShield = 1.0D;
    private static double capacitance;
    private static double maxCapacitance = 1.0D;
    private static double heat;
    private static double maxHeat = 1.0D;
    private static int maxSpeedGear = CombatWalkerGear.DEFAULT_MAX_SPEED_GEAR;

    private static float altitudeY;
    private static float footClearance = -1.0F;
    private static float tiltDeg;
    private static float pitchDeg;
    private static float rollDeg;
    private static float horizontalSpeed;

    private static String leftWeaponId = "";
    private static int leftAmmo;
    private static int leftMaxAmmo;
    private static int leftReloadTicks;
    private static String rightWeaponId = "";
    private static int rightAmmo;
    private static int rightMaxAmmo;
    private static int rightReloadTicks;
    private static final int HAND_PANEL_W = 124;
    private static final int HAND_PANEL_H = 34;
    private static final int HAND_PANEL_GAP = 4;

    private static final int VERTICAL_BAR_LENGTH_SCALE = 18; // 1.8x in tenths
    private static final int TOGGLE_PANEL_W = 96;
    private static final int TOGGLE_PANEL_H = 14;
    private static final int HORIZON_LINE_W = 192;
    private static final int HORIZON_CENTER_GAP = 12;
    private static final int TELEMETRY_SIDE_GAP = 8;
    private static final int HORIZON_LINE_COLOR = 0x88B7F0C4;
    private static final int TELEMETRY_COLOR = 0xCCB7F0C4;
    private static final double HORIZON_MAX_PITCH_OFFSET = 12.0D;
    private static final int ASSIST_RING_UNLOCKED_COLOR = 0xB37DFFA0;
    private static final int ASSIST_RING_UNLOCKED_GLOW = 0x337DFFA0;
    private static final int ASSIST_RING_LOCKED_COLOR = 0xE65CD6FF;
    private static final int ASSIST_RING_LOCKED_GLOW = 0x4D5CD6FF;
    private static final int ASSIST_TARGET_FRAME_COLOR = 0x80FFC857;

    private CombatWalkerPilotHud() {
    }

    public static void apply(boolean active, double armor, double maxArmor,
                             double shield, double maxShield,
                             double capacitance, double maxCapacitance,
                             double heat, double maxHeat, int maxSpeedGear) {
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
        CombatWalkerPilotHud.maxSpeedGear = CombatWalkerGear.sanitizeMaxSpeedGear(maxSpeedGear);
    }

    /**
     * Highest displayed speed gear allowed by the active combat walker's core.
     */
    public static int maxSpeedGear() {
        return maxSpeedGear;
    }

    public static void applyTelemetry(float altitudeY, float footClearance,
                                      float tiltDeg, float pitchDeg, float rollDeg,
                                      float horizontalSpeed) {
        if (!active) {
            return;
        }
        CombatWalkerPilotHud.altitudeY = altitudeY;
        CombatWalkerPilotHud.footClearance = footClearance;
        CombatWalkerPilotHud.tiltDeg = tiltDeg;
        CombatWalkerPilotHud.pitchDeg = pitchDeg;
        CombatWalkerPilotHud.rollDeg = rollDeg;
        CombatWalkerPilotHud.horizontalSpeed = horizontalSpeed;
    }

    public static void applyFlying(boolean flying) {
        CombatWalkerPilotHud.flying = flying;
    }

    public static void applyFireControlUnlocked(boolean unlocked) {
        fireControlUnlocked = unlocked;
    }

    public static void applyAssistEnabled(boolean enabled) {
        aimAssistEnabled = enabled;
        if (!enabled) {
            hasAssistTarget = false;
        }
    }

    public static void applyAssistAim(boolean enabled, boolean hasTarget,
                                      double minX, double minY, double minZ,
                                      double maxX, double maxY, double maxZ) {
        aimAssistEnabled = enabled;
        hasAssistTarget = enabled && hasTarget;
        if (!hasAssistTarget) {
            return;
        }
        assistMinX = minX;
        assistMinY = minY;
        assistMinZ = minZ;
        assistMaxX = maxX;
        assistMaxY = maxY;
        assistMaxZ = maxZ;
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        worldProjection = new Matrix4f(event.getProjectionMatrix());
        worldModelView = new Matrix4f(event.getModelViewMatrix());
        var camera = event.getCamera().getPosition();
        assistCameraX = camera.x;
        assistCameraY = camera.y;
        assistCameraZ = camera.z;
    }

    public static void applyHandWeapons(String leftId, int leftAmmo, int leftMaxAmmo, int leftReloadTicks,
                                        String rightId, int rightAmmo, int rightMaxAmmo, int rightReloadTicks) {
        CombatWalkerPilotHud.leftWeaponId = leftId == null ? "" : leftId;
        CombatWalkerPilotHud.leftAmmo = leftAmmo;
        CombatWalkerPilotHud.leftMaxAmmo = leftMaxAmmo;
        CombatWalkerPilotHud.leftReloadTicks = leftReloadTicks;
        CombatWalkerPilotHud.rightWeaponId = rightId == null ? "" : rightId;
        CombatWalkerPilotHud.rightAmmo = rightAmmo;
        CombatWalkerPilotHud.rightMaxAmmo = rightMaxAmmo;
        CombatWalkerPilotHud.rightReloadTicks = rightReloadTicks;
    }

    public static void clear() {
        active = false;
        flying = false;
        fireControlUnlocked = false;
        aimAssistEnabled = false;
        hasAssistTarget = false;
        maxSpeedGear = CombatWalkerGear.DEFAULT_MAX_SPEED_GEAR;
        footClearance = -1.0F;
        leftWeaponId = "";
        leftAmmo = 0;
        leftMaxAmmo = 0;
        leftReloadTicks = 0;
        rightWeaponId = "";
        rightAmmo = 0;
        rightMaxAmmo = 0;
        rightReloadTicks = 0;
    }

    public static boolean isActive() {
        return active;
    }

    public static boolean isFlying() {
        return active && flying;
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
        renderHandWeaponIndicators(graphics, font, width, height);
        renderAimAssistOverlay(graphics, mc, width, height);
    }

    private static void renderHandWeaponIndicators(GuiGraphics graphics, Font font, int width, int height) {
        int y = height - 30 - HAND_PANEL_GAP - HAND_PANEL_H;
        int leftX = 6;
        int rightX = width - 6 - HAND_PANEL_W;
        renderHandWeaponPanel(graphics, font, leftX, y,
                "hud.letitwalk_combat_walkers.hand_left",
                leftWeaponId, leftAmmo, leftMaxAmmo, leftReloadTicks);
        renderHandWeaponPanel(graphics, font, rightX, y,
                "hud.letitwalk_combat_walkers.hand_right",
                rightWeaponId, rightAmmo, rightMaxAmmo, rightReloadTicks);
    }

    private static void renderHandWeaponPanel(GuiGraphics graphics, Font font, int x, int y,
                                              String handLabelKey, String weaponId,
                                              int ammo, int maxAmmo, int reloadTicks) {
        graphics.fill(x, y, x + HAND_PANEL_W, y + HAND_PANEL_H, 0xA610151C);
        int border = 0xCC6B7C93;
        graphics.fill(x, y, x + HAND_PANEL_W, y + 1, border);
        graphics.fill(x, y + HAND_PANEL_H - 1, x + HAND_PANEL_W, y + HAND_PANEL_H, border);
        graphics.fill(x, y, x + 1, y + HAND_PANEL_H, border);
        graphics.fill(x + HAND_PANEL_W - 1, y, x + HAND_PANEL_W, y + HAND_PANEL_H, border);

        String handLabel = Component.translatable(handLabelKey).getString();
        Item item = resolveWeaponItem(weaponId);
        if (item == null) {
            graphics.drawString(font, handLabel, x + 6, y + 4, 0xFF9AA5B1, true);
            graphics.drawString(font, Component.translatable("hud.letitwalk_combat_walkers.weapon_empty")
                    .getString(), x + 6, y + 18, 0xFF7A8694, true);
            return;
        }
        ItemStack stack = new ItemStack(item);
        graphics.renderItem(stack, x + 4, y + 9);
        String weaponName = stack.getHoverName().getString();
        String line1 = handLabel + " " + weaponName;
        line1 = font.plainSubstrByWidth(line1, HAND_PANEL_W - 26);
        graphics.drawString(font, line1, x + 24, y + 4, 0xFFE4EDF8, true);

        String state;
        int color;
        if (reloadTicks > 0) {
            state = Component.translatable("hud.letitwalk_combat_walkers.reloading").getString()
                    + " " + reloadTicks + "t";
            color = 0xFFFFC857;
        } else {
            state = ammo + "/" + maxAmmo;
            color = ammo > 0 ? 0xFFB7F0C4 : 0xFFFF8A8A;
        }
        graphics.drawString(font, state, x + 24, y + 17, color, true);

        int barX = x + 4;
        int barY = y + HAND_PANEL_H - 5;
        int barW = HAND_PANEL_W - 8;
        graphics.fill(barX, barY, barX + barW, barY + 2, 0x6625323A);
        double ratio = reloadTicks > 0
                ? 1.0D - Math.min(1.0D, reloadTicks / 30.0D)
                : (maxAmmo > 0 ? (double) ammo / (double) maxAmmo : 0.0D);
        int fillW = (int) Math.round(barW * Math.max(0.0D, Math.min(1.0D, ratio)));
        if (fillW > 0) {
            graphics.fill(barX, barY, barX + fillW, barY + 2,
                    reloadTicks > 0 ? 0xFFFFC857 : 0xFF5CD6FF);
        }
    }

    private static Item resolveWeaponItem(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) {
            return null;
        }
        return BuiltInRegistries.ITEM.getOptional(location).orElse(null);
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
        renderToggleIndicator(graphics, font, x, y + (TOGGLE_PANEL_H + 3) * 2,
                "hud.letitwalk_combat_walkers.fire_control",
                fireControlUnlocked, 0xFFFFC857);
        renderAimModeIndicator(graphics, font, x, y + (TOGGLE_PANEL_H + 3) * 3);
    }

    private static void renderAimModeIndicator(GuiGraphics graphics, Font font, int x, int y) {
        graphics.fill(x, y, x + TOGGLE_PANEL_W, y + TOGGLE_PANEL_H, 0x407AD9A0);
        int border = aimAssistEnabled ? 0xDD5CD6FF : 0xCC9BE8B5;
        graphics.fill(x, y, x + TOGGLE_PANEL_W, y + 1, border);
        graphics.fill(x, y + TOGGLE_PANEL_H - 1, x + TOGGLE_PANEL_W, y + TOGGLE_PANEL_H, border);
        graphics.fill(x, y, x + 1, y + TOGGLE_PANEL_H, border);
        graphics.fill(x + TOGGLE_PANEL_W - 1, y, x + TOGGLE_PANEL_W, y + TOGGLE_PANEL_H, border);
        String label = Component.translatable("hud.letitwalk_combat_walkers.aim_assist").getString();
        String state = Component.translatable(aimAssistEnabled
                ? "hud.letitwalk_combat_walkers.aim_assist.assist"
                : "hud.letitwalk_combat_walkers.aim_assist.direct").getString();
        graphics.drawString(font, label, x + 7, y + 3,
                aimAssistEnabled ? 0xFFE8FFF0 : 0xFFB4C7BA, true);
        graphics.drawString(font, state, x + TOGGLE_PANEL_W - 4 - font.width(state), y + 3,
                aimAssistEnabled ? 0xFF5CD6FF : 0xFF9AA5B1, true);
    }

    private static void renderAimAssistOverlay(GuiGraphics graphics, Minecraft mc,
                                               int width, int height) {
        if (!aimAssistEnabled) {
            return;
        }
        Matrix4f projection = worldProjection != null
                ? worldProjection
                : mc.gameRenderer.getProjectionMatrix(mc.options.fov().get().doubleValue());
        renderAssistCaptureCircle(graphics, width, height, projection);
        if (hasAssistTarget && worldModelView != null && worldProjection != null) {
            renderAssistTargetBox(graphics, width, height);
        }
    }

    private static void renderAssistCaptureCircle(GuiGraphics graphics, int width, int height,
                                                  Matrix4f projection) {
        int cx = width / 2;
        int cy = height / 2;
        double radius = Math.tan(AssistAimTracker.CAPTURE_ANGLE_RADIANS)
                * projection.m11() * (height / 2.0D);
        if (!(radius > 1.0D) || !Double.isFinite(radius)) {
            radius = 1.0D;
        }
        double clampedRadius = Math.min(radius, Math.max(width, height));
        int color = hasAssistTarget ? ASSIST_RING_LOCKED_COLOR : ASSIST_RING_UNLOCKED_COLOR;
        int glow = hasAssistTarget ? ASSIST_RING_LOCKED_GLOW : ASSIST_RING_UNLOCKED_GLOW;
        drawCircle(graphics, cx, cy, clampedRadius + 1.0D, glow);
        drawCircle(graphics, cx, cy, clampedRadius, color);
    }

    private static void drawCircle(GuiGraphics graphics, int cx, int cy, double radius, int color) {
        int segments = Math.max(32, Math.min(144, (int) Math.ceil(radius * 1.5D)));
        double previousX = cx + radius;
        double previousY = cy;
        for (int i = 1; i <= segments; i++) {
            double angle = Math.PI * 2.0D * i / segments;
            double x = cx + Math.cos(angle) * radius;
            double y = cy + Math.sin(angle) * radius;
            drawLine(graphics, previousX, previousY, x, y, color);
            previousX = x;
            previousY = y;
        }
    }

    private static void renderAssistTargetBox(GuiGraphics graphics, int width, int height) {
        double[][] corners = {
                {assistMinX, assistMinY, assistMinZ},
                {assistMaxX, assistMinY, assistMinZ},
                {assistMaxX, assistMaxY, assistMinZ},
                {assistMinX, assistMaxY, assistMinZ},
                {assistMinX, assistMinY, assistMaxZ},
                {assistMaxX, assistMinY, assistMaxZ},
                {assistMaxX, assistMaxY, assistMaxZ},
                {assistMinX, assistMaxY, assistMaxZ}
        };
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            double[] point = projectToGui(corners[i][0], corners[i][1], corners[i][2], width, height);
            if (point == null) {
                return;
            }
            minX = Math.min(minX, point[0]);
            minY = Math.min(minY, point[1]);
            maxX = Math.max(maxX, point[0]);
            maxY = Math.max(maxY, point[1]);
        }
        double clampedMinX = clamp(minX, 0.0D, width);
        double clampedMinY = clamp(minY, 0.0D, height);
        double clampedMaxX = clamp(maxX, 0.0D, width);
        double clampedMaxY = clamp(maxY, 0.0D, height);
        if (!(clampedMaxX > clampedMinX) || !(clampedMaxY > clampedMinY)) {
            return;
        }
        int left = (int) Math.floor(clampedMinX);
        int top = (int) Math.floor(clampedMinY);
        int right = Math.max(left + 1, (int) Math.ceil(clampedMaxX));
        int bottom = Math.max(top + 1, (int) Math.ceil(clampedMaxY));
        right = Math.min(right, width);
        bottom = Math.min(bottom, height);
        int color = ASSIST_TARGET_FRAME_COLOR;
        graphics.fill(left, top, right, top + 1, color);
        graphics.fill(left, bottom - 1, right, bottom, color);
        if (bottom - top > 2) {
            graphics.fill(left, top + 1, left + 1, bottom - 1, color);
            graphics.fill(right - 1, top + 1, right, bottom - 1, color);
        }
    }

    @Nullable
    private static double[] projectToGui(double x, double y, double z, int width, int height) {
        if (worldModelView == null || worldProjection == null) {
            return null;
        }
        Vector4f view = new Vector4f(
                (float) (x - assistCameraX),
                (float) (y - assistCameraY),
                (float) (z - assistCameraZ), 1.0F);
        worldModelView.transform(view);
        if (view.z >= -0.05F || !Float.isFinite(view.x) || !Float.isFinite(view.y)) {
            return null;
        }
        Vector4f clip = worldProjection.transform(new Vector4f(view));
        if (!Float.isFinite(clip.w) || clip.w <= 1.0E-4F) {
            return null;
        }
        double ndcX = clip.x / clip.w;
        double ndcY = clip.y / clip.w;
        if (!Double.isFinite(ndcX) || !Double.isFinite(ndcY)
                || Math.abs(ndcX) > 1.0E6D || Math.abs(ndcY) > 1.0E6D) {
            return null;
        }
        return new double[]{
                (ndcX * 0.5D + 0.5D) * width,
                (-ndcY * 0.5D + 0.5D) * height
        };
    }

    private static void renderToggleIndicator(GuiGraphics graphics, Font font, int x, int y,
                                              String labelKey, boolean on, int onColor) {
        graphics.fill(x, y, x + TOGGLE_PANEL_W, y + TOGGLE_PANEL_H, 0x407AD9A0);
        int border = 0xCC9BE8B5;
        graphics.fill(x, y, x + TOGGLE_PANEL_W, y + 1, border);
        graphics.fill(x, y + TOGGLE_PANEL_H - 1, x + TOGGLE_PANEL_W, y + TOGGLE_PANEL_H, border);
        graphics.fill(x, y, x + 1, y + TOGGLE_PANEL_H, border);
        graphics.fill(x + TOGGLE_PANEL_W - 1, y, x + TOGGLE_PANEL_W, y + TOGGLE_PANEL_H, border);

        String label = Component.translatable(labelKey).getString();
        String state = Component.translatable(on
                ? "hud.letitwalk_combat_walkers.on"
                : "hud.letitwalk_combat_walkers.off").getString();
        graphics.drawString(font, label, x + 7, y + 3, on ? 0xFFE8FFF0 : 0xFFB4C7BA, true);
        graphics.drawString(font, state, x + TOGGLE_PANEL_W - 4 - font.width(state), y + 3,
                on ? onColor : 0xFF9AA5B1, true);
    }

    private static void renderCenterInstrumentHud(GuiGraphics graphics, Font font, int width, int height) {
        int cx = width / 2;
        int cy = height / 2;

        // Pale semi-transparent green horizon line at screen center, split near
        // the crosshair so the center stays clear.
        double half = HORIZON_LINE_W / 2.0D;
        double rollRad = Math.toRadians(rollDeg);
        double dirX = Math.cos(rollRad);
        double dirY = Math.sin(rollRad);
        double pitchOffset = clamp(pitchDeg * 0.4D, -HORIZON_MAX_PITCH_OFFSET, HORIZON_MAX_PITCH_OFFSET);
        double lineCy = cy + pitchOffset;
        drawLine(graphics,
                cx - half * dirX, lineCy - half * dirY,
                cx - HORIZON_CENTER_GAP * dirX, lineCy - HORIZON_CENTER_GAP * dirY,
                HORIZON_LINE_COLOR);
        drawLine(graphics,
                cx + HORIZON_CENTER_GAP * dirX, lineCy + HORIZON_CENTER_GAP * dirY,
                cx + half * dirX, lineCy + half * dirY,
                HORIZON_LINE_COLOR);

        // Vanilla crosshair is the fixed aircraft reference / center mark.
        int upperY = cy - 16;
        int lowerY = cy + 8;
        int sideX = (int) Math.ceil(half) + TELEMETRY_SIDE_GAP;

        String altitude = "Y: " + fmt(altitudeY) + "m";
        String foot = footClearance >= 0.0F ? "F: " + fmt(footClearance) + "m" : "F: --";
        graphics.drawString(font, altitude, cx - sideX - font.width(altitude), upperY, TELEMETRY_COLOR, true);
        graphics.drawString(font, foot, cx - sideX - font.width(foot), lowerY, TELEMETRY_COLOR, true);

        String tilt = fmt(tiltDeg) + "°";
        String speed = fmt(horizontalSpeed) + "m/s";
        graphics.drawString(font, tilt, cx + sideX, upperY, TELEMETRY_COLOR, true);
        graphics.drawString(font, speed, cx + sideX, lowerY, TELEMETRY_COLOR, true);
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
