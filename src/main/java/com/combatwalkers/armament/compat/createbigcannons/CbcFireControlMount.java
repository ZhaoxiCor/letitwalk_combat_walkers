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

    /**
     * Drives the barrel toward the mount's assembly default pose
     * ({@code cannonPitch = 0}, {@code cannonYaw = getContraptionDirection().toYRot()})
     * through the same rate-limited actuator used for aiming. Does not clear
     * takeover: the mount remains exclusively controlled while parking.
     */
    void cbw$returnToDefaultPose(float maxYawStepDegrees, float maxPitchStepDegrees);

    /** True when the barrel is within a small epsilon of the assembly default pose. */
    boolean cbw$isAtDefaultPose();

    /**
     * Read-only muzzle geometry of the live assembled autocannon, or null
     * when no live autocannon is mounted. Never mutates CBC state.
     */
    @Nullable
    CbcMuzzlePose cbw$muzzleWorldPose();

    /**
     * Read-only autocannon breech snapshot, or null when the live contraption
     * is not an autocannon or has no autocannon breech block entity. Never
     * calls {@code extractNextInput()} or any other mutating query.
     */
    @Nullable
    CbcBreechState cbw$breechState();
}
