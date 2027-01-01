package com.combatwalkers.client;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.StationFireControlReadout;
import com.combatwalkers.content.CombatWalkerGear;
import com.combatwalkers.firecontrol.track.AssistAimTracker;
import com.combatwalkers.network.CombatWalkerArmamentHudPayload;
import com.combatwalkers.network.CombatWalkerArmamentHudPayload.HandAmmoState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.List;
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
 * Anchored panels are laid out on a virtual canvas of at least
 * {@value PilotHudLayout#DESIGN_WIDTH}x{@value PilotHudLayout#DESIGN_HEIGHT}
 * GUI pixels and uniformly scaled down when the window or GUI scale leaves
 * less room; world-projected aim/missile markers stay in real GUI pixels.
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
    private static final Component LAVA_LABEL = Component.translatable("block.minecraft.lava");
    private static String lavaReadout = "";
    private static double lavaFraction;
    private static boolean overheated;
    private static final Component OVERHEAT_LABEL = Component.translatable("hud.letitwalk_combat_walkers.overheat_warning");
    @Nullable private static SoundInstance overheatWarning;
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

    // Armament HUD add-on (PLAN 5.3 / 7.2): received from
    // CombatWalkerArmamentHudPayload and only applied for the piloted chair.
    @Nullable
    private static BlockPos armamentChairPos;
    private static String leftAmmoKindId = "";
    @Nullable
    private static HandAmmoState leftAmmoKindState;
    private static String rightAmmoKindId = "";
    @Nullable
    private static HandAmmoState rightAmmoKindState;
    private static List<StationReadout> followLeft = List.of();
    private static List<StationReadout> followRight = List.of();
    private static List<StationFireControlReadout> fireControl = List.of();

    private static final int HAND_PANEL_W = 108;
    private static final int HAND_PANEL_H = 26;
    private static final int HAND_PANEL_BOTTOM_MARGIN = 4;
    private static final int HAND_ICON_X = 3;
    private static final int HAND_ICON_Y = 5;
    private static final int HAND_TEXT_X = 22;
    private static final int HAND_TEXT_W = HAND_PANEL_W - HAND_TEXT_X - 3;
    private static final int HAND_STATUS_Y = 11;
    private static final float HAND_NAME_SCALE = 0.85F;
    private static final float HAND_STATUS_SCALE = 0.72F;
    private static final int HAND_PANEL_BG_COLOR = 0x4D263241;
    private static final int HAND_PANEL_BORDER_COLOR = 0x8099ADC4;
    private static final int HAND_LINE1_COLOR = 0xFFE4EDF8;
    private static final int HAND_MUTED_COLOR = 0xFF9AA5B1;
    private static final int AMMO_OK_COLOR = 0xFFB7F0C4;
    private static final int AMMO_LOW_COLOR = 0xFFFF8A8A;
    private static final int RELOAD_COLOR = 0xFFFFC857;
    private static final int NO_AMMO_REQUIRED_COLOR = 0xFF9AA5B1;
    private static final int NO_MARK_COLOR = 0xFF8FB1D6;
    private static final int PROGRESS_TRACK_COLOR = 0x6625323A;
    private static final int PROGRESS_FILL_COLOR = 0xFF5CD6FF;

    // Follower list above the hand panels: same width as the panels, bottom
    // aligned 3px above the panel, entries bottom-up below a title row.
    private static final int FOLLOW_LIST_W = HAND_PANEL_W;
    private static final int FOLLOW_ROW_H = 10;
    private static final int FOLLOW_TITLE_H = 9;
    private static final int FOLLOW_BOTTOM_GAP = 3;
    private static final int FOLLOW_MAX_ROWS = 5;
    private static final float FOLLOW_TITLE_SCALE = 0.68F;
    private static final float FOLLOW_ENTRY_SCALE = 0.70F;
    private static final int FOLLOW_TITLE_COLOR = 0xFF8FA9C4;
    private static final int FOLLOW_ENTRY_COLOR = 0xFFDDEBFF;
    private static final int FOLLOW_MORE_COLOR = 0xFFB7C7DB;
    private static final int FOLLOW_TOGGLE_GAP = 3;
    private static final int FOLLOW_CENTER_CLEARANCE = 20;
    // Fire-control status panel (top-right): one station name row plus one
    // state/target row. Text is read from the server's enum/key snapshot.
    // Geometry and the row budget live in PilotHudLayout.
    private static final float FC_TITLE_SCALE = 0.72F;
    private static final float FC_TEXT_SCALE = 0.66F;
    private static final int FC_TITLE_COLOR = 0xFF8FA9C4;
    private static final int FC_NAME_COLOR = 0xFFDDEBFF;
    private static final int FC_OK_COLOR = 0xFFB7F0C4;
    private static final int FC_WARN_COLOR = 0xFFFFC857;
    private static final int FC_BLOCK_COLOR = 0xFFFF8A8A;
    private static final int FC_IDLE_COLOR = 0xFF9AA5B1;
    private static final String ELLIPSIS = "…";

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
                             double heat, double maxHeat, boolean overheated, int maxSpeedGear) {
        CombatWalkerPilotHud.active = active;
        applyOverheat(active && overheated);
        if (!active) {
            applyLava(0, 0, false);
            clearArmament();
            WalkerRadarHud.clear();
            MissileThreatHud.clear();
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

    public static void applyLava(long amountMb, long capacityMb, boolean infinite) {
        if (!active || (!infinite && capacityMb <= 0)) {
            lavaReadout = "";
            lavaFraction = 0;
            return;
        }
        lavaReadout = infinite ? "∞ / ∞" : String.format(Locale.ROOT, "%,d / %,d mB", amountMb, capacityMb);
        lavaFraction = infinite ? 1.0D : ratio(amountMb, capacityMb);
    }

    private static void applyOverheat(boolean next) {
        if (next) ChairPilotControl.disableJetAssists();
        if (overheated == next) return;
        overheated = next;
        if (overheated) {
            overheatWarning = new SimpleSoundInstance(ModRegistry.OVERHEAT_WARNING.getId(), SoundSource.PLAYERS,
                    0.75F, 1.0F, SoundInstance.createUnseededRandom(), false, 0,
                    SoundInstance.Attenuation.NONE, 0, 0, 0, true);
            Minecraft.getInstance().getSoundManager().play(overheatWarning);
        } else if (overheatWarning != null) {
            Minecraft.getInstance().getSoundManager().stop(overheatWarning);
            overheatWarning = null;
        }
    }

    public static boolean isOverheated() {
        return overheated;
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

    /**
     * Applies the armament HUD add-on (ammo kind per hand and the cannon
     * followers of each mouse trigger) from the server snapshot (PLAN 5.3 /
     * 7.2). The snapshot is only accepted while active and addressed to the
     * chair currently piloted by the HUD; a non-active payload or another
     * chair drops every armament field. When pilot control has not started
     * yet the snapshot is kept pending and becomes visible as soon as the
     * chair matches, so the first packet after boarding is never lost.
     * The legacy hand ammo data ({@link #applyHandWeapons}) is never touched.
     */
    public static void applyArmament(CombatWalkerArmamentHudPayload payload) {
        if (payload == null || !payload.active()) {
            clearArmament();
            return;
        }
        BlockPos currentChair = ChairPilotControl.activeChair();
        if (currentChair != null && !currentChair.equals(payload.chairPos())) {
            clearArmament();
            return;
        }
        armamentChairPos = payload.chairPos().immutable();
        leftAmmoKindId = payload.left().ammoKindId();
        leftAmmoKindState = payload.left().ammoKindState();
        rightAmmoKindId = payload.right().ammoKindId();
        rightAmmoKindState = payload.right().ammoKindState();
        followLeft = payload.followLeft();
        followRight = payload.followRight();
        fireControl = payload.fireControl();
    }

    /** Drops every field received through the armament HUD snapshot. */
    public static void clearArmament() {
        armamentChairPos = null;
        leftAmmoKindId = "";
        leftAmmoKindState = null;
        rightAmmoKindId = "";
        rightAmmoKindState = null;
        followLeft = List.of();
        followRight = List.of();
        fireControl = List.of();
    }

    /**
     * Whether the armament add-on may be drawn: the base HUD is active and a
     * snapshot was received for the chair currently piloted by the HUD.
     */
    private static boolean armamentVisible() {
        if (!active || armamentChairPos == null) {
            return false;
        }
        BlockPos currentChair = ChairPilotControl.activeChair();
        return currentChair != null && armamentChairPos.equals(currentChair);
    }

    public static void clear() {
        active = false;
        applyLava(0, 0, false);
        applyOverheat(false);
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
        clearArmament();
        WalkerRadarHud.clear();
        MissileThreatHud.clear();
    }

    public static boolean isActive() {
        return active;
    }

    public static boolean isFlying() {
        return active && flying;
    }

    public static void render(GuiGraphics graphics, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (!active || mc.options.hideGui) {
            return;
        }
        int screenWidth = graphics.guiWidth();
        int screenHeight = graphics.guiHeight();
        // Every anchored panel is laid out on a virtual canvas of at least
        // 640x360 GUI pixels and scaled down uniformly when the real canvas is
        // smaller (shrunken window or larger GUI scale). This keeps gaps
        // proportional instead of letting fixed-size clusters collide.
        PilotHudLayout.Viewport viewport = PilotHudLayout.fit(screenWidth, screenHeight);
        var pose = graphics.pose();
        pose.pushPose();
        if (viewport.scale() != 1.0F) {
            pose.scale(viewport.scale(), viewport.scale(), 1.0F);
        }
        renderAnchoredHud(graphics, mc, viewport.width(), viewport.height(), partialTick);
        pose.popPose();
        // World-projected overlays stay in real GUI pixels: they must track
        // the world view and keep their on-screen size regardless of HUD scale.
        renderAimAssistOverlay(graphics, mc, screenWidth, screenHeight);
        MissileThreatHud.render(graphics, partialTick);
        if (isOverheated()) {
            drawWarning(graphics, mc.font, OVERHEAT_LABEL, true);
        }
    }

    static void drawWarning(GuiGraphics graphics, Font font, Component label, boolean belowCrosshair) {
        int cx = graphics.guiWidth() / 2;
        int cy = graphics.guiHeight() / 2;
        int h = font.lineHeight + 9;
        int textWidth = font.width(label);
        int w = Math.max(2 * h, textWidth + 8);
        // Place the lower warning one frame height closer to the crosshair.
        int top = belowCrosshair
                ? Math.max(cy + 16, Math.min(cy + 64, graphics.guiHeight() - 56 - h) - h)
                : Math.max(2, cy - 64 - h);
        graphics.renderOutline(cx - w / 2, top, w, h, MissileTargetHud.GREEN);
        graphics.drawString(font, label, cx - textWidth / 2, top + (h - font.lineHeight + 1) / 2,
                MissileTargetHud.GREEN, false);
    }

    /**
     * Draws every screen-anchored pilot HUD element. Coordinates are virtual
     * GUI pixels; the caller applies the viewport scale around this call.
     */
    private static void renderAnchoredHud(GuiGraphics graphics, Minecraft mc,
                                          int width, int height, float partialTick) {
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
        // Radar sits immediately left of the capacitance bar; the capacity
        // bar keeps its established position and size.
        WalkerRadarHud.render(graphics, capacityX, verticalY, verticalH, partialTick);

        drawHorizontalBar(graphics, font, x, shieldY, barW, barH, shield, maxShield,
                "hud.letitwalk_combat_walkers.shield", 0xFF3A8DFF);
        drawHorizontalBar(graphics, font, x, armorY, barW, barH, armor, maxArmor,
                "hud.letitwalk_combat_walkers.armor", 0xFFE53935);

        renderLavaPanel(graphics, font);
        renderJetAssistIndicators(graphics, font, height);
        renderCenterInstrumentHud(graphics, font, width, height);
        renderHandWeaponIndicators(graphics, font, width, height);
    }

    private static void renderLavaPanel(GuiGraphics graphics, Font font) {
        if (lavaReadout.isEmpty()) {
            return;
        }
        int x = PilotHudLayout.FC_MARGIN;
        int y = PilotHudLayout.FC_MARGIN;
        int padding = PilotHudLayout.FC_PADDING;
        int textWidth = font.width(lavaReadout);
        int width = Math.max(160, font.width(LAVA_LABEL) + textWidth + 3 * padding);
        int right = x + width - padding;
        int barY = y + padding + font.lineHeight + 2;
        int height = barY + 3 + padding - y;
        graphics.fill(x, y, x + width, y + height, 0xA610151C);
        graphics.renderOutline(x, y, width, height, 0xCC6B7C93);
        graphics.drawString(font, LAVA_LABEL, x + padding, y + padding, 0xFFFFAD59, true);
        graphics.drawString(font, lavaReadout, right - textWidth, y + padding, HAND_LINE1_COLOR, true);
        graphics.fill(x + padding, barY, right, barY + 3, 0xFF252C36);
        int filled = (int) Math.round((width - 2 * padding) * lavaFraction);
        if (filled > 0) {
            graphics.fill(x + padding, barY, x + padding + filled, barY + 3, 0xFFFF8C1A);
        }
    }

    private static void renderHandWeaponIndicators(GuiGraphics graphics, Font font, int width, int height) {
        // Both hand panels hug the bottom edge with a small breathing gap.
        int y = height - HAND_PANEL_H - HAND_PANEL_BOTTOM_MARGIN;
        int leftX = 6;
        int rightX = width - 6 - HAND_PANEL_W;
        // Follower lists are rendered before (and above) the hand panels so the
        // panels always stay on top; an empty side draws nothing at all.
        boolean showArmament = armamentVisible();
        if (showArmament) {
            renderFollowerList(graphics, font, leftX, y, height, true,
                    "hud.letitwalk_combat_walkers.follow.left", followLeft);
            renderFollowerList(graphics, font, rightX, y, height, false,
                    "hud.letitwalk_combat_walkers.follow.right", followRight);
            renderFireControlPanel(graphics, font, width, height);
        }
        renderHandWeaponPanel(graphics, font, leftX, y,
                leftWeaponId, leftAmmo, leftMaxAmmo, leftReloadTicks,
                showArmament, leftAmmoKindId, leftAmmoKindState);
        renderHandWeaponPanel(graphics, font, rightX, y,
                rightWeaponId, rightAmmo, rightMaxAmmo, rightReloadTicks,
                showArmament, rightAmmoKindId, rightAmmoKindState);
    }

    /**
     * Renders the follower block of one side above its hand panel. Rows are
     * laid out bottom-up from {@code handPanelY - 3}: the last entry row sits
     * closest to the panel and the title sits on top. At most five rows are
     * used; when the followers do not fit, the last row becomes {@code +N}
     * with N counting every hidden follower. On cramped GUI sizes the row
     * budget shrinks to stay below the screen-centre band, and the left list
     * keeps clear of the left-middle toggle stack (sideways if there is no
     * vertical room at all).
     */
    private static void renderFollowerList(GuiGraphics graphics, Font font, int x, int handPanelY,
                                           int height, boolean leftSide, String titleKey,
                                           List<StationReadout> followers) {
        if (followers.isEmpty()) {
            return;
        }
        int bottom = handPanelY - FOLLOW_BOTTOM_GAP;
        int listX = x;
        int minTop = height / 2 + FOLLOW_CENTER_CLEARANCE;
        int centerRows = Math.max(1, Math.min(FOLLOW_MAX_ROWS,
                (bottom - minTop - FOLLOW_TITLE_H) / FOLLOW_ROW_H));
        int rows = centerRows;
        if (leftSide) {
            // renderJetAssistIndicators: 4 stacked 14px toggles, 3px apart,
            // starting at height / 2 - 17 => the stack ends at height / 2 + 48.
            int toggleLimit = height / 2 + 48 + FOLLOW_TOGGLE_GAP;
            int roomAboveToggle = (bottom - Math.max(minTop, toggleLimit) - FOLLOW_TITLE_H) / FOLLOW_ROW_H;
            if (roomAboveToggle >= 1) {
                rows = Math.min(centerRows, roomAboveToggle);
            } else {
                // No vertical room above the toggle stack: move beside it.
                listX = x + TOGGLE_PANEL_W + 4;
                rows = centerRows;
            }
        }
        int total = followers.size();
        boolean more = total > rows;
        int nameRows = more ? rows - 1 : total;
        int blockHeight = FOLLOW_TITLE_H + (nameRows + (more ? 1 : 0)) * FOLLOW_ROW_H;
        int top = bottom - blockHeight;
        String title = Component.translatable(titleKey).getString();
        drawScaledClipped(graphics, font, title, listX, top, FOLLOW_TITLE_SCALE, FOLLOW_LIST_W,
                FOLLOW_TITLE_COLOR, ELLIPSIS);
        for (int i = 0; i < nameRows; i++) {
            String name = CombatWalkerArmamentHudPayload.readoutDisplayName(followers.get(i)).getString();
            drawScaledClipped(graphics, font, "▸ " + name, listX,
                    top + FOLLOW_TITLE_H + i * FOLLOW_ROW_H, FOLLOW_ENTRY_SCALE, FOLLOW_LIST_W,
                    FOLLOW_ENTRY_COLOR, ELLIPSIS);
        }
        if (more) {
            String moreText = Component.translatable("hud.letitwalk_combat_walkers.follow.more",
                    total - nameRows).getString();
            drawScaledClipped(graphics, font, moreText, listX,
                    top + FOLLOW_TITLE_H + nameRows * FOLLOW_ROW_H, FOLLOW_ENTRY_SCALE, FOLLOW_LIST_W,
                    FOLLOW_MORE_COLOR, ELLIPSIS);
        }
    }

    /**
     * Renders the read-only fire-control panel at the top-right corner. Every
     * row comes from the server snapshot: station name, aim source, trigger
     * binding, the server status/blocking reason, shared-track state and the
     * assigned target category/name. An unresolved ballistic check replaces
     * the generic second line with its structured server reason and pending
     * round id, so the explanation is not clipped behind track/target text.
     * The client only selects translation keys and never parses localized
     * strings or guesses fire-control state. Stations beyond the panel's row
     * budget collapse into the trailing "+N" row, so the panel always stops
     * above the screen-centre instrument band.
     */
    private static void renderFireControlPanel(GuiGraphics graphics, Font font, int width, int height) {
        if (fireControl.isEmpty()) {
            return;
        }
        int total = fireControl.size();
        var panel = PilotHudLayout.fireControlPanel(width, height, total);
        int panelW = panel.width();
        int x = panel.x();
        int top = panel.top();
        int panelH = panel.height();
        boolean more = panel.more();
        int shown = panel.shown();

        graphics.fill(x, top, x + panelW, top + panelH, 0xA610151C);
        int border = 0xCC6B7C93;
        graphics.fill(x, top, x + panelW, top + 1, border);
        graphics.fill(x, top + panelH - 1, x + panelW, top + panelH, border);
        graphics.fill(x, top, x + 1, top + panelH, border);
        graphics.fill(x + panelW - 1, top, x + panelW, top + panelH, border);

        String title = Component.translatable("hud.letitwalk_combat_walkers.fire_control.panel")
                .getString();
        int padding = PilotHudLayout.FC_PADDING;
        int rowH = PilotHudLayout.FC_ROW_H;
        drawScaledClipped(graphics, font, title, x + padding, top + padding, FC_TITLE_SCALE,
                panelW - 2 * padding, FC_TITLE_COLOR, ELLIPSIS);
        int y = top + padding + PilotHudLayout.FC_TITLE_H;
        int textW = panelW - 2 * padding;
        for (int i = 0; i < shown; i++) {
            StationFireControlReadout station = fireControl.get(i);
            String name = CombatWalkerArmamentHudPayload.fireControlDisplayName(station).getString();
            String aim = Component.translatable(
                    CombatWalkerArmamentHudPayload.fireControlAimLabelKey(station.aimSource())).getString();
            String trigger = Component.translatable(
                    CombatWalkerArmamentHudPayload.fireControlTriggerLabelKey(station.triggerGroup())).getString();
            String line1 = "▸ " + name + " · " + aim + " · " + trigger;
            drawScaledClipped(graphics, font, line1, x + padding, y, FC_TEXT_SCALE, textW,
                    FC_NAME_COLOR, ELLIPSIS);

            Component ballisticDetail = CombatWalkerArmamentHudPayload.fireControlBallisticDetail(station);
            String line2;
            if (ballisticDetail != null) {
                line2 = "  " + ballisticDetail.getString();
            } else {
                String status = Component.translatable(
                        CombatWalkerArmamentHudPayload.fireControlStatusKey(station)).getString();
                String track = Component.translatable(
                        CombatWalkerArmamentHudPayload.fireControlTrackLabelKey(station.trackState())).getString();
                String target;
                if (!station.hasTarget()) {
                    target = Component.translatable("hud.letitwalk_combat_walkers.target.none").getString();
                } else {
                    String kind = Component.translatable(
                            CombatWalkerArmamentHudPayload.fireControlTargetKindLabelKey(station.targetKind()))
                            .getString();
                    String targetName = CombatWalkerArmamentHudPayload.fireControlTargetName(station).getString();
                    target = targetName.equals(kind) ? kind : kind + ": " + targetName;
                }
                line2 = "  " + status + " · " + track + " · " + target;
            }
            drawScaledClipped(graphics, font, line2, x + padding, y + rowH, FC_TEXT_SCALE, textW,
                    fireControlStatusColor(station), ELLIPSIS);
            y += 2 * rowH;
        }
        if (more) {
            String moreText = Component.translatable("hud.letitwalk_combat_walkers.follow.more",
                    total - shown).getString();
            drawScaledClipped(graphics, font, moreText, x + padding, y, FC_TEXT_SCALE, textW,
                    FC_IDLE_COLOR, ELLIPSIS);
        }
    }

    private static int fireControlStatusColor(StationFireControlReadout station) {
        if (!station.admitted()) {
            return FC_BLOCK_COLOR;
        }
        return switch (station.reason()) {
            case NONE -> switch (station.status()) {
                case ACTIVE, FIRED -> FC_OK_COLOR;
                case BLOCKED -> FC_BLOCK_COLOR;
                case RELOADING -> FC_WARN_COLOR;
                case IDLE -> FC_IDLE_COLOR;
            };
            case RATE_LIMITED, WAITING_FOR_RELOAD, NOT_ALIGNED, COOLDOWN, TRIGGER_INACTIVE, SAFETY_LOCKED ->
                    FC_WARN_COLOR;
            default -> FC_BLOCK_COLOR;
        };
    }

    private static void renderHandWeaponPanel(GuiGraphics graphics, Font font, int x, int y,
                                              String weaponId, int ammo, int maxAmmo, int reloadTicks,
                                              boolean kindKnown, String ammoKindId,
                                              @Nullable HandAmmoState ammoKindState) {
        graphics.fill(x, y, x + HAND_PANEL_W, y + HAND_PANEL_H, HAND_PANEL_BG_COLOR);
        int border = HAND_PANEL_BORDER_COLOR;
        graphics.fill(x, y, x + HAND_PANEL_W, y + 1, border);
        graphics.fill(x, y + HAND_PANEL_H - 1, x + HAND_PANEL_W, y + HAND_PANEL_H, border);
        graphics.fill(x, y, x + 1, y + HAND_PANEL_H, border);
        graphics.fill(x + HAND_PANEL_W - 1, y, x + HAND_PANEL_W, y + HAND_PANEL_H, border);

        int textX = x + HAND_TEXT_X;
        int barX = x + 3;
        int barW = HAND_PANEL_W - 6;
        int barY = y + HAND_PANEL_H - 4;
        // Track sits below the 16x16 icon and both text rows; the status line
        // is fitted to HAND_TEXT_W at HAND_STATUS_SCALE so it never reaches it.
        graphics.fill(barX, barY, barX + barW, barY + 2, PROGRESS_TRACK_COLOR);

        Item item = resolveWeaponItem(weaponId);
        if (item == null) {
            String empty = Component.translatable("hud.letitwalk_combat_walkers.hand.empty").getString();
            drawScaledClipped(graphics, font, empty, textX, y + 2, HAND_NAME_SCALE,
                    HAND_TEXT_W, HAND_MUTED_COLOR, ELLIPSIS);
            return;
        }
        ItemStack stack = new ItemStack(item);
        graphics.renderItem(stack, x + HAND_ICON_X, y + HAND_ICON_Y);
        String weaponName = stack.getHoverName().getString();
        drawScaledClipped(graphics, font, weaponName, textX, y + 2, HAND_NAME_SCALE,
                HAND_TEXT_W, HAND_LINE1_COLOR, ELLIPSIS);

        boolean reloading = reloadTicks > 0;
        String reloadText = Component.translatable("hud.letitwalk_combat_walkers.hand.reloading",
                Math.max(0, reloadTicks)).getString();
        String countText = Component.translatable("hud.letitwalk_combat_walkers.hand.ammo_count",
                Math.max(0, ammo), Math.max(0, maxAmmo)).getString();
        String requiredNone = Component.translatable(
                "hud.letitwalk_combat_walkers.hand.no_ammo_required").getString();
        String unmarked = Component.translatable("hud.letitwalk_combat_walkers.hand.unmarked").getString();
        String kindName = kindKnown ? ammoKindDisplayName(ammoKindState, ammoKindId, unmarked) : "";

        String stateText;
        String kindText = "";
        int color;
        boolean showProgress = true;
        if (reloading) {
            stateText = reloadText;
            if (kindKnown && ammoKindState == HandAmmoState.AMMO_ITEM) {
                kindText = kindName;
            } else if (kindKnown && ammoKindState == HandAmmoState.NO_MARK) {
                kindText = unmarked;
            }
            color = RELOAD_COLOR;
        } else if (kindKnown && ammoKindState == HandAmmoState.NOT_REQUIRED) {
            stateText = requiredNone;
            color = NO_AMMO_REQUIRED_COLOR;
            showProgress = false;
        } else if (kindKnown && ammoKindState == HandAmmoState.NO_MARK) {
            stateText = countText;
            kindText = unmarked;
            color = NO_MARK_COLOR;
        } else if (kindKnown && ammoKindState == HandAmmoState.AMMO_ITEM) {
            stateText = countText;
            kindText = kindName;
            color = ammo > 0 ? AMMO_OK_COLOR : AMMO_LOW_COLOR;
        } else {
            // No armament snapshot yet (or an inconsistent EMPTY_SLOT with a
            // weapon): keep the legacy ammo count colouring.
            stateText = countText;
            color = ammo > 0 ? AMMO_OK_COLOR : AMMO_LOW_COLOR;
        }
        int maxUnits = Math.max(1, (int) Math.floor(HAND_TEXT_W / HAND_STATUS_SCALE));
        String status = fitStatusLine(font, stateText, kindText, maxUnits);
        drawScaledClipped(graphics, font, status, textX, y + HAND_STATUS_Y, HAND_STATUS_SCALE,
                HAND_TEXT_W, color, null);

        if (!showProgress) {
            return;
        }
        double ratio = reloading
                ? 1.0D - Math.min(1.0D, Math.max(0, reloadTicks) / 30.0D)
                : (maxAmmo > 0 ? (double) ammo / (double) maxAmmo : 0.0D);
        int fillW = (int) Math.round(barW * Math.max(0.0D, Math.min(1.0D, ratio)));
        if (fillW > 0) {
            graphics.fill(barX, barY, barX + fillW, barY + 2, reloading ? RELOAD_COLOR : PROGRESS_FILL_COLOR);
        }
    }

    /**
     * Display name of the current ammo kind: an {@code AMMO_ITEM} id resolves
     * to the item's hover name (unknown ids fall back to the raw id string);
     * every other state uses the supplied translated fallback.
     */
    private static String ammoKindDisplayName(@Nullable HandAmmoState state, @Nullable String ammoKindId,
                                              String fallback) {
        if (state != HandAmmoState.AMMO_ITEM || ammoKindId == null || ammoKindId.isEmpty()) {
            return fallback;
        }
        ResourceLocation id = ResourceLocation.tryParse(ammoKindId);
        Item ammoItem = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        return ammoItem == null ? ammoKindId : new ItemStack(ammoItem).getHoverName().getString();
    }

    /**
     * Fits {@code state · kind} into {@code maxUnits} font pixels, keeping the
     * ammo count / reload timer intact and truncating only the kind name.
     */
    private static String fitStatusLine(Font font, String stateText, String kindText, int maxUnits) {
        if (kindText == null || kindText.isEmpty()) {
            return font.plainSubstrByWidth(stateText, maxUnits);
        }
        String separator = " · ";
        int stateWidth = font.width(stateText);
        int separatorWidth = font.width(separator);
        if (stateWidth + separatorWidth + font.width(kindText) <= maxUnits) {
            return stateText + separator + kindText;
        }
        if (stateWidth + separatorWidth >= maxUnits) {
            return font.plainSubstrByWidth(stateText + separator + kindText, maxUnits);
        }
        int room = maxUnits - stateWidth - separatorWidth;
        String clippedKind = font.plainSubstrByWidth(kindText, room);
        if (clippedKind.isEmpty()) {
            return stateText;
        }
        if (clippedKind.length() < kindText.length()) {
            int ellipsisWidth = font.width(ELLIPSIS);
            if (room > ellipsisWidth) {
                clippedKind = font.plainSubstrByWidth(kindText, room - ellipsisWidth) + ELLIPSIS;
            }
        }
        return stateText + separator + clippedKind;
    }

    /**
     * Draws one line of scaled, width-clipped text. {@code maxWidthPx} is in
     * unscaled GUI pixels; an optional ellipsis marks a truncated line.
     */
    private static void drawScaledClipped(GuiGraphics graphics, Font font, String text, int x, int y,
                                          float scale, int maxWidthPx, int color, @Nullable String ellipsis) {
        if (text == null || text.isEmpty()) {
            return;
        }
        int maxUnits = Math.max(1, (int) Math.floor(maxWidthPx / scale));
        String fitted = text;
        if (font.width(fitted) > maxUnits) {
            int ellipsisWidth = ellipsis == null || ellipsis.isEmpty() ? 0 : font.width(ellipsis);
            if (ellipsisWidth > 0 && maxUnits > ellipsisWidth) {
                fitted = font.plainSubstrByWidth(text, maxUnits - ellipsisWidth) + ellipsis;
            } else {
                fitted = font.plainSubstrByWidth(text, maxUnits);
            }
        }
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, fitted, 0, 0, color, true);
        graphics.pose().popPose();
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
                fireControlUnlocked && !isOverheated(), 0xFFFFC857);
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
    private static Vector4f cameraSpace(double x, double y, double z) {
        if (worldModelView == null || worldProjection == null) {
            return null;
        }
        Vector4f view = new Vector4f(
                (float) (x - assistCameraX),
                (float) (y - assistCameraY),
                (float) (z - assistCameraZ), 1.0F);
        return worldModelView.transform(view);
    }

    /** Use clip-space direction before perspective division so targets behind us don't flip. */
    static double targetBearing(double x, double y, double z, int width, int height) {
        Vector4f view = cameraSpace(x, y, z);
        if (view == null) return Double.NaN;
        if (Math.hypot(view.x, view.y) < Math.abs(view.z) * 1.0e-6) {
            return view.z > 0 ? Math.PI / 2 : Double.NaN;
        }
        Vector4f clip = worldProjection.transform(view);
        return Math.atan2(-clip.y * height, clip.x * width);
    }

    @Nullable
    static double[] projectToGui(double x, double y, double z, int width, int height) {
        Vector4f view = cameraSpace(x, y, z);
        if (view == null) return null;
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
