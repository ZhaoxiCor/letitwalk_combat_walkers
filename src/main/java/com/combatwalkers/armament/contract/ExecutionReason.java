package com.combatwalkers.armament.contract;

/**
 * Why a station tick produced its outcome. Reasons are observational and do
 * not drive station-specific behavior in the coordinator.
 */
public enum ExecutionReason {
    NONE,
    TRIGGER_INACTIVE,
    SAFETY_LOCKED,
    NO_WEAPON,
    NO_AMMUNITION,
    COOLDOWN,
    INSUFFICIENT_POWER,
    NO_AIM_TARGET,
    NO_CUTTERS,
    TOOL_DISENGAGED,
    OWN_BODY_BLOCKED,
    NOT_ALIGNED,
    TOOL_UNAVAILABLE,
    DESTROYED,
    // Autonomous engagement (§14.4). Appended: existing ordinals stay stable.
    /** No admitted, trigger-active autonomous station has a qualifying track. */
    NO_ENGAGEMENT_TARGET,
    /** The assigned track is no longer freshly observed (predicted or expired). */
    TRACK_EXPIRED,
    /** Target is beyond the cannon's effective range. */
    OUT_OF_RANGE,
    /** Target is closer than the cannon's minimum range. */
    TOO_CLOSE,
    /** Required elevation is outside the mount's depression/elevation limits. */
    ELEVATION_OUT_OF_RANGE,
    /** The muzzle-to-target ray is blocked by world blocks or a hull. */
    LINE_OF_SIGHT_BLOCKED,
    /** No trustworthy ballistic profile for the chambered round: tracking only. */
    BALLISTICS_UNRESOLVED,
    /** CBC's native breech is cycling/reloading before it can fire again. */
    WAITING_FOR_RELOAD,
    /** Service-side autonomous fire credit has not accumulated a full round yet. */
    RATE_LIMITED,
    /**
     * The station is not admitted by the walker's CPU / power-grid reservation.
     * Produced by the coordinator when it publishes the read-only fire-control
     * snapshot; the station tick itself still receives an unauthorized trigger.
     */
    ADMISSION_DENIED,
    /** The adapter fired its own dispatch path but the projectile was not accepted by the world. */
    DISPATCH_FAILED
}
