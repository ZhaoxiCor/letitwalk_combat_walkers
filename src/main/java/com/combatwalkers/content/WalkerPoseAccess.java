package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Duck interface mixed into let_it_walk's WalkerCoreBlockEntity so the combat
 * controller's pose settings can reach the server-side walking logic.
 */
public interface WalkerPoseAccess {
    boolean isTorsoHeightStabilized();

    void setTorsoHeightStabilized(boolean value);

    static boolean torsoHeightStabilized(@Nullable WalkerCoreBlockEntity core) {
        return core == null || !(core instanceof WalkerPoseAccess access) || access.isTorsoHeightStabilized();
    }

    static void applyTorsoHeightStabilization(@Nullable WalkerCoreBlockEntity core, boolean enabled) {
        if (core instanceof WalkerPoseAccess access && access.isTorsoHeightStabilized() != enabled) {
            access.setTorsoHeightStabilized(enabled);
            core.syncToClients();
        }
    }

    long getArmStepStart();

    void setArmStepStart(long time);

    double getArmStepPeriod();

    void setArmStepPeriod(double ticks);

    double getArmWavePhase();

    void setArmWavePhase(double phase);

    double getArmWaveCorrection();

    void setArmWaveCorrection(double correction);

    double getArmWaveBlend(int side);

    void setArmWaveBlend(int side, double blend);
}
