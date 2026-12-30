package com.combatwalkers.mixin;

import com.combatwalkers.content.CombatWalkerBlockGuard;
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Marks the block-destruction phase of every vanilla or modded
 * {@link Explosion} so the block-change guard protects the walker's blocks
 * without adding a fallback hit on top of the explosion's own damage.
 */
@Mixin(Explosion.class)
public abstract class ExplosionBlockGuardMixin {
    @Inject(method = "finalizeExplosion(Z)V", at = @At("HEAD"))
    private void cbw$enterExplosionBlocks(boolean spawnParticles, CallbackInfo ci) {
        CombatWalkerBlockGuard.enterExplosionContext();
    }

    @Inject(method = "finalizeExplosion(Z)V", at = @At("RETURN"))
    private void cbw$exitExplosionBlocks(boolean spawnParticles, CallbackInfo ci) {
        CombatWalkerBlockGuard.exitExplosionContext();
    }
}
