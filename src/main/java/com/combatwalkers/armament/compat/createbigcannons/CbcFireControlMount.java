package com.combatwalkers.armament.compat.createbigcannons;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Implemented on CBC's CannonMountBlockEntity by our mixin. This is the narrow
 * version-pinned bridge: callers never mutate CBC's private angle fields.
 */
public interface CbcFireControlMount {
    void cbw$setFireControlTakeover(boolean active);

    boolean cbw$isFireControlTakeover();

    /** Aim toward a logical world-space target, converted into the mount's Sable plot frame. */
    void cbw$aimControlledCannon(Vec3 worldTarget, float maxYawStepDegrees, float maxPitchStepDegrees);

    /** Angular error between the barrel and a logical world-space target. */
    float cbw$controlledAimErrorDegrees(Vec3 worldTarget);

    /** Invokes CBC's native fireShot on the server; native ammo/cadence checks still apply. */
    boolean cbw$fireAuthorizedShot();

    /**
     * Arms (or clears with {@code null}) the transient shell sink that CBC's
     * autocannon {@code fireShot} consults for its {@code getSpentItem} result.
     * Armed only by the station around one authorized shot and always cleared
     * again; never persisted and never sent to clients.
     */
    void cbw$armShellRecovery(@Nullable CbcShellRecovery.CbcShellSink sink);

    /** The currently armed shell sink, or {@code null} when no shot is in flight. */
    @Nullable
    CbcShellRecovery.CbcShellSink cbw$shellSink();
}
