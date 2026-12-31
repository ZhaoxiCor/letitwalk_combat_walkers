package com.combatwalkers.client;

import com.combatwalkers.firecontrol.sensor.RadarHudContact;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.iff.IffRelation;
import com.combatwalkers.missile.MissileTargets;
import com.combatwalkers.missile.MissileLock;
import com.combatwalkers.missile.SubLevelContact;
import com.combatwalkers.network.CombatWalkerRadarHudPayload;
import com.combatwalkers.network.PilotSessionPayload;
import com.combatwalkers.network.RadarHudUpdate;
import com.mojang.logging.LogUtils;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Locale;
import java.util.List;

/**
 * Green radar scope drawn immediately left of the unchanged capacitance bar.
 * The scope is forward-up in the hull frame; the server sends normalized
 * forward/right coordinates and the client compensates for hull rotation
 * between scans using {@link WalkerPilotHeading#yaw()}.
 */
public final class WalkerRadarHud {
    /** 1/3 larger than the original 48 px scope (48 * 4/3 = 64). */
    private static final int SIZE = 64;
    private static final int GAP = 4;
    private static final int BACKGROUND_COLOR = 0x99101A14;
    private static final int RING_COLOR = 0xE64BD67A;
    private static final int GRID_COLOR = 0x704BD67A;
    private static final int SECTOR_COLOR = 0xA64BD67A;
    private static final float CORNER_LABEL_SCALE = 0.62F;
    private static final int PROJECTILE_LINE_LENGTH = 6;

    private static CombatWalkerRadarHudPayload state = CombatWalkerRadarHudPayload.INACTIVE;
    private static int sequence;
    private static final Logger LOGGER = LogUtils.getLogger();
    private static long nextDropLog;

    private WalkerRadarHud() {}

    public static void apply(RadarHudUpdate update) {
        if (update.generation() == 0 || update.generation() != ChairPilotControl.sessionGeneration()) {
            logDrop(update, "wrong-session");
            return;
        }
        if (update.reset()) {
            clear();
        } else if (sequence < 0) {
            logDrop(update, "awaiting-reset");
            return;
        } else if (!state.active() || update.sequence() != sequence + 1) {
            logDrop(update, state.active() ? "sequence-gap" : "no-baseline");
            // The baseline was cleared locally. Request one fresh session snapshot.
            clear();
            var chair = ChairPilotControl.activeChair();
            if (chair != null) {
                sequence = -1;
                PacketDistributor.sendToServer(new PilotSessionPayload(chair, update.generation(), true));
            }
            return;
        }
        var next = state.apply(update);
        if (next.sampleUpdate(update, state)) {
            var player = Minecraft.getInstance().player;
            next.logRadarState("receive", player == null ? "?" : player.getGameProfile().getName(),
                    update.generation(), update.sequence(), update);
        }
        if (update.locks() != null) {
            MissileLockSounds.update(state.locks(), next.locks());
            MissileTargetHud.updateLocks(next.locks());
        }
        state = next;
        sequence = update.sequence();
    }

    private static void logDrop(RadarHudUpdate update, String reason) {
        long now = net.minecraft.Util.getMillis();
        if (now < nextDropLog) return;
        nextDropLog = now + 5000;
        LOGGER.info("[SableRadar][drop] reason={} gen={} seq={} currentGen={} lastSeq={} changes={}",
                reason, update.generation(), update.sequence(), ChairPilotControl.sessionGeneration(),
                sequence, update.changes().size());
    }

    static int radarSequence() { return sequence; }

    public static void clear() {
        MissileLockSounds.clear();
        MissileTargetHud.clear();
        state = CombatWalkerRadarHudPayload.INACTIVE;
        sequence = 0;
    }

    public static boolean isActive() {
        return state.active();
    }

    /** Circular optical radar scope; false for a missile-radar-only cockpit. */
    public static boolean scopeActive() {
        return state.active() && state.scope();
    }

    /** True while the missile radar controller is active for this cockpit. */
    public static boolean missileRadarActive() {
        return state.active() && state.missileRadar();
    }

    public static double range() {
        return state.range();
    }

    public static float fovDegrees() {
        return state.fovDegrees();
    }

    public static float frameYaw() {
        return state.frameYaw();
    }

    public static List<RadarHudContact> contacts() {
        return state.contacts();
    }

    @Nullable
    public static Integer primaryId() { return state.primaryId(); }

    public static IffRelation relation(int id) {
        return state.relations().getOrDefault(id, IffRelation.EXCLUDED);
    }

    static int color(IffRelation relation) {
        return switch (relation) {
            case HOSTILE -> MissileTargetHud.GREEN;
            case NEUTRAL -> 0xFFFFD744;
            case FRIENDLY -> 0xFF459AFF;
            case EXCLUDED -> 0;
        };
    }

    public static List<MissileLock> missileLocks() { return state.locks(); }

    public static List<SubLevelContact> subLevelContacts() { return state.subLevels(); }

    public static void render(GuiGraphics graphics, int capacityX, int verticalY, int verticalH, float partialTick) {
        if (!scopeActive()) {
            return;
        }
        // Target 64 px, but never run off the left edge or overlap the
        // unchanged capacitance bar on very narrow HUD canvases.
        int size = Math.min(SIZE, Math.max(32, capacityX - GAP));
        int x = capacityX - GAP - size;
        int y = verticalY + verticalH - size;
        int cx = x + size / 2;
        int cy = y + size / 2;
        double radius = size * 0.5D - 1.5D;
        drawFilledCircle(graphics, cx, cy, radius, BACKGROUND_COLOR);
        drawCircle(graphics, cx, cy, radius, RING_COLOR);
        drawCircle(graphics, cx, cy, radius * 0.5D, GRID_COLOR);
        drawScopeSector(graphics, cx, cy, radius);
        drawForwardNotch(graphics, cx, cy, radius);
        drawContacts(graphics, cx, cy, radius);
        drawCbcProjectiles(graphics, cx, cy, radius, partialTick);
        drawCornerLabels(graphics, x, y, size);
    }

    /**
     * Current scan angle at the top-left and scan radius at the top-right.
     * Only the two numeric readouts are drawn, in the radar ring colour, with
     * no backing box or descriptive caption.
     */
    private static void drawCornerLabels(GuiGraphics graphics, int x, int y, int size) {
        Font font = Minecraft.getInstance().font;
        Component angle = Component.translatable("hud.letitwalk_combat_walkers.radar.angle",
                Integer.toString(Math.round(state.fovDegrees())));
        Component rangeText = Component.translatable("hud.letitwalk_combat_walkers.radar.range",
                formatRange(state.range()));

        graphics.pose().pushPose();
        graphics.pose().translate(x + 2.0F, y + 1.0F, 0.0F);
        graphics.pose().scale(CORNER_LABEL_SCALE, CORNER_LABEL_SCALE, 1.0F);
        graphics.drawString(font, angle, 0, 0, RING_COLOR, false);
        graphics.pose().popPose();

        float rangeWidth = font.width(rangeText) * CORNER_LABEL_SCALE;
        graphics.pose().pushPose();
        graphics.pose().translate(x + size - 2.0F - rangeWidth, y + 1.0F, 0.0F);
        graphics.pose().scale(CORNER_LABEL_SCALE, CORNER_LABEL_SCALE, 1.0F);
        graphics.drawString(font, rangeText, 0, 0, RING_COLOR, false);
        graphics.pose().popPose();
    }

    static String formatRange(double value) {
        if (!Double.isFinite(value)) {
            return "0";
        }
        double rounded = Math.rint(value);
        if (Math.abs(value - rounded) < 1.0E-6D) {
            return Long.toString((long) rounded);
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static void drawScopeSector(GuiGraphics graphics, int cx, int cy, double radius) {
        if (state.fovDegrees() >= 360.0F) {
            return;
        }
        double halfRad = Math.toRadians(state.fovDegrees() * 0.5D);
        double dx = Math.sin(halfRad) * radius;
        double dy = -Math.cos(halfRad) * radius;
        drawLine(graphics, cx, cy, cx + dx, cy + dy, SECTOR_COLOR);
        drawLine(graphics, cx, cy, cx - dx, cy + dy, SECTOR_COLOR);
    }

    private static void drawForwardNotch(GuiGraphics graphics, int cx, int cy, double radius) {
        drawLine(graphics, cx, cy - radius + 2.0D, cx, cy - radius + 5.0D, SECTOR_COLOR);
    }

    private static void drawContacts(GuiGraphics graphics, int cx, int cy, double radius) {
        double deltaDegrees = WalkerPilotHeading.isActive()
                ? WalkerPilotHeading.yaw() - state.frameYaw() : 0.0D;
        double delta = Math.toRadians(deltaDegrees);
        double cosine = Math.cos(delta);
        double sine = Math.sin(delta);
        for (RadarHudContact contact : state.contacts()) {
            double right = contact.right();
            double forward = contact.forward();
            // Rotate the hull-relative snapshot into the current hull heading.
            double rotatedRight = right * cosine - forward * sine;
            double rotatedForward = right * sine + forward * cosine;
            double magnitude = Math.hypot(rotatedRight, rotatedForward);
            if (magnitude > 1.0D) {
                rotatedRight /= magnitude;
                rotatedForward /= magnitude;
            }
            int px = (int) Math.round(cx + rotatedRight * radius);
            int py = (int) Math.round(cy - rotatedForward * radius);
            int color = color(contact.relation());
            if (contact.observed()) {
                graphics.fill(px - 1, py - 1, px + 2, py + 2, color);
            } else {
                graphics.fill(px, py, px + 2, py + 2, (color & 0xFFFFFF) | 0x99000000);
            }
        }
    }

    private static void drawCbcProjectiles(GuiGraphics graphics, int cx, int cy, double radius, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !(state.range() > 0.0D)) return;
        Vec3 origin = radarOrigin(mc, partialTick);
        float currentYaw = WalkerPilotHeading.isActive() ? WalkerPilotHeading.yaw() : state.frameYaw();
        double yaw = Math.toRadians(currentYaw);
        Vec3 forward = new Vec3(-Math.sin(yaw), 0.0D, Math.cos(yaw));
        double minCosine = Math.cos(Math.toRadians(state.fovDegrees() * 0.5D));
        RadarCapability capability = new RadarCapability(state.range(), state.fovDegrees(),
                RadarCapability.DEFAULT_SCAN_INTERVAL_TICKS, RadarCapability.DEFAULT_MAX_TRACKS);
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!MissileTargets.isCbcProjectile(entity) || !entity.isAlive() || entity.isRemoved()) continue;
            SubLevel sub = Sable.HELPER.getContaining(entity);
            Vec3 position = entity.getPosition(partialTick);
            Vec3 velocity = entity.getDeltaMovement();
            if (sub instanceof ClientSubLevel clientSub && !sub.isRemoved()) {
                var pose = clientSub.renderPose(partialTick);
                position = pose.transformPosition(position);
                velocity = pose.transformNormal(velocity);
            } else if (sub != null && !sub.isRemoved()) {
                position = sub.logicalPose().transformPosition(position);
                velocity = sub.logicalPose().transformNormal(velocity);
            }
            if (!capability.inEnvelope(origin, forward, position)) continue;
            RadarCapability.RadarProjection point = capability.project(origin, forward, position);
            if (point == null) continue;
            RadarCapability.RadarProjection motion = capability.project(Vec3.ZERO, forward, velocity);
            if (motion == null) continue;
            double speed = Math.hypot(motion.right(), motion.forward());
            if (speed < 1.0E-9D) continue;
            double dx = motion.right() / speed;
            double dy = -motion.forward() / speed;
            // Bright head at the projectile, fading tail opposite horizontal velocity.
            // Clip the six samples against both the rim and the scan sector.
            for (int i = 0; i < PROJECTILE_LINE_LENGTH; i++) {
                double x = point.right() * radius - dx * i;
                double y = -point.forward() * radius - dy * i;
                double distanceSq = x * x + y * y;
                if (distanceSq > radius * radius || -y < minCosine * Math.sqrt(distanceSq)) break;
                int px = cx + (int) Math.round(x);
                int py = cy + (int) Math.round(y);
                int color = ((255 - 36 * i) << 24) | 0xFFFFFF;
                graphics.fill(px, py, px + 1, py + 1, color);
            }
        }
    }

    private static Vec3 radarOrigin(Minecraft mc, float partialTick) {
        var chairPos = ChairPilotControl.activeChair();
        if (chairPos != null && mc.level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity chair) {
            WalkerCoreBlockEntity core = WalkerBodyFilter.findPilotedWalker(mc.level, chair);
            if (core != null) {
                Vec3 localCenter = Vec3.atCenterOf(core.getBlockPos());
                SubLevel hull = Sable.HELPER.getContaining(mc.level, core.getBlockPos());
                if (hull instanceof ClientSubLevel clientHull && !hull.isRemoved()) {
                    return clientHull.renderPose(partialTick).transformPosition(localCenter);
                }
                if (hull != null && !hull.isRemoved()) return hull.logicalPose().transformPosition(localCenter);
                return localCenter;
            }
        }
        return mc.player.position();
    }

    private static void drawFilledCircle(GuiGraphics graphics, int cx, int cy, double radius, int color) {
        int r = (int) Math.floor(radius);
        for (int dy = -r; dy <= r; dy++) {
            double span = radius * radius - (double) dy * (double) dy;
            if (span < 0.0D) {
                continue;
            }
            int half = (int) Math.floor(Math.sqrt(span));
            graphics.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
        }
    }

    private static void drawCircle(GuiGraphics graphics, int cx, int cy, double radius, int color) {
        int segments = Math.max(24, Math.min(96, (int) Math.ceil(radius * 3.0D)));
        double previousX = cx + radius;
        double previousY = cy;
        for (int i = 1; i <= segments; i++) {
            double angle = Math.PI * 2.0D * i / segments;
            double nextX = cx + Math.cos(angle) * radius;
            double nextY = cy + Math.sin(angle) * radius;
            drawLine(graphics, previousX, previousY, nextX, nextY, color);
            previousX = nextX;
            previousY = nextY;
        }
    }

    private static void drawLine(GuiGraphics graphics,
                                 double x0, double y0, double x1, double y1, int color) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        int steps = (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)));
        if (steps <= 0) {
            graphics.fill((int) Math.round(x0), (int) Math.round(y0),
                    (int) Math.round(x0) + 1, (int) Math.round(y0) + 1, color);
            return;
        }
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / (double) steps;
            int px = (int) Math.round(x0 + dx * t);
            int py = (int) Math.round(y0 + dy * t);
            graphics.fill(px, py, px + 1, py + 1, color);
        }
    }
}
