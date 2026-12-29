package com.combatwalkers.client;

import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.missile.MissileLock;
import com.combatwalkers.missile.MissileTargets;
import com.combatwalkers.missile.SubLevelContact;
import com.combatwalkers.network.SwitchMissileTargetPayload;
import com.mojang.math.Axis;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/** Shares the pilot HUD's world projection, including camera rotation and zoom. */
public final class MissileTargetHud {
    private static final int GREEN = 0xFF45FF65;
    private static final int BLUE = 0xFF459AFF;
    private static final int RED = 0xFFFF4242;
    private static final float FRAME_SCALE = 0.60F;
    private static final int HALF_SIDE = 9;
    private static final int INNER_FRAME_INSET = 2;
    private static final float FRAME_HALF_SIZE = HALF_SIDE * FRAME_SCALE;
    private static final float DISTANCE_SCALE = 0.75F;
    private static final int ARROW_TIP = 50;
    private record Square(double x, double y) {}
    private record Candidate(int id, Square box, double screenDistanceSq) {}
    private static final Map<Integer, Boolean> VISIBILITY = new HashMap<>();
    private static long visibilityTick = Long.MIN_VALUE;
    @Nullable private static Integer markedId;

    private MissileTargetHud() {}

    static void clear() {
        markedId = null;
        VISIBILITY.clear();
        visibilityTick = Long.MIN_VALUE;
    }

    static void switchTarget(BlockPos chair) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        if (!WalkerRadarHud.isActive() || markedId == null || markedId.equals(WalkerRadarHud.primaryId())
                || WalkerRadarHud.isFriendly(markedId)
                || WalkerRadarHud.missileLocks().stream().anyMatch(lock -> lock.entityId() == markedId && lock.locked())) {
            player.displayClientMessage(Component.translatable("message.letitwalk_combat_walkers.missile.no_target"), true);
            return;
        }
        PacketDistributor.sendToServer(new SwitchMissileTargetPayload(chair, markedId));
    }

    static void render(GuiGraphics graphics, float partialTick) {
        markedId = null;
        Minecraft mc = Minecraft.getInstance();
        if (!WalkerRadarHud.isActive() || mc.player == null || mc.level == null || mc.options.hideGui) return;
        int width = graphics.guiWidth(), height = graphics.guiHeight();
        long now = mc.level.getGameTime();
        if (now != visibilityTick) {
            VISIBILITY.clear();
            visibilityTick = now;
        }
        Map<Integer, MissileLock> locks = new HashMap<>();
        for (MissileLock lock : WalkerRadarHud.missileLocks()) locks.put(lock.entityId(), lock);
        var ignoreWalker = CrosshairTarget.ignorePilotedWalker(mc, ChairPilotControl.activeChair());
        Integer primaryId = WalkerRadarHud.primaryId();
        Vec3 primaryPoint = null;
        Square primaryBox = null;
        Candidate nearest = null;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity == mc.player || entity == mc.player.getVehicle() || entity.isRemoved()
                    || !entity.isAlive() || entity.isSpectator() || entity.isInvisibleTo(mc.player)
                    || MissileTargets.blacklisted(entity)) continue;
            AABB bounds = entity.getBoundingBox().move(entity.getPosition(partialTick).subtract(entity.position()));
            Vec3 worldPoint = bounds.getCenter();
            boolean primary = primaryId != null && primaryId == entity.getId();
            if (primary) primaryPoint = worldPoint;
            Square box = project(worldPoint, width, height);
            if (box == null || !visible(mc, entity, ignoreWalker)) continue;
            if (primary) primaryBox = box;
            nearest = drawTarget(graphics, entity.getId(), box, primary, WalkerRadarHud.isFriendly(entity),
                    locks, partialTick, width, height, nearest);
        }
        var container = SubLevelContainer.getContainer(mc.level);
        if (container != null) {
            for (SubLevelContact contact : WalkerRadarHud.subLevelContacts()) {
                SubLevel sub = container.getSubLevel(contact.member());
                if (!(sub instanceof ClientSubLevel clientSub) || sub.isRemoved()) continue;
                Vec3 worldPoint = clientSub.renderPose(partialTick).transformPosition(contact.localPoint());
                boolean primary = primaryId != null && primaryId == contact.id();
                if (primary) primaryPoint = worldPoint;
                Square box = project(worldPoint, width, height);
                if (box == null) continue;
                if (primary) primaryBox = box;
                nearest = drawTarget(graphics, contact.id(), box, primary, WalkerRadarHud.isFriendly(contact.id()),
                        locks, partialTick, width, height, nearest);
            }
        }
        if (primaryPoint != null) {
            Vec3 eye = mc.player.getEyePosition(partialTick);
            Component distance = Component.translatable("hud.letitwalk_combat_walkers.radar.range",
                    WalkerRadarHud.formatRange(eye.distanceTo(primaryPoint)));
            if (!MissileTargets.inViewCone(eye, mc.player.getViewVector(partialTick), primaryPoint)) {
                drawBearing(graphics, primaryPoint, width, height, distance);
            } else if (primaryBox != null) {
                MissileLock lock = locks.get(primaryId);
                int color = lock != null && lock.locked() ? RED : GREEN;
                double gap = FRAME_HALF_SIZE + 3;
                double textWidth = mc.font.width(distance) * DISTANCE_SCALE;
                double x = primaryBox.x() + gap;
                if (x + textWidth > width) x = primaryBox.x() - gap - textWidth;
                drawDistance(graphics, distance, x, primaryBox.y(), color);
            }
        }
        if (nearest != null) {
            markedId = nearest.id();
            int x = Math.clamp(Math.round(nearest.box().x() + FRAME_HALF_SIZE) + 2, 3, width - 4);
            int y = Math.clamp(Math.round(nearest.box().y() - FRAME_HALF_SIZE) - 2, 3, height - 4);
            drawStroke(graphics, x - 2, y + 2, x + 2, y - 2);
        }
    }

    private static void drawBearing(GuiGraphics graphics, Vec3 point, int width, int height, Component distance) {
        double angle = CombatWalkerPilotHud.targetBearing(point.x, point.y, point.z, width, height);
        if (!Double.isFinite(angle)) return;
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(width * 0.5, height * 0.5, 0);
        pose.mulPose(Axis.ZP.rotation((float) angle));
        drawStroke(graphics, 16, -2, ARROW_TIP, 0);
        drawStroke(graphics, 16, 2, ARROW_TIP, 0);
        drawStroke(graphics, 16, -2, 16, 2);
        pose.popPose();

        // Anchor the horizontal readout at the tip, clear of the arrow at every bearing.
        var font = Minecraft.getInstance().font;
        double halfWidth = font.width(distance) * DISTANCE_SCALE * 0.5;
        double halfHeight = font.lineHeight * DISTANCE_SCALE * 0.5;
        double x = width * 0.5 + Math.cos(angle) * (ARROW_TIP + 2 + halfWidth) - halfWidth;
        double y = height * 0.5 + Math.sin(angle) * (ARROW_TIP + 2 + halfHeight);
        drawDistance(graphics, distance, x, y, GREEN);
    }

    private static void drawDistance(GuiGraphics graphics, Component text, double x, double centerY, int color) {
        var font = Minecraft.getInstance().font;
        double height = font.lineHeight * DISTANCE_SCALE;
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(Math.clamp(x, 0, graphics.guiWidth() - font.width(text) * DISTANCE_SCALE),
                Math.clamp(centerY - height * 0.5, 0, graphics.guiHeight() - height), 0);
        pose.scale(DISTANCE_SCALE, DISTANCE_SCALE, 1);
        graphics.drawString(font, text, 0, 0, color, false);
        pose.popPose();
    }

    private static void drawStroke(GuiGraphics graphics, double x, double y, double endX, double endY) {
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.mulPose(Axis.ZP.rotation((float) Math.atan2(endY - y, endX - x)));
        pose.translate(0, -0.5, 0);
        pose.scale((float) Math.hypot(endX - x, endY - y), 1, 1);
        graphics.fill(0, 0, 1, 1, GREEN);
        pose.popPose();
    }

    @Nullable
    private static Candidate drawTarget(GuiGraphics graphics, int id, Square box,
                                        boolean primary, boolean friendly,
                                        Map<Integer, MissileLock> locks, float partialTick,
                                        int width, int height, @Nullable Candidate best) {
        MissileLock lock = locks.get(id);
        boolean locked = lock != null && lock.locked();
        int color = friendly ? BLUE : locked ? RED : GREEN;
        drawFrame(graphics, box.x(), box.y(), color, HALF_SIDE, false, false);
        if (primary) {
            drawFrame(graphics, box.x(), box.y(), color, HALF_SIDE - INNER_FRAME_INSET, false, false);
        }
        double dx = box.x() - width * 0.5, dy = box.y() - height * 0.5;
        if (!friendly && lock != null) {
            double t = Math.min(1.0, (lock.ticks() + partialTick) / MissileLock.LOCK_TICKS);
            drawFrame(graphics, width * 0.5 + dx * t, height * 0.5 + dy * t,
                    color, HALF_SIDE, true, locked && !lock.loaded());
        }
        if (primary || friendly || locked) return best;
        double distanceSq = dx * dx + dy * dy;
        if (best == null || distanceSq < best.screenDistanceSq()
                || (distanceSq == best.screenDistanceSq() && id < best.id())) {
            return new Candidate(id, box, distanceSq);
        }
        return best;
    }

    private static boolean visible(Minecraft mc, Entity entity, @Nullable Predicate<SubLevel> ignoreWalker) {
        Boolean cached = VISIBILITY.get(entity.getId());
        if (cached != null) return cached;
        var eye = mc.player.getEyePosition();
        var target = entity.getBoundingBox().getCenter();
        var context = new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player);
        if (ignoreWalker != null && context instanceof ClipContextExtension extension) {
            extension.sable$setSubLevelIgnoring(ignoreWalker);
        }
        var hit = WalkerBodyFilter.toWorldHit(mc.level, mc.level.clip(context));
        boolean visible = hit.getType() != HitResult.Type.BLOCK
                || hit.getLocation().distanceToSqr(eye) >= target.distanceToSqr(eye) - 0.001;
        VISIBILITY.put(entity.getId(), visible);
        return visible;
    }

    @Nullable
    private static Square project(Vec3 point, int width, int height) {
        double[] center = CombatWalkerPilotHud.projectToGui(point.x, point.y, point.z, width, height);
        if (center == null || center[0] < -FRAME_HALF_SIZE || center[1] < -FRAME_HALF_SIZE
                || center[0] > width + FRAME_HALF_SIZE || center[1] > height + FRAME_HALF_SIZE) return null;
        return new Square(center[0], center[1]);
    }

    private static void drawFrame(GuiGraphics graphics, double x, double y, int color,
                                  int half, boolean diamond, boolean dashed) {
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        if (diamond) pose.mulPose(Axis.ZP.rotationDegrees(45));
        pose.scale(FRAME_SCALE, FRAME_SCALE, 1.0F);
        // Keep thin strokes visible even at GUI scale 1.
        int stroke = Minecraft.getInstance().getWindow().getGuiScale() * FRAME_SCALE < 1.0 ? 2 : 1;
        int length = dashed ? 3 : 2 * half;
        for (int i = -half; i < half; i += 2 * length) {
            int end = Math.min(i + length, half);
            graphics.fill(i, -half, end, -half + stroke, color);
            graphics.fill(i, half - stroke, end, half, color);
            graphics.fill(-half, i, -half + stroke, end, color);
            graphics.fill(half - stroke, i, half, end, color);
        }
        pose.popPose();
    }
}
