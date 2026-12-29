package com.combatwalkers.missile;

/** Shared marker for the CBC proximity and impact guidance heads. */
public interface GuidanceFuzeItem {
    default boolean highPerformance() {
        return false;
    }
}
