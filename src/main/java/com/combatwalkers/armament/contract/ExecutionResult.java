package com.combatwalkers.armament.contract;

import java.util.Objects;

/**
 * Structured result of ticking one weapon or tool station.
 *
 * @param status       broad outcome category
 * @param reason       detail, especially for BLOCKED
 * @param stateChanged whether walker-persistent weapon state was modified
 */
public record ExecutionResult(ExecutionStatus status, ExecutionReason reason, boolean stateChanged) {
    public ExecutionResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(reason, "reason");
    }

    public static ExecutionResult idle(ExecutionReason reason) {
        return new ExecutionResult(ExecutionStatus.IDLE, reason, false);
    }

    public static ExecutionResult idle(ExecutionReason reason, boolean stateChanged) {
        return new ExecutionResult(ExecutionStatus.IDLE, reason, stateChanged);
    }

    public static ExecutionResult active(boolean stateChanged) {
        return new ExecutionResult(ExecutionStatus.ACTIVE, ExecutionReason.NONE, stateChanged);
    }

    public static ExecutionResult fired(boolean stateChanged) {
        return new ExecutionResult(ExecutionStatus.FIRED, ExecutionReason.NONE, stateChanged);
    }

    public static ExecutionResult reloading(boolean stateChanged) {
        return new ExecutionResult(ExecutionStatus.RELOADING, ExecutionReason.NONE, stateChanged);
    }

    public static ExecutionResult blocked(ExecutionReason reason, boolean stateChanged) {
        return new ExecutionResult(ExecutionStatus.BLOCKED, reason, stateChanged);
    }
}
