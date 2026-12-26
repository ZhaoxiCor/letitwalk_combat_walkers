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
    DESTROYED
}
