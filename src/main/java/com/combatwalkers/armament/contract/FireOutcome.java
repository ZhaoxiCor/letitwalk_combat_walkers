package com.combatwalkers.armament.contract;

/**
 * What the server can truthfully say about one native fire attempt.
 *
 * <p>This is deliberately separate from {@link ExecutionStatus}: a station
 * can be {@code ACTIVE} while merely requesting cyclic fire, and a display
 * snapshot is overwritten every tick. Only {@link #CONFIRMED} means that the
 * adapter observed an actual discharge.</p>
 */
public enum FireOutcome {
    /** The native path was observed spawning at least one projectile. */
    CONFIRMED,
    /** The native call was made, but this adapter cannot prove what it did. */
    SUBMITTED_UNCONFIRMED,
    /** The native path returned without producing a discharge. */
    NOT_DISCHARGED
}
