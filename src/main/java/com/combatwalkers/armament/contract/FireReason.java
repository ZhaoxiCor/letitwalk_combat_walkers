package com.combatwalkers.armament.contract;

/** Bounded reason attached to a non-confirmed fire receipt. */
public enum FireReason {
    NONE,
    /** The native entry point rejected the request before reaching discharge. */
    NATIVE_REJECTED,
    /** The adapter-side projectile could not be created or accepted by the level. */
    PROJECTILE_NOT_SPAWNED
}
