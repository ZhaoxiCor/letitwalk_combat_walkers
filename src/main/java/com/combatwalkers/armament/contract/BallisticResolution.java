package com.combatwalkers.armament.contract;

/**
 * Server-authoritative outcome of the autocannon ballistic readiness check.
 *
 * <p>This is diagnostic data only. A station still requires
 * {@link BallisticResolution#FULL} plus a converged solution before it may
 * request a shot; the enum never grants authorization or changes CBC state.
 * Network codecs use the declaration ordinal, so new constants must be
 * appended.</p>
 */
public enum BallisticResolution {
    /** A verified live profile exists for the pending round. */
    FULL,
    /** The breech has no readable pending round (empty queue or magazine). */
    NO_ROUND,
    /** Reading the next round from an ammo-container magazine failed. */
    ROUND_RESOLUTION_FAILED,
    /** The pending item is not autocannon ammunition at all. */
    NOT_AUTOCANNON_AMMO,
    /** The round or casing has no projectile (for example a blank cartridge). */
    NO_PROJECTILE,
    /** Constructing the read-only projectile sample threw an exception. */
    PROJECTILE_FACTORY_FAILED,
    /** The projectile class is not a verified linear-drag flight model, or the read-only probe is unavailable. */
    UNVERIFIED_FLIGHT_MODEL,
    /** The round declares quadratic drag, which this solver does not model. */
    QUADRATIC_DRAG,
    /** Gravity/drag properties are missing, non-finite or outside the supported domain. */
    INVALID_PARAMETERS,
    /** The autocannon material has no readable live properties (not a round fault). */
    MATERIAL_PROPERTIES_UNAVAILABLE,
    /** A verified profile exists, but the lead/drop solution did not converge inside the live prediction envelope. */
    SOLVER_NOT_CONVERGED
}
