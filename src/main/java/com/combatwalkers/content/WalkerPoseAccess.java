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

    boolean isRememberWalkKeysEnabled();

    void setRememberWalkKeys(boolean enabled);

    static boolean rememberWalkKeys(@Nullable WalkerCoreBlockEntity core) {
        return core instanceof WalkerPoseAccess access && access.isRememberWalkKeysEnabled();
    }

    static void applyRememberWalkKeys(@Nullable WalkerCoreBlockEntity core, boolean enabled) {
        if (core instanceof WalkerPoseAccess access && access.isRememberWalkKeysEnabled() != enabled) {
            access.setRememberWalkKeys(enabled);
            core.setChanged();
            core.syncToClients();
        }
    }

    static boolean torsoHeightStabilized(@Nullable WalkerCoreBlockEntity core) {
        return core == null || !(core instanceof WalkerPoseAccess access) || access.isTorsoHeightStabilized();
    }

    static void applyTorsoHeightStabilization(@Nullable WalkerCoreBlockEntity core, boolean enabled) {
        if (core instanceof WalkerPoseAccess access && access.isTorsoHeightStabilized() != enabled) {
            access.setTorsoHeightStabilized(enabled);
            core.syncToClients();
        }
    }

    /**
     * Controller-facing "步态优化 / Gait Optimization" switch: true means the
     * mod's optimized gait (torso height stabilization off), false means stock
     * Let it Walk gait (torso height stabilization on).
     */
    static boolean gaitOptimization(@Nullable WalkerCoreBlockEntity core) {
        return !torsoHeightStabilized(core);
    }

    static void applyGaitOptimization(@Nullable WalkerCoreBlockEntity core, boolean enabled) {
        applyTorsoHeightStabilization(core, !enabled);
    }

    double getArmWaveBlend(int side);

    void setArmWaveBlend(int side, double blend);

    double getArmWave(int side);

    void setArmWave(int side, double wave);
}
