package com.combatwalkers.client;

import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.iff.IffRelation;
import com.combatwalkers.missile.MissileLock;
import com.combatwalkers.missile.MissileSettings;
import com.combatwalkers.missile.MissileTargets;
import com.combatwalkers.missile.SubLevelContact;
import com.combatwalkers.network.SwitchMissileTargetPayload;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import dev.ryanhcode.sable.Sable;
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
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** Shares the pilot HUD's world projection, including camera rotation and zoom. */
public final class MissileTargetHud {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static long lastRadarLog = Long.MIN_VALUE;
    static final int GREEN = 0xFF45FF65;
    static final int RED = 0xFFFF4242;
    private static final float FRAME_SCALE = 0.60F;
    private static final int HALF_SIDE = 9;
    private static final int INNER_FRAME_INSET = 2;
    private static final float FRAME_HALF_SIZE = HALF_SIDE * FRAME_SCALE;
    private static final float DISTANCE_SCALE = 0.75F;
    private static final int ARROW_BASE = 16;
    private static final int MIN_TIP = 24;
    private static final int MAX_TIP = 50;
    private static final int NORMAL_INTERVAL = 5;
    private static final int FAR_INTERVAL = 10;
    private static final double FAR_DISTANCE_SQ = MissileSettings.DEFAULT_RANGE * MissileSettings.DEFAULT_RANGE;
    private record Square(double x, double y, boolean nearReticle) {}
    private record Candidate(int id, Square box, double screenDistanceSq, String name) {}
    private record Caption(Square box, String name, int color) {}
    private record LabelBounds(double x, double y, double width, double height) {
        boolean intersects(LabelBounds other) {
            return x < other.x + other.width + 2 && other.x < x + width + 2
                    && y < other.y + other.height + 2 && other.y < y + height + 2;
        }
    }
    private record Sight(long checkedAt, boolean occluded) {}
    private record LockAnimation(MissileLock lock, long receivedAt, double correction) {
        double ticks(long now, float partialTick) {
            if (lock.locked()) return MissileLock.LOCK_TICKS;
            double elapsed = Math.max(0L, now - receivedAt) + (double) partialTick;
            // Ease out packet jitter. When ahead, slow down or wait without moving backwards.
            double remaining = Math.max(0.0, 1.0 - elapsed / Math.max(4.0, correction));
            return Math.min(MissileLock.LOCK_TICKS - 1.0, lock.ticks() + elapsed + correction * remaining);
        }
    }
    private static final Map<Integer, LockAnimation> LOCKS = new HashMap<>();
    private static final Map<UUID, Sight> VISIBILITY = new HashMap<>();
    private static long lastPruneTick = Long.MIN_VALUE;
    @Nullable private static Integer markedId;

    private MissileTargetHud() {}

    static void clear() {
        markedId = null;
        LOCKS.clear();
        VISIBILITY.clear();
        lastPruneTick = Long.MIN_VALUE;
        lastRadarLog = Long.MIN_VALUE;
    }

    static void updateLocks(List<MissileLock> current) {
        var level = Minecraft.getInstance().level;
        if (level == null || current.isEmpty()) {
            LOCKS.clear();
            return;
        }
        long now = level.getGameTime();
        Map<Integer, LockAnimation> next = new HashMap<>();
        for (MissileLock lock : current) {
            LockAnimation previous = LOCKS.get(lock.entityId());
            double correction = 0.0;
            if (!lock.locked() && previous != null && now >= previous.receivedAt()
                    && lock.ticks() >= previous.lock().ticks()) {
                correction = previous.ticks(now, 0) - lock.ticks();
            }
            next.put(lock.entityId(), new LockAnimation(lock, now, correction));
        }
        LOCKS.clear();
        LOCKS.putAll(next);
    }

    static void switchTarget(BlockPos chair) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        if (!WalkerRadarHud.missileRadarActive() || markedId == null || markedId.equals(WalkerRadarHud.primaryId())
                || !WalkerRadarHud.relation(markedId).canLock()
                || WalkerRadarHud.missileLocks().stream().anyMatch(lock -> lock.entityId() == markedId && lock.locked())) {
            player.displayClientMessage(Component.translatable("message.letitwalk_combat_walkers.missile.no_target"), true);
            return;
        }
        PacketDistributor.sendToServer(new SwitchMissileTargetPayload(chair, markedId));
    }

    static void render(GuiGraphics graphics, float partialTick) {
        markedId = null;
        Minecraft mc = Minecraft.getInstance();
        if (!WalkerRadarHud.missileRadarActive() || mc.player == null || mc.level == null || mc.options.hideGui) return;
        int width = graphics.guiWidth(), height = graphics.guiHeight();
        long now = mc.level.getGameTime();
        if (now < lastPruneTick) VISIBILITY.clear();
        if (lastPruneTick == Long.MIN_VALUE || now < lastPruneTick || now - lastPruneTick >= 20) {
            VISIBILITY.values().removeIf(sight -> now - sight.checkedAt() >= FAR_INTERVAL);
            lastPruneTick = now;
        }
        Vec3 eye = mc.player.getEyePosition(partialTick);
        var ignoreWalker = CrosshairTarget.ignorePilotedWalker(mc, ChairPilotControl.activeChair());
        Integer primaryId = WalkerRadarHud.primaryId();
        Vec3 primaryPoint = null;
        Square primaryBox = null;
        String primaryName = "";
        List<Caption> secondary = new ArrayList<>();
        Candidate nearest = null;
        for (Entity entity : mc.level.entitiesForRendering()) {
            IffRelation relation = WalkerRadarHud.relation(entity.getId());
            if (relation == IffRelation.EXCLUDED || entity == mc.player || entity == mc.player.getVehicle() || entity.isRemoved()
                    || !entity.isAlive() || entity.isSpectator() || entity.isInvisibleTo(mc.player)
                    || MissileTargets.blacklisted(entity)) continue;
            Vec3 worldPoint = entity.getBoundingBox().getCenter()
                    .add(entity.getPosition(partialTick).subtract(entity.position()));
            boolean primary = primaryId != null && primaryId == entity.getId();
            if (primary) primaryPoint = worldPoint;
            Square box = project(worldPoint, width, height);
            if (box == null) continue;
            if (primary) primaryBox = box;
            boolean occluded = isOccluded(mc, entity.getUUID(), eye, worldPoint, null, ignoreWalker,
                    primary || box.nearReticle() || LOCKS.containsKey(entity.getId()));
            nearest = drawTarget(graphics, entity.getId(), box, "", primary, relation, occluded,
                    now, partialTick, width, height, nearest);
        }
        var container = SubLevelContainer.getContainer(mc.level);
        var contacts = WalkerRadarHud.subLevelContacts();
        boolean sample = lastRadarLog == Long.MIN_VALUE || now < lastRadarLog || now - lastRadarLog >= 100;
        int missing = 0, removed = 0, noPoint = 0, invalidBounds = 0, notProjected = 0, drawn = 0, dashed = 0;
        UUID firstMissing = null;
        Vec3 firstWorld = null;
        if (container != null) {
            for (SubLevelContact contact : contacts) {
                IffRelation relation = WalkerRadarHud.relation(contact.id());
                if (relation == IffRelation.EXCLUDED) continue;
                SubLevel sub = container.getSubLevel(contact.member());
                if (!(sub instanceof ClientSubLevel clientSub)) {
                    missing++;
                    if (firstMissing == null) firstMissing = contact.member();
                    continue;
                }
                if (sub.isRemoved()) {
                    removed++;
                    continue;
                }
                var pose = clientSub.renderPose(partialTick);
                Vec3 localCenter = SubLevelContact.localCenter(clientSub);
                if (sample) {
                    var bounds = clientSub.getPlot().getBoundingBox();
                    if (bounds == null || bounds.minX() > bounds.maxX() || bounds.minY() > bounds.maxY()
                            || bounds.minZ() > bounds.maxZ()) invalidBounds++;
                }
                Vec3 localPoint = contact.localPoint() != null ? contact.localPoint() : localCenter;
                if (localPoint == null) {
                    noPoint++;
                    continue;
                }
                Vec3 worldPoint = pose.transformPosition(localPoint);
                if (firstWorld == null) firstWorld = worldPoint;
                boolean primary = primaryId != null && primaryId == contact.id();
                if (primary) {
                    primaryPoint = worldPoint;
                    primaryName = contact.displayName();
                }
                Square box = project(worldPoint, width, height);
                if (box == null) {
                    notProjected++;
                    continue;
                }
                if (primary) primaryBox = box;
                Vec3 center = localCenter == null || localPoint.equals(localCenter)
                        ? worldPoint : pose.transformPosition(localCenter);
                boolean occluded = isOccluded(mc, contact.member(), eye, center, clientSub, ignoreWalker,
                        primary || box.nearReticle() || LOCKS.containsKey(contact.id()));
                var lock = LOCKS.get(contact.id());
                if (!primary && !contact.displayName().isEmpty() && lock != null && lock.lock().locked()) {
                    secondary.add(new Caption(box, contact.displayName(), WalkerRadarHud.color(relation)));
                }
                nearest = drawTarget(graphics, contact.id(), box, contact.displayName(), primary, relation, occluded,
                        now, partialTick, width, height, nearest);
                drawn++;
                if (occluded) dashed++;
            }
        }
        if (sample) {
            lastRadarLog = now;
            LOGGER.info("[SableRadar][render] pilot={} gen={} seq={} tick={} container={} localBodies={} "
                            + "contacts={} missing={} removed={} invalidBounds={} noPoint={} notProjected={} "
                            + "drawn={} dashed={} firstMissing={} sampleDistance={}",
                    mc.player.getGameProfile().getName(), ChairPilotControl.sessionGeneration(),
                    WalkerRadarHud.radarSequence(), now, container != null,
                    container == null ? 0 : container.getAllSubLevels().size(), contacts.size(), missing, removed,
                    invalidBounds, noPoint, notProjected, drawn, dashed, firstMissing,
                    firstWorld == null ? null : eye.distanceTo(firstWorld));
        }
        List<LabelBounds> labels = new ArrayList<>();
        if (primaryPoint != null) {
            int color = WalkerRadarHud.color(WalkerRadarHud.relation(primaryId));
            Component distance = Component.translatable("hud.letitwalk_combat_walkers.radar.range",
                    WalkerRadarHud.formatRange(eye.distanceTo(primaryPoint)));
            Component text = targetText(primaryName, distance, width);
            Vec3 look = mc.player.getViewVector(partialTick);
            if (!MissileTargets.inViewCone(eye, look, primaryPoint)) {
                Vec3 offset = primaryPoint.subtract(eye);
                double separation = Math.atan2(look.cross(offset).length(), look.dot(offset));
                drawBearing(graphics, primaryPoint, width, height, separation, text, color, labels);
            } else if (primaryBox != null) {
                drawBeside(graphics, primaryBox, text, color, labels);
            }
        }
        if (nearest != null) {
            markedId = nearest.id();
            int x = Math.clamp(Math.round(nearest.box().x() + FRAME_HALF_SIZE) + 2, 3, width - 4);
            int y = Math.clamp(Math.round(nearest.box().y() - FRAME_HALF_SIZE) - 2, 3, height - 4);
            int color = WalkerRadarHud.color(WalkerRadarHud.relation(markedId));
            drawStroke(graphics, x - 2, y + 2, x + 2, y - 2, color);
            if (!nearest.name().isEmpty()) {
                drawBeside(graphics, nearest.box(), targetText(nearest.name(), null, width), color, labels);
            }
        }
        for (Caption caption : secondary) {
            drawBeside(graphics, caption.box(), targetText(caption.name(), null, width), caption.color(), labels);
        }
    }

    private static Component targetText(String name, @Nullable Component distance, int width) {
        if (name.isEmpty()) return distance == null ? Component.empty() : distance;
        var font = Minecraft.getInstance().font;
        int available = (int) (Math.min(124, width * 0.42) / DISTANCE_SCALE);
        if (distance != null) available -= font.width(distance) + font.width("  ");
        if (font.width(name) > available) {
            name = font.plainSubstrByWidth(name, Math.max(0, available - font.width("…"))) + "…";
        }
        return distance == null ? Component.literal(name) : Component.literal(name + "  ").append(distance);
    }

    private static void drawBearing(GuiGraphics graphics, Vec3 point, int width, int height, double separation,
                                    Component text, int color, List<LabelBounds> labels) {
        double angle = CombatWalkerPilotHud.targetBearing(point.x, point.y, point.z, width, height);
        if (!Double.isFinite(angle)) return;
        // Bearing controls rotation. The 3D angle to the view axis controls length regardless of zoom.
        double edge = MissileTargets.HALF_ANGLE_RADIANS;
        double fraction = Math.clamp((separation - edge) / (Math.PI - edge), 0.0, 1.0);
        double tip = MIN_TIP + (MAX_TIP - MIN_TIP) * fraction;
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(width * 0.5, height * 0.5, 0);
        pose.mulPose(Axis.ZP.rotation((float) angle));
        drawStroke(graphics, ARROW_BASE, -2, tip, 0, color);
        drawStroke(graphics, ARROW_BASE, 2, tip, 0, color);
        drawStroke(graphics, ARROW_BASE, -2, ARROW_BASE, 2, color);
        pose.popPose();

        // Anchor the horizontal readout at the tip, clear of the arrow at every bearing.
        var font = Minecraft.getInstance().font;
        double halfWidth = font.width(text) * DISTANCE_SCALE * 0.5;
        double halfHeight = font.lineHeight * DISTANCE_SCALE * 0.5;
        double cos = Math.cos(angle), sin = Math.sin(angle);
        // Intersect the bearing with the text rectangle so the label follows turns continuously.
        double radius = tip + 3 + Math.min(halfWidth / Math.abs(cos), halfHeight / Math.abs(sin));
        double x = width * 0.5 + cos * radius - halfWidth;
        double y = height * 0.5 + sin * radius;
        drawLabel(graphics, text, x, y, color, labels);
    }

    private static void drawBeside(GuiGraphics graphics, Square box, Component text, int color, List<LabelBounds> labels) {
        double gap = FRAME_HALF_SIZE + 5;
        double width = Minecraft.getInstance().font.width(text) * DISTANCE_SCALE;
        double x = box.x() + gap;
        if (x + width > graphics.guiWidth()) x = box.x() - gap - width;
        drawLabel(graphics, text, x, box.y(), color, labels);
    }

    private static void drawLabel(GuiGraphics graphics, Component text, double x, double centerY, int color,
                                  List<LabelBounds> labels) {
        var font = Minecraft.getInstance().font;
        double height = font.lineHeight * DISTANCE_SCALE;
        double width = font.width(text) * DISTANCE_SCALE;
        x = Math.clamp(x, 0, Math.max(0, graphics.guiWidth() - width));
        double top = Math.clamp(centerY - height * 0.5, 0, Math.max(0, graphics.guiHeight() - height));
        // Primary and next-target labels take precedence when several locks project to the same spot.
        LabelBounds bounds = new LabelBounds(x, top, width, height);
        for (int i = 1; overlaps(bounds, labels); i++) {
            if (i > 6) return; // Hide crowded secondary labels before they drift far from their target.
            double offset = (i % 2 == 1 ? 1 : -1) * ((i + 1) / 2) * (height + 2);
            bounds = new LabelBounds(x, Math.clamp(top + offset, 0, Math.max(0, graphics.guiHeight() - height)), width, height);
        }
        labels.add(bounds);
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(bounds.x(), bounds.y(), 0);
        pose.scale(DISTANCE_SCALE, DISTANCE_SCALE, 1);
        graphics.drawString(font, text, 0, 0, color, false);
        pose.popPose();
    }

    private static boolean overlaps(LabelBounds bounds, List<LabelBounds> labels) {
        for (LabelBounds other : labels) if (bounds.intersects(other)) return true;
        return false;
    }

    private static void drawStroke(GuiGraphics graphics, double x, double y, double endX, double endY, int color) {
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.mulPose(Axis.ZP.rotation((float) Math.atan2(endY - y, endX - x)));
        pose.translate(0, -0.5, 0);
        pose.scale((float) Math.hypot(endX - x, endY - y), 1, 1);
        graphics.fill(0, 0, 1, 1, color);
        pose.popPose();
    }

    @Nullable
    private static Candidate drawTarget(GuiGraphics graphics, int id, Square box, String name,
                                        boolean primary, IffRelation relation, boolean occluded,
                                        long now, float partialTick,
                                        int width, int height, @Nullable Candidate best) {
        LockAnimation animation = LOCKS.get(id);
        boolean locked = animation != null && animation.lock().locked();
        int color = WalkerRadarHud.color(relation);
        drawFrame(graphics, box.x(), box.y(), color, HALF_SIDE, false, occluded);
        if (primary) {
            drawFrame(graphics, box.x(), box.y(), color, HALF_SIDE - INNER_FRAME_INSET, false, occluded);
        }
        double dx = box.x() - width * 0.5, dy = box.y() - height * 0.5;
        if (relation.canLock() && animation != null) {
            double t = animation.ticks(now, partialTick) / MissileLock.LOCK_TICKS;
            drawFrame(graphics, width * 0.5 + dx * t, height * 0.5 + dy * t,
                    locked ? RED : color, HALF_SIDE, true, locked && !animation.lock().loaded());
        }
        if (occluded || primary || !relation.canLock() || locked) return best;
        double distanceSq = dx * dx + dy * dy;
        if (best == null || distanceSq < best.screenDistanceSq()
                || (distanceSq == best.screenDistanceSq() && id < best.id())) {
            return new Candidate(id, box, distanceSq, name);
        }
        return best;
    }

    private static boolean isOccluded(Minecraft mc, UUID key, Vec3 eye, Vec3 target, @Nullable SubLevel member,
                                      @Nullable Predicate<SubLevel> ignoreWalker, boolean priority) {
        long now = mc.level.getGameTime();
        Sight cached = VISIBILITY.get(key);
        if (cached != null) {
            int interval = priority ? 1
                    : eye.distanceToSqr(target) > FAR_DISTANCE_SQ ? FAR_INTERVAL : NORMAL_INTERVAL;
            // Stagger background rays across ticks, even when a crowd first appears together.
            long due = now - Math.floorMod(now - key.hashCode(), interval);
            if (cached.checkedAt() >= due && cached.checkedAt() <= now) return cached.occluded();
        }
        var context = new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player);
        if (ignoreWalker != null && context instanceof ClipContextExtension extension) {
            extension.sable$setSubLevelIgnoring(ignoreWalker);
        }
        var hit = mc.level.clip(context);
        // A ray to the middle of a solid structure normally meets its own surface first.
        boolean blocked = hit.getType() == HitResult.Type.BLOCK
                && (member == null || Sable.HELPER.getContaining(mc.level, hit.getBlockPos()) != member)
                && WalkerBodyFilter.toWorldHit(mc.level, hit).getLocation().distanceToSqr(eye)
                        < target.distanceToSqr(eye) - 0.001;
        VISIBILITY.put(key, new Sight(now, blocked));
        return blocked;
    }

    @Nullable
    private static Square project(Vec3 point, int width, int height) {
        double[] center = CombatWalkerPilotHud.projectToGui(point.x, point.y, point.z, width, height);
        if (center == null || center[0] < -FRAME_HALF_SIZE || center[1] < -FRAME_HALF_SIZE
                || center[0] > width + FRAME_HALF_SIZE || center[1] > height + FRAME_HALF_SIZE) return null;
        double dx = center[0] - width * 0.5, dy = center[1] - height * 0.5;
        double radius = Math.max(12.0, Math.min(width, height) * 0.05);
        return new Square(center[0], center[1], dx * dx + dy * dy <= radius * radius);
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
