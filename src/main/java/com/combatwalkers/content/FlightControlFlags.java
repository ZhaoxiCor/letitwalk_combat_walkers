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
     * While in jet-foot flight mode, remove jump and flight-descend bits from
     * WalkerBrain's planning keys. They must not trigger jump charging or walk-
     * mode heightOffset changes; WalkerFlight handles them as altitude controls.
     */
    public static int transformForFlight(int keys, boolean flying) {
        if (!flying) {
            return keys;
        }
        return keys & ~(JUMP | DESCEND);
    }
}
