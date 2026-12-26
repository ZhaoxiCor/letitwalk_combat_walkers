package com.combatwalkers.armament.compat.createbigcannons;

import net.minecraft.world.phys.Vec3;

/**
 * Implemented on CBC's CannonMountBlockEntity by our mixin. This is the narrow
 * version-pinned bridge: callers never mutate CBC's private angle fields.
 */
public interface CbcFireControlMount {
    void cbw$setFireControlTakeover(boolean active);

    boolean cbw$isFireControlTakeover();

    void cbw$aimControlledCannon(Vec3 target, float maxYawStepDegrees, float maxPitchStepDegrees);

    float cbw$controlledAimErrorDegrees(Vec3 target);

    /** Invokes CBC's native fireShot on the server; native ammo/cadence checks still apply. */
    boolean cbw$fireAuthorizedShot();
}
