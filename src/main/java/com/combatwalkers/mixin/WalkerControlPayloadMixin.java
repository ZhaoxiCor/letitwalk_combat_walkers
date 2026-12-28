package com.combatwalkers.mixin;

import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.network.PilotAuthority;
import com.combatwalkers.network.PilotQueue;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.network.WalkerControlPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep chair-local controls and the final movement target under the same driver. */
@Mixin(value = WalkerControlPayload.class, remap = false)
public abstract class WalkerControlPayloadMixin {
    @Inject(method = "block(Ldev/letitwalk/network/WalkerControlPayload;Lnet/minecraft/server/level/ServerPlayer;)V",
            at = @At("HEAD"), cancellable = true)
    private static void cbw$authorizeChairDrive(WalkerControlPayload payload, ServerPlayer player, CallbackInfo ci) {
        ServerLevel level = player.serverLevel();
        if (level.hasChunkAt(payload.controls())
                && level.getBlockEntity(payload.controls()) instanceof ControlChairBlockEntity
                && !PilotAuthority.canDriveChair(player, payload.controls())) {
            ci.cancel();
        }
    }

    // A delayed stop packet can arrive after the chair was broken. Let It Walk
    // then looks up the hull at the old position even though the chair is gone.
    @Inject(method = "drive", at = @At("HEAD"), cancellable = true)
    private static void cbw$authorizeWalkerDrive(WalkerControlPayload payload, ServerPlayer player,
                                                  WalkerCoreBlockEntity core, CallbackInfo ci) {
        if (!PilotQueue.permitsDirectInput(player, core)) {
            ci.cancel();
        }
    }
}
