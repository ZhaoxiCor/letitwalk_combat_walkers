package com.combatwalkers.mixin;

import com.combatwalkers.content.WalkerPoseAccess;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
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
public abstract class WalkerCoreBlockEntityMixin implements WalkerPoseAccess {
    @Unique
    private static final String CBW_TORSO_HEIGHT_STABILIZED_TAG = "cbwTorsoHeightStabilized";
    @Unique
    private boolean cbw$torsoHeightStabilized = true;
    @Unique
    private long cbw$armLegSwingPos = Long.MIN_VALUE;
    @Unique
    private long cbw$armLegSwingNeg = Long.MIN_VALUE;
    @Unique
    private double cbw$armLegCyclePos = 0.0;
    @Unique
    private double cbw$armLegCycleNeg = 0.0;
    @Unique
    private double cbw$armWaveBlendPos = 0.0;
    @Unique
    private double cbw$armWaveBlendNeg = 0.0;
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

    @Override
    @Unique
    public boolean isTorsoHeightStabilized() {
        return cbw$torsoHeightStabilized;
    }

    @Override
    @Unique
    public void setTorsoHeightStabilized(boolean value) {
        cbw$torsoHeightStabilized = value;
    }

    @Override
    @Unique
    public long getArmLegSwingStart(int side) {
        return side > 0 ? cbw$armLegSwingPos : cbw$armLegSwingNeg;
    }

    @Override
    @Unique
    public void setArmLegSwingStart(int side, long time) {
        if (side > 0) {
            cbw$armLegSwingPos = time;
        } else {
            cbw$armLegSwingNeg = time;
        }
    }

    @Override
    @Unique
    public double getArmLegCycleTicks(int side) {
        return side > 0 ? cbw$armLegCyclePos : cbw$armLegCycleNeg;
    }

    @Override
    @Unique
    public void setArmLegCycleTicks(int side, double ticks) {
        if (side > 0) {
            cbw$armLegCyclePos = ticks;
        } else {
            cbw$armLegCycleNeg = ticks;
        }
    }

    @Override
    @Unique
    public double getArmWaveBlend(int side) {
        return side > 0 ? cbw$armWaveBlendPos : cbw$armWaveBlendNeg;
    }

    @Override
    @Unique
    public void setArmWaveBlend(int side, double blend) {
        if (side > 0) {
            cbw$armWaveBlendPos = blend;
        } else {
            cbw$armWaveBlendNeg = blend;
        }
    }

    @Inject(method = "write", at = @At("TAIL"))
    private void cbw$writePoseConfig(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket, CallbackInfo ci) {
        tag.putBoolean(CBW_TORSO_HEIGHT_STABILIZED_TAG, cbw$torsoHeightStabilized);
    }

    @Inject(method = "read", at = @At("TAIL"))
    private void cbw$readPoseConfig(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket, CallbackInfo ci) {
        cbw$torsoHeightStabilized = !tag.contains(CBW_TORSO_HEIGHT_STABILIZED_TAG)
                || tag.getBoolean(CBW_TORSO_HEIGHT_STABILIZED_TAG);
    }
}
