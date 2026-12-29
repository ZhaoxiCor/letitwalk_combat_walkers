package com.combatwalkers.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.List;

/**
 * Draws the mining laser / surface miner beam(s) in world space: yellow for
 * the mining laser, blue for the surface miner. Rendered after entities with
 * the vanilla line render type, using a bright core plus a slightly darker
 * parallel outline so the beam reads clearly at range.
 */
@OnlyIn(Dist.CLIENT)
public final class CombatWalkerMinerRenderer {
    private CombatWalkerMinerRenderer() {
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        List<CombatWalkerMinerVisuals.Beam> beams = CombatWalkerMinerVisuals.activeBeams();
        if (beams.isEmpty()) {
            return;
        }
        Vec3 camera = event.getCamera().getPosition();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource bufferSource = minecraft.renderBuffers().bufferSource();
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.lines());
        Matrix4f matrix = poseStack.last().pose();
        for (CombatWalkerMinerVisuals.Beam beam : beams) {
            Vec3 from = beam.origin();
            for (BlockPos target : beam.targets()) {
                drawBeam(matrix, consumer, camera, from, Vec3.atCenterOf(target), beam.blue());
            }
        }
        bufferSource.endBatch(RenderType.lines());
    }

    private static void drawBeam(Matrix4f matrix, VertexConsumer consumer, Vec3 camera,
                                 Vec3 from, Vec3 to, boolean blue) {
        Vec3 delta = to.subtract(from);
        if (delta.lengthSqr() < 1.0E-8D) {
            return;
        }
        Vec3 direction = delta.normalize();
        Vec3 side = direction.cross(new Vec3(0.0D, 1.0D, 0.0D));
        if (side.lengthSqr() < 1.0E-6D) {
            side = direction.cross(new Vec3(1.0D, 0.0D, 0.0D));
        }
        side = side.normalize();
        Vec3 up = direction.cross(side).normalize();
        int coreR = blue ? 120 : 255;
        int coreG = blue ? 214 : 238;
        int coreB = blue ? 255 : 92;
        int edgeR = blue ? 42 : 255;
        int edgeG = blue ? 144 : 191;
        int edgeB = blue ? 255 : 28;
        double width = 0.022D;
        // Core line and four parallel edge lines make a visible ~3-pixel beam.
        drawLine(matrix, consumer, camera, from, to, side, up, 0.0D, 0.0D, direction,
                coreR, coreG, coreB, 255);
        for (double[] offset : new double[][]{
                {width, 0.0D}, {-width, 0.0D}, {0.0D, width}, {0.0D, -width}}) {
            drawLine(matrix, consumer, camera, from, to, side, up, offset[0], offset[1], direction,
                    edgeR, edgeG, edgeB, 255);
        }
    }

    private static void drawLine(Matrix4f matrix, VertexConsumer consumer, Vec3 camera,
                                 Vec3 from, Vec3 to, Vec3 side, Vec3 up,
                                 double sideOffset, double upOffset, Vec3 direction,
                                 int r, int g, int b, int a) {
        Vec3 offset = side.scale(sideOffset).add(up.scale(upOffset));
        Vec3 start = from.add(offset).subtract(camera);
        Vec3 end = to.add(offset).subtract(camera);
        consumer.addVertex(matrix, (float) start.x, (float) start.y, (float) start.z)
                .setColor(r, g, b, a)
                .setNormal((float) direction.x, (float) direction.y, (float) direction.z);
        consumer.addVertex(matrix, (float) end.x, (float) end.y, (float) end.z)
                .setColor(r, g, b, a)
                .setNormal((float) direction.x, (float) direction.y, (float) direction.z);
    }
}
