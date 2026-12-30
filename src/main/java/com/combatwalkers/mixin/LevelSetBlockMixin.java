package com.combatwalkers.mixin;

import com.combatwalkers.content.CombatWalkerBlockGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Generic block-change guard: every Level-level block mutation (direct
 * {@code setBlock}, {@code removeBlock}, {@code destroyBlock}, Sable's
 * {@code EmbeddedPlotLevelAccessor} and mods that funnel through
 * {@code Level.setBlock}) passes through here. See
 * {@link CombatWalkerBlockGuard} for the rules.
 */
@Mixin(Level.class)
public abstract class LevelSetBlockMixin {
    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("HEAD"), cancellable = true)
    private void cbw$guardProtectedBlocks(BlockPos pos, BlockState state, int flags, int recursionLeft,
                                          CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ServerLevel level && CombatWalkerBlockGuard.denySetBlock(level, pos, state)) {
            cir.setReturnValue(false);
        }
    }
}
