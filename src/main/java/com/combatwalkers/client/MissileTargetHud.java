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
    private static final int RED = 0xFFFF4242;
    private static final float FRAME_SCALE = 0.60F;
    private static final int HALF_SIDE = 9;
    private static final float FRAME_HALF_SIZE = HALF_SIDE * FRAME_SCALE;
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
        if (!WalkerRadarHud.isActive() || markedId == null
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
        Candidate nearest = null;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity == mc.player || entity == mc.player.getVehicle() || entity.isRemoved()
                    || !entity.isAlive() || entity.isSpectator() || entity.isInvisibleTo(mc.player)
                    || MissileTargets.blacklisted(entity)) continue;
            AABB bounds = entity.getBoundingBox().move(entity.getPosition(partialTick).subtract(entity.position()));
            Vec3 worldPoint = bounds.getCenter();
            Square box = project(worldPoint, width, height);
            if (box == null || !visible(mc, entity, ignoreWalker)) continue;
            nearest = drawTarget(graphics, entity.getId(), box, locks, partialTick, width, height, nearest);
        }
        var container = SubLevelContainer.getContainer(mc.level);
        if (container != null) {
            for (SubLevelContact contact : WalkerRadarHud.subLevelContacts()) {
                SubLevel sub = container.getSubLevel(contact.member());
                if (!(sub instanceof ClientSubLevel clientSub) || sub.isRemoved()) continue;
                Vec3 worldPoint = clientSub.renderPose(partialTick).transformPosition(contact.localPoint());
                Square box = project(worldPoint, width, height);
                if (box == null) continue;
                nearest = drawTarget(graphics, contact.id(), box, locks, partialTick, width, height, nearest);
            }
        }
        if (nearest != null) {
            markedId = nearest.id();
            int x = Math.clamp(Math.round(nearest.box().x() + FRAME_HALF_SIZE) + 2, 3, width - 4);
            int y = Math.clamp(Math.round(nearest.box().y() - FRAME_HALF_SIZE) - 2, 3, height - 4);
            graphics.fill(x - 2, y - 1, x + 3, y + 2, GREEN);
            graphics.fill(x - 1, y - 2, x + 2, y + 3, GREEN);
        }
    }

    /** Every green frame competes for the marker using its center in this render pass. */
    @Nullable
    private static Candidate drawTarget(GuiGraphics graphics, int id, Square box,
                                        Map<Integer, MissileLock> locks, float partialTick,
                                        int width, int height, @Nullable Candidate best) {
        MissileLock lock = locks.get(id);
        boolean locked = lock != null && lock.locked();
        int color = locked ? RED : GREEN;
        drawFrame(graphics, box.x(), box.y(), color, false, false);
        double dx = box.x() - width * 0.5, dy = box.y() - height * 0.5;
        if (lock != null) {
            double t = Math.min(1.0, (lock.ticks() + partialTick) / MissileLock.LOCK_TICKS);
            drawFrame(graphics, width * 0.5 + dx * t, height * 0.5 + dy * t,
                    color, true, locked && !lock.loaded());
        }
        if (locked) return best;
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
                                  boolean diamond, boolean dashed) {
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        if (diamond) pose.mulPose(Axis.ZP.rotationDegrees(45));
        pose.scale(FRAME_SCALE, FRAME_SCALE, 1.0F);
        // Keep thin strokes visible even at GUI scale 1.
        int stroke = Minecraft.getInstance().getWindow().getGuiScale() * FRAME_SCALE < 1.0 ? 2 : 1;
        int half = HALF_SIDE;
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
