package com.combatwalkers.client;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.LavaMotorBlock;
import com.combatwalkers.content.LavaMotorBlockEntity;
import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import com.simibubi.create.content.kinetics.base.OrientedRotatingVisual;
import dev.engine_room.flywheel.lib.model.Models;
import dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

final class LavaMotorRenderer extends KineticBlockEntityRenderer<LavaMotorBlockEntity> {
    LavaMotorRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    // Create's creative motor helpers assume a six-way facing property.
    static void registerVisual(FMLClientSetupEvent event) {
        SimpleBlockEntityVisualizer.builder(ModRegistry.LAVA_MOTOR_BLOCK_ENTITY.get())
                .factory((context, motor, partialTick) -> new OrientedRotatingVisual<>(
                        context, motor, partialTick, Direction.SOUTH,
                        motor.getBlockState().getValue(LavaMotorBlock.FACING), Models.partial(AllPartialModels.SHAFT_HALF)))
                .apply();
    }

    @Override
    protected SuperByteBuffer getRotatedModel(LavaMotorBlockEntity motor, BlockState state) {
        return CachedBuffers.partialFacing(AllPartialModels.SHAFT_HALF, state, state.getValue(LavaMotorBlock.FACING));
    }
}
