package com.combatwalkers.content;

/**
 * WalkerControlPayload key bits and helpers for combat walker flight controls.
 * Bit 22 is outside let_it_walk's stock input range and is refreshed like other
 * held pilot keys.
 */
public final class FlightControlFlags {
    public static final int JUMP = 64;
    public static final int SUSPENSION_UP = 16;
    public static final int SUSPENSION_DOWN = 32;
    /** Dedicated flight descend key (default Left Alt); only used while flying. */
    public static final int DESCEND = 1 << 22;

    private FlightControlFlags() {
    }

    /**
     * In jet-foot flight mode Space (stock jump bit) becomes altitude up and the
     * descend function (default Alt) becomes altitude down. The returned keys use
     * stock suspension bits so WalkerFlight keeps its vanilla 2.0 minimum hover
     * height and the combat walker's configured maximum.
     */
    public static int transformForFlight(int keys, boolean flying) {
        if (!flying) {
            return keys;
        }
        int mapped = keys & ~(JUMP | DESCEND);
        if ((keys & JUMP) != 0) {
            mapped |= SUSPENSION_UP;
        }
        if ((keys & DESCEND) != 0) {
            mapped |= SUSPENSION_DOWN;
        }
        return mapped;
    }
}
