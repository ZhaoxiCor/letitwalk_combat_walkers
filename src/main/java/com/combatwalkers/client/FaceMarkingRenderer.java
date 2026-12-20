package com.combatwalkers.client;

import com.combatwalkers.content.FaceRef;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.List;

/**
 * Renders the selected key's configured faces directly on the marked block faces in
 * world space, following Sable sub-level render poses. The face currently aimed at by
 * the crosshair is highlighted so right-click-to-remove is obvious.
 */
public final class FaceMarkingRenderer {
    private static final int COLOR_FACE = 0xFFFFB03C;
    private static final int COLOR_AIMED = 0xFF7CFF7C;

    private FaceMarkingRenderer() {
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (!FaceMarkingClient.isActive() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        List<FaceRef> faces = ChairKeymap.getFaces(FaceMarkingClient.markingKey());
        if (faces.isEmpty()) {
            return;
        }
        FaceRef aimed = FaceMarkingClient.aimedFace(mc);
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 camera = event.getCamera().getPosition();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.lines());
        for (FaceRef face : faces) {
            SubLevel sub = Sable.HELPER.getContaining(mc.level, face.pos());
            if (sub == null || sub.isRemoved()) {
                continue;
            }
            Pose3dc pose = sub instanceof ClientSubLevel clientSub
                    ? clientSub.renderPose(partialTick) : sub.logicalPose();
            boolean isAimed = face.equals(aimed);
            renderFace(poseStack, consumer, pose, camera, face, isAimed);
        }
        bufferSource.endBatch(RenderType.lines());
    }

    private static void renderFace(PoseStack poseStack, VertexConsumer consumer, Pose3dc pose,
                                   Vec3 camera, FaceRef face, boolean aimed) {
        BlockPos pos = face.pos();
        Direction direction = face.face();
        Vec3 center = Vec3.atCenterOf(pos);
        Vec3 normal = Vec3.atLowerCornerOf(direction.getNormal());
        Vec3 tangentAxis = direction.getAxis() == Direction.Axis.X
                ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
        Vec3 shifted = center.add(normal.scale(0.505));
        int color = aimed ? COLOR_AIMED : COLOR_FACE;
        drawSquare(poseStack, consumer, pose, camera, shifted, normal, tangentAxis, 0.45, color);
        if (aimed) {
            drawSquare(poseStack, consumer, pose, camera, shifted.add(normal.scale(0.002)), normal,
                    tangentAxis, 0.32, color);
        }
    }

    private static void drawSquare(PoseStack poseStack, VertexConsumer consumer, Pose3dc pose,
                                   Vec3 camera, Vec3 center, Vec3 normal, Vec3 tangentAxis,
                                   double halfSize, int color) {
        Vec3 tangent = tangentAxis.scale(halfSize);
        Vec3 bitangent = normal.cross(tangent);
        Vec3[] local = new Vec3[]{
                center.subtract(tangent).subtract(bitangent),
                center.add(tangent).subtract(bitangent),
                center.add(tangent).add(bitangent),
                center.subtract(tangent).add(bitangent)
        };
        Vec3[] world = new Vec3[4];
        for (int i = 0; i < 4; i++) {
            world[i] = pose.transformPosition(local[i]).subtract(camera);
        }
        for (int i = 0; i < 4; i++) {
            line(poseStack, consumer, world[i], world[(i + 1) % 4], color);
        }
    }

    private static void line(PoseStack poseStack, VertexConsumer consumer, Vec3 from, Vec3 to, int argb) {
        Vec3 delta = to.subtract(from);
        if (delta.lengthSqr() < 1.0E-12) {
            return;
        }
        Vec3 dir = delta.normalize();
        Matrix4f matrix = poseStack.last().pose();
        int r = argb >> 16 & 255;
        int g = argb >> 8 & 255;
        int b = argb & 255;
        consumer.addVertex(matrix, (float) from.x, (float) from.y, (float) from.z)
                .setColor(r, g, b, 255)
                .setNormal((float) dir.x, (float) dir.y, (float) dir.z);
        consumer.addVertex(matrix, (float) to.x, (float) to.y, (float) to.z)
                .setColor(r, g, b, 255)
                .setNormal((float) dir.x, (float) dir.y, (float) dir.z);
    }
}
