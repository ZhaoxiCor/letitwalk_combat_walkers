package com.combatwalkers.content;

/**
 * Duck interface mixed into let_it_walk's WalkerCoreBlockEntity so the chair's
 * pose settings can reach the server-side walking logic.
 */
public interface WalkerPoseAccess {
    boolean isTorsoHeightStabilized();

    void setTorsoHeightStabilized(boolean value);

    long getArmLegSwingStart(int side);

    void setArmLegSwingStart(int side, long time);

    double getArmLegCycleTicks(int side);

    void setArmLegCycleTicks(int side, double ticks);

    double getArmWaveBlend(int side);

    void setArmWaveBlend(int side, double blend);
}
