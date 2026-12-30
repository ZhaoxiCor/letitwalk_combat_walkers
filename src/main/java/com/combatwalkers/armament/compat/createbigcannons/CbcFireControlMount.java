package com.combatwalkers.armament.compat.createbigcannons;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.ControlPitchContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.AbstractMountedCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;

/**
 * Shared by CBC's movable and fixed cannon mounts. Fixed mounts expose fire
 * and logistics only. Their orientation always belongs to CBC.
 */
public interface CbcFireControlMount extends ControlPitchContraption.Block {
    @Nullable PitchOrientedContraptionEntity getContraption();

    boolean cbw$isRunning();

    default boolean cbw$isFixed() {
        return false;
    }

    @Nullable
    default AbstractMountedCannonContraption cbw$liveCannon() {
        if (!cbw$isRunning()) return null;
        PitchOrientedContraptionEntity entity = getContraption();
        return entity != null && entity.isAlive()
                && entity.getContraption() instanceof AbstractMountedCannonContraption cannon ? cannon : null;
    }

    void cbw$setFireControlTakeover(boolean active);

    boolean cbw$isFireControlTakeover();

    /**
     * Ends walker control gracefully: a movable mount first slews back to its
     * assembly default pose and only then clears takeover, handing the mount
     * back to CBC's native controls. Fixed mounts have no actuator and release
     * immediately. Called when the owning proxy is unbound or removed.
     */
    void cbw$releaseWithReturnToDefaultPose();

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

    /**
     * Freezes the actuator target at the barrel's current pose without
     * clearing takeover or moving the gun. Fixed mounts have no actuator and
     * treat this as a no-op.
     */
    void cbw$holdCurrentAim();

    /** True when the barrel is within a small epsilon of the assembly default pose. */
    boolean cbw$isAtDefaultPose();

    /**
     * Read-only muzzle geometry of the live assembled autocannon or big
     * cannon, or null when no live assembled cannon is mounted. Never mutates
     * CBC state. Autocannon poses carry CBC's 1.5-block spawn backoff and big
     * cannon poses its 2.0-block backoff.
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
