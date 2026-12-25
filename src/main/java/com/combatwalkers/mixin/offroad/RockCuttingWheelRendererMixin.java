package com.combatwalkers.mixin.offroad;

import com.combatwalkers.client.OffroadMiningVisuals;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.ryanhcode.offroad.content.blocks.rock_cutting_wheel.RockCuttingWheelBlockEntity;
import dev.ryanhcode.offroad.index.OffroadPartialModels;
import dev.simulated_team.simulated.content.blocks.util.AbstractDirectionalAxisBlock;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cosmetically spins powered cutter wheels on walker arms. Offroad's static
 * wheel renderer only animates wheels inside a virtual contraption; our
 * powered hands stay on the walker structure and receive their angle from
 * {@code CombatWalkerMiningPayload}. Any wheel the client has no powered state
 * for falls through to Offroad's original renderer untouched.
 */
@Mixin(value = dev.ryanhcode.offroad.content.blocks.rock_cutting_wheel.RockCuttingWheelRenderer.class,
        remap = false)
public abstract class RockCuttingWheelRendererMixin {
    @Inject(method = "renderSafe", at = @At("HEAD"), cancellable = true, remap = false)
    private void cbw$renderPoweredWheel(RockCuttingWheelBlockEntity blockEntity, float partialTicks,
                                        PoseStack ms, MultiBufferSource buffer, int light, int overlay,
                                        CallbackInfo ci) {
        float angle = OffroadMiningVisuals.angleDegrees(blockEntity.getBlockPos(), partialTicks);
        if (Float.isNaN(angle)) {
            return;
        }
        BlockState state = blockEntity.getBlockState();
        Direction facing = state.getValue(BlockStateProperties.FACING);
        boolean alongFirst = state.getValue(AbstractDirectionalAxisBlock.AXIS_ALONG_FIRST_COORDINATE);
        SuperByteBuffer wheel = CachedBuffers.partial(OffroadPartialModels.ROCK_CUTTING_WHEEL_WHEEL, state);
        ms.pushPose();
        if ((facing.getAxis() == Direction.Axis.Z || facing.getAxis() == Direction.Axis.Y) ^ alongFirst) {
            wheel.rotateCentered(facing.getRotation()).rotateZCenteredDegrees(90.0F)
                    .translate(0.625D, 0.5D, 0.0D);
        } else {
            wheel.rotateCentered(facing.getRotation()).rotateXCenteredDegrees(90.0F)
                    .translate(0.0D, 0.5D, -0.625D);
        }
        wheel.rotateYCenteredDegrees(angle);
        wheel.light(light).renderInto(ms, buffer.getBuffer(RenderType.solid()));
        ms.popPose();
        ci.cancel();
    }
}
