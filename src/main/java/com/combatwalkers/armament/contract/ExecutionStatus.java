package com.combatwalkers.armament.contract;

/**
 * Outcome category of one station tick. A station can advance timers or spin
 * down while not producing its primary effect, so execution is richer than a
 * fired / did-not-fire boolean.
 */
public enum ExecutionStatus {
    IDLE,
    ACTIVE,
    FIRED,
    RELOADING,
    BLOCKED
}
