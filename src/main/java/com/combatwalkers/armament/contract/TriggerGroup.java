package com.combatwalkers.armament.contract;

import java.util.ArrayList;
import java.util.List;

/**
 * Logical pilot trigger groups (PLAN 4.2).
 *
 * <p>The first two constants keep their original ordinals and map to the legacy
 * left-mouse ({@link #PRIMARY}) and right-mouse ({@link #SECONDARY}) inputs used
 * by hand weapons and tools. The appended constants carry the 10-bit unified
 * pilot trigger mask: autonomous groups (latched, autocannons only) occupy bits
 * 2..5 and fire groups (held, big cannons only) occupy bits 6..9.</p>
 */
public enum TriggerGroup {
    PRIMARY,
    SECONDARY,
    AUTONOMOUS_1,
    AUTONOMOUS_2,
    AUTONOMOUS_3,
    AUTONOMOUS_4,
    FIRE_1,
    FIRE_2,
    FIRE_3,
    FIRE_4;

    /** Number of bits in the unified pilot trigger mask. */
    public static final int MASK_BITS = 10;
    /** Mask covering every defined trigger group ({@code 0x3FF}). */
    public static final int ALL_MASK = (1 << MASK_BITS) - 1;

    /** Single-bit mask of this group inside the unified 10-bit pilot trigger mask. */
    public int bit() {
        return 1 << ordinal();
    }

    /** True for the latched autocannon groups {@code AUTONOMOUS_1..4}. */
    public boolean isAutoGroup() {
        return ordinal() >= AUTONOMOUS_1.ordinal() && ordinal() <= AUTONOMOUS_4.ordinal();
    }

    /** True for the held big-cannon groups {@code FIRE_1..4}. */
    public boolean isFireGroup() {
        return ordinal() >= FIRE_1.ordinal() && ordinal() <= FIRE_4.ordinal();
    }

    /**
     * Expands a pilot trigger mask into the groups whose bit is set, in enum
     * declaration order. Bits without a defined group are ignored.
     */
    public static List<TriggerGroup> fromMask(int mask) {
        List<TriggerGroup> groups = new ArrayList<>();
        for (TriggerGroup group : values()) {
            if ((mask & group.bit()) != 0) {
                groups.add(group);
            }
        }
        return List.copyOf(groups);
    }
}
