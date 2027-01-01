package com.combatwalkers.content;

/** Held pilot input, separate from the stock controls, jet assists and flight descent. */
public final class CoolingControlFlags {
    public static final int ACTIVE_COOLING = 1 << 23;

    private CoolingControlFlags() {
    }
}
