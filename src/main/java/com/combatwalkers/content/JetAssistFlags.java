package com.combatwalkers.content;

/**
 * WalkerControlPayload key bits for the chair's client-side toggle functions.
 * Bits above let_it_walk's stock input range are preserved by receiveInput.
 */
public final class JetAssistFlags {
    public static final int BOOST = 1 << 20;
    public static final int STEER = 1 << 21;

    private JetAssistFlags() {
    }
}
