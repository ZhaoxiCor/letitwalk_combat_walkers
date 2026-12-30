package com.combatwalkers.mixin;

import com.combatwalkers.content.CombatWalkerBlockGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BiConsumer;

/**
 * Stops explosions from dropping loot or running removal logic for blocks that
 * belong to a live protected combat walker. Damage for the blast itself is
 * settled through the explosion channel, so no block-change fallback is added.
 */
@Mixin(BlockBehaviour.class)
public abstract class BlockBehaviourExplosionHitMixin {
    @Inject(method = "onExplosionHit(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/Explosion;Ljava/util/function/BiConsumer;)V",
            at = @At("HEAD"), cancellable = true)
    private void cbw$guardExplosionBlock(BlockState state, Level level, BlockPos pos, Explosion explosion,
                                         BiConsumer<ItemStack, BlockPos> dropConsumer, CallbackInfo ci) {
        if (level instanceof ServerLevel server && !state.isAir()
                && CombatWalkerBlockGuard.denyExplosionBlock(server, pos)) {
            ci.cancel();
        }
    }
}
