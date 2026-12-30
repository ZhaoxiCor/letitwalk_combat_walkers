package com.combatwalkers.mixin.client;

import com.combatwalkers.client.ChairKeyCapture;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.KeyboardHandler;
import net.neoforged.neoforge.client.ClientHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Drops all vanilla keyboard handling for keys that the control chair has captured.
 * This covers hard-coded shortcuts that bypass KeyMapping (F1/F2/F3/F11, ESC pause menu,
 * debug chords, narrator hotkey, ...) as well as the KeyMapping press/release dispatch.
 * The chair itself polls raw GLFW key state and reads InputEvent.Key, so the input event
 * is still published for the mod's own pilot listener.
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void cbw$blockCapturedChairKey(long window, int key, int scanCode, int action, int modifiers, CallbackInfo ci) {
        if (ChairKeyCapture.capturesGlfwKey(key)) {
            // Vanilla release dispatch is skipped below; clear any held state that was
            // recorded before the chair took ownership so mod key binds cannot stay stuck down.
            KeyMapping.set(InputConstants.getKey(key, scanCode), false);
            ClientHooks.onKeyInput(key, scanCode, action, modifiers);
            ci.cancel();
        }
    }
}
