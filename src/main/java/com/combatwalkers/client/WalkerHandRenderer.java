package com.combatwalkers.client;

import com.combatwalkers.content.WalkerHandBlock;
import com.combatwalkers.content.WalkerHandBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Renders the walker hand as an articulated metal fist. The block's FACING is
 * the hand's outward/aim axis (canonical model forward is +Z / south). Four
 * fingers and the thumb are hinged around their knuckle pivots and curl into
 * the clenched fist as {@code open} goes to 0; setting the block's OPEN state
 * extends them for the future weapon-grabbing animation.
 */
public class WalkerHandRenderer implements BlockEntityRenderer<WalkerHandBlockEntity> {
    // Model-space hinge centres, in sixteenths of a block.
    private static final float[] FINGER_X = {3.0F, 6.0F, 9.0F, 12.0F};
    private static final float PROX_PIVOT_Y = 8.0F;
    private static final float PROX_PIVOT_Z = 9.0F;
    private static final float DIST_PIVOT_Y = 8.0F;
    private static final float DIST_PIVOT_Z = 13.0F;
    private static final float FINGER_PROX_CLOSED = (float) Math.toRadians(55.0D);
    private static final float FINGER_DIST_CLOSED = (float) Math.toRadians(75.0D);
    private static final float THUMB_PIVOT_X = 12.0F;
    private static final float THUMB_PIVOT_Y = 11.0F;
    private static final float THUMB_PROX_PIVOT_Z = 9.0F;
    private static final float THUMB_DIST_PIVOT_Z = 13.0F;
    private static final float THUMB_PROX_CLOSED = (float) Math.toRadians(-75.0D);
    private static final float THUMB_DIST_CLOSED = (float) Math.toRadians(-45.0D);

    @Override
    public void render(WalkerHandBlockEntity be, float partialTick, PoseStack ps, MultiBufferSource buffers,
                       int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!(state.getBlock() instanceof WalkerHandBlock)) {
            return;
        }
        Direction facing = state.getValue(WalkerHandBlock.FACING);
        Direction outward = state.getValue(WalkerHandBlock.OUTWARD);
        float open = Math.max(0.0F, Math.min(1.0F, be.open(partialTick)));
        float closed = 1.0F - open;

        ps.pushPose();
        ps.translate(0.5F, 0.5F, 0.5F);
        ps.mulPose(orientation(facing, outward));
        ps.translate(-0.5F, -0.5F, -0.5F);

        WalkerHandModels.draw(ps, buffers, light, overlay, WalkerHandModels.PALM);

        ItemStack heldWeapon = be.heldWeapon();
        if (!heldWeapon.isEmpty()) {
            ps.pushPose();
            // Item model geometry uses +Z as muzzle and is centred on x = 0.5;
            // align grip with the palm centre and extend the muzzle forward.
            ps.translate(0.0F, 0.16F, 0.30F);
            Minecraft.getInstance().getItemRenderer().renderStatic(heldWeapon, ItemDisplayContext.NONE,
                    light, overlay, ps, buffers, be.getLevel(), 0);
            ps.popPose();
        }

        for (float cx : FINGER_X) {
            ps.pushPose();
            ps.translate((cx - 8.0F) / 16.0F, 0.0F, 0.0F);
            rotateAround(ps, 'x', 8.0F, PROX_PIVOT_Y, PROX_PIVOT_Z, FINGER_PROX_CLOSED * closed);
            WalkerHandModels.draw(ps, buffers, light, overlay, WalkerHandModels.FINGER_PROX);
            ps.pushPose();
            rotateAround(ps, 'x', 8.0F, DIST_PIVOT_Y, DIST_PIVOT_Z, FINGER_DIST_CLOSED * closed);
            WalkerHandModels.draw(ps, buffers, light, overlay, WalkerHandModels.FINGER_DIST);
            ps.popPose();
            ps.popPose();
        }

        ps.pushPose();
        rotateAround(ps, 'y', THUMB_PIVOT_X, THUMB_PIVOT_Y, THUMB_PROX_PIVOT_Z, THUMB_PROX_CLOSED * closed);
        WalkerHandModels.draw(ps, buffers, light, overlay, WalkerHandModels.THUMB_PROX);
        ps.pushPose();
        rotateAround(ps, 'y', THUMB_PIVOT_X, THUMB_PIVOT_Y, THUMB_DIST_PIVOT_Z, THUMB_DIST_CLOSED * closed);
        WalkerHandModels.draw(ps, buffers, light, overlay, WalkerHandModels.THUMB_DIST);
        ps.popPose();
        ps.popPose();

        ps.popPose();
    }

    private static void rotateAround(PoseStack ps, char axis, float px, float py, float pz, float angle) {
        ps.translate(px / 16.0F, py / 16.0F, pz / 16.0F);
        if (axis == 'x') {
            ps.mulPose(new Quaternionf().rotationX(angle));
        } else {
            ps.mulPose(new Quaternionf().rotationY(angle));
        }
        ps.translate(-px / 16.0F, -py / 16.0F, -pz / 16.0F);
    }

    /**
     * Maps the canonical +Z aim axis onto FACING and the canonical +Y dorsal
     * (back-of-hand) side onto OUTWARD, so the palm faces the walker's inside.
     * OUTWARD is projected perpendicular to the aim axis; if the arm points
     * directly sideways, a stable fallback reference is used.
     */
    private static Quaternionf orientation(Direction facing, Direction outward) {
        Vector3f aim = new Vector3f(facing.getStepX(), facing.getStepY(), facing.getStepZ()).normalize();
        Vector3f back = new Vector3f(outward.getStepX(), outward.getStepY(), outward.getStepZ());
        back.fma(-back.dot(aim), aim);
        if (back.lengthSquared() < 1.0E-4F) {
            Vector3f upHint = Math.abs(aim.y) > 0.5F
                    ? new Vector3f(0.0F, 0.0F, 1.0F)
                    : new Vector3f(0.0F, 1.0F, 0.0F);
            back.set(upHint).fma(-upHint.dot(aim), aim);
            if (back.lengthSquared() < 1.0E-4F) {
                back.set(0.0F, 1.0F, 0.0F);
            }
        }
        back.normalize();
        Vector3f x = new Vector3f(back).cross(aim).normalize();
        return new Quaternionf().setFromNormalized(new Matrix3f(x, back, aim));
    }
}
