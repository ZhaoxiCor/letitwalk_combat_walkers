package com.combatwalkers.mixin.client;

import com.combatwalkers.content.CombatWalkerProtection;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Stops client-side mining prediction on protected (construction mode OFF)
 * combat walker blocks so held left-click does not keep digging. The initial
 * attack click is left untouched so the server still receives the click and
 * applies melee damage via PlayerInteractEvent.LeftClickBlock.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void cbw$stopProtectedMining(boolean leftDown, CallbackInfo ci) {
        Minecraft mc = (Minecraft) (Object) this;
        if (leftDown
                && mc.level != null
                && mc.player != null
                && !mc.player.isSpectator()
                && mc.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK
                && CombatWalkerProtection.isProtected(mc.level, hit.getBlockPos())) {
            if (mc.gameMode != null) {
                mc.gameMode.stopDestroyBlock();
            }
            ci.cancel();
        }
    }
}
