package com.combatwalkers.mixin;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Allows the control chair's direct pilot input (WalkerControlPayload -> receiveInput)
 * to coexist with analog input from redstone blocks such as walker_redstone_proxy
 * (receiveAnalog -> receiveInput). Both sources keep separate short-lived overlays;
 * effective keys/drive/turn are merged instead of last-writer-wins.
 */
@Mixin(WalkerCoreBlockEntity.class)
public abstract class WalkerCoreBlockEntityMixin {
    @Unique
    private static final int CBW_GEAR_BITS = 7 << 8;
    @Unique
    private static final int CBW_LATCH_BIT = 524288;
    @Unique
    private static final int CBW_LATCH_MASK = 263951;
    @Unique
    private static final long CBW_TIMEOUT = 10L;

    @Shadow
    public int input;
    @Shadow
    public long lastInputTime;
    @Shadow
    public int latchedInput;
    @Shadow
    public double analogDrive;
    @Shadow
    public double analogTurn;

    @Unique
    private int cbw$directKeys;
    @Unique
    private long cbw$directTime;
    @Unique
    private boolean cbw$directActive;
    @Unique
    private int cbw$analogKeys;
    @Unique
    private long cbw$analogTime;
    @Unique
    private boolean cbw$analogActive;
    @Unique
    private double cbw$analogDrive;
    @Unique
    private double cbw$analogTurn;
    @Unique
    private boolean cbw$inAnalogCall;

    @Inject(method = "receiveAnalog", at = @At("HEAD"))
    private void cbw$beforeAnalog(int keys, double drive, double turn, long time, CallbackInfo ci) {
        cbw$inAnalogCall = true;
    }

    @Inject(method = "receiveAnalog", at = @At("RETURN"))
    private void cbw$afterAnalog(int keys, double drive, double turn, long time, CallbackInfo ci) {
        cbw$inAnalogCall = false;
        cbw$applyMerged(time);
    }

    @Inject(method = "receiveInput", at = @At("HEAD"), cancellable = true)
    private void cbw$receiveInput(int keys, long time, CallbackInfo ci) {
        boolean latched = (keys & CBW_LATCH_BIT) != 0;
        latchedInput = latched ? keys & CBW_LATCH_MASK : 0;
        int effective = latched ? latchedInput : keys;
        if (cbw$inAnalogCall) {
            cbw$analogKeys = effective;
            cbw$analogTime = time;
            cbw$analogActive = true;
        } else {
            cbw$directKeys = effective;
            cbw$directTime = time;
            cbw$directActive = true;
        }
        cbw$applyMerged(time);
        ci.cancel();
    }

    @Unique
    private void cbw$applyMerged(long now) {
        if (cbw$directActive && now - cbw$directTime > CBW_TIMEOUT) {
            cbw$directActive = false;
            cbw$directKeys = 0;
        }
        if (cbw$analogActive && now - cbw$analogTime > CBW_TIMEOUT) {
            cbw$analogActive = false;
            cbw$analogKeys = 0;
            cbw$analogDrive = 0.0;
            cbw$analogTurn = 0.0;
        }
        if (!cbw$directActive && !cbw$analogActive) {
            input = latchedInput;
            return;
        }
        int direct = cbw$directActive ? cbw$directKeys : 0;
        int analog = cbw$analogActive ? cbw$analogKeys : 0;
        int merged = (direct & ~CBW_GEAR_BITS) | (analog & ~CBW_GEAR_BITS);
        int gearBits;
        if ((direct & 0xFF) != 0) {
            gearBits = direct & CBW_GEAR_BITS;
        } else if ((analog & 0xFF) != 0) {
            gearBits = analog & CBW_GEAR_BITS;
        } else if ((direct & CBW_GEAR_BITS) != 0) {
            gearBits = direct & CBW_GEAR_BITS;
        } else {
            gearBits = analog & CBW_GEAR_BITS;
        }
        input = merged | gearBits;
        analogDrive = Math.max(cbw$directActive ? 1.0 : 0.0, cbw$analogActive ? cbw$analogDrive : 0.0);
        analogTurn = Math.max(cbw$directActive ? 1.0 : 0.0, cbw$analogActive ? cbw$analogTurn : 0.0);
        lastInputTime = now;
    }
}
