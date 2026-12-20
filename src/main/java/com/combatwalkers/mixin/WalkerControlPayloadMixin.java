package com.combatwalkers.mixin;

import com.combatwalkers.content.ChairPoseConfig;
import com.combatwalkers.content.ControlChairBlockEntity;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.network.WalkerControlPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Copies the control chair's persisted pose setting onto the linked walker whenever
 * the chair drives it, so a walker loaded separately or relinked picks up the setting.
 */
@Mixin(WalkerControlPayload.class)
public abstract class WalkerControlPayloadMixin {
    @Inject(method = "block", at = @At("RETURN"))
    private static void cbw$applyChairPoseConfig(WalkerControlPayload msg, ServerPlayer player, CallbackInfo ci) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        if (!(level.getBlockEntity(msg.controls()) instanceof ControlChairBlockEntity chair)) {
            return;
        }
        WalkerCoreBlockEntity core = ChairPoseConfig.resolveLinkedWalker(level, msg.controls(), chair.linkedWalker);
        if (core != null) {
            ChairPoseConfig.applyTorsoHeightStabilization(core, chair.isTorsoHeightStabilization());
        }
    }
}
