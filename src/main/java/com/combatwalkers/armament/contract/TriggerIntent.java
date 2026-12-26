package com.combatwalkers.armament.contract;

import java.util.Objects;

/**
 * One tick of a trigger group's pilot intent. Edges are derived from the raw
 * held input; authorization is applied only when a station asks whether an
 * activation mode is active.
 */
public record TriggerIntent(TriggerGroup group, boolean held, boolean pressed, boolean released,
                            boolean toggledOn, boolean authorized) {
    public TriggerIntent {
        Objects.requireNonNull(group, "group");
    }

    public boolean activeFor(ActivationMode mode) {
        if (!authorized) {
            return false;
        }
        return switch (mode) {
            case HOLD -> held;
            case PRESS -> pressed;
            case TOGGLE -> toggledOn;
        };
    }

    /**
     * True when the pilot is trying to activate this group while the walker's
     * safety gate is closed.
     */
    public boolean blockedBySafety() {
        return held && !authorized;
    }
}
