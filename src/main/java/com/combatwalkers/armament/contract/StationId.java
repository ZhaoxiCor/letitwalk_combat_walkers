package com.combatwalkers.armament.contract;

import java.util.Objects;

/**
 * Stable logical identity of a weapon station on one walker. It is deliberately
 * independent of a block position so multi-hand and mounted stations can share
 * the same identity model later.
 */
public record StationId(String value) {
    public static final StationId HAND_LEFT = new StationId("hand_left");
    public static final StationId HAND_RIGHT = new StationId("hand_right");

    public StationId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("station id must not be blank");
        }
    }

    public static StationId hand(int side) {
        return switch (side) {
            case 0 -> HAND_LEFT;
            case 1 -> HAND_RIGHT;
            default -> throw new IllegalArgumentException("unknown hand side: " + side);
        };
    }
}
