package com.combatwalkers.mixin.client;

import com.combatwalkers.client.ChairKeyCapture;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Blocks every KeyMapping that shares a physical key with a control-chair function.
 * Vanilla actions (drop, inventory, hotbar, swap offhand, player list, sneak, ...) and
 * modded key binds all go through KeyMapping, so one guard here covers all of them.
 * Mappings on keys without a chair function keep their normal behaviour.
 */
@Mixin(KeyMapping.class)
public abstract class KeyMappingMixin {
    @Shadow
    private int clickCount;
    @Shadow
    boolean isDown;

    @Inject(method = "set", at = @At("HEAD"), cancellable = true)
    private static void cbw$blockCapturedPress(InputConstants.Key key, boolean down, CallbackInfo ci) {
        if (down && ChairKeyCapture.capturesInputKey(key)) {
            ci.cancel();
        }
    }

    @Inject(method = "click", at = @At("HEAD"), cancellable = true)
    private static void cbw$blockCapturedClick(InputConstants.Key key, CallbackInfo ci) {
        if (ChairKeyCapture.capturesInputKey(key)) {
            ci.cancel();
        }
    }

    @Inject(method = "setDown", at = @At("HEAD"), cancellable = true)
    private void cbw$blockCapturedSetDown(boolean down, CallbackInfo ci) {
        if (down && ChairKeyCapture.capturesMapping((KeyMapping) (Object) this)) {
            this.isDown = false;
            ci.cancel();
        }
    }

    @Inject(method = "isDown", at = @At("HEAD"), cancellable = true)
    private void cbw$hideCapturedDown(CallbackInfoReturnable<Boolean> cir) {
        if (ChairKeyCapture.capturesMapping((KeyMapping) (Object) this)) {
            this.isDown = false;
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "consumeClick", at = @At("HEAD"), cancellable = true)
    private void cbw$dropCapturedClicks(CallbackInfoReturnable<Boolean> cir) {
        if (ChairKeyCapture.capturesMapping((KeyMapping) (Object) this)) {
            this.clickCount = 0;
            cir.setReturnValue(false);
        }
    }
}
