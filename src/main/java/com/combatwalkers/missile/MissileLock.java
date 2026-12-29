package com.combatwalkers.missile;

/** One station's progress. Negative ids denote cockpit-local Sable groups. */
public record MissileLock(int entityId, int ticks, boolean loaded) {
    public static final int LOCK_TICKS = 30;

    public MissileLock {
        if (ticks < 0 || ticks > LOCK_TICKS) throw new IllegalArgumentException("Invalid lock progress");
    }

    public boolean locked() {
        return ticks == LOCK_TICKS;
    }
}
