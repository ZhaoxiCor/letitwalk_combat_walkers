package com.combatwalkers.mixin;

import com.combatwalkers.content.ChairFaceSignals;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateBaseMixin {
    @Inject(method = "getSignal", at = @At("RETURN"), cancellable = true)
    private void combatwalkers$faceSignal(BlockGetter view, BlockPos pos, Direction direction,
                                          CallbackInfoReturnable<Integer> cir) {
        if (view instanceof ServerLevel level) {
            int signal = ChairFaceSignals.signal(level, pos, direction);
            if (signal > cir.getReturnValue()) {
                cir.setReturnValue(signal);
            }
        }
    }
}
