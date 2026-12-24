package com.combatwalkers.content;

import dev.letitwalk.walker.WalkerBrain;

/**
 * Speed-gear limits for combat walkers.
 *
 * <p>The controller's displayed gears are one-based (1..5), while Let It Walk
 * stores the selected gear as a zero-based index (0..4) in bits 8..10 of its
 * input key mask. A controller without a core allows only displayed gear 1;
 * cores may unlock higher gears.</p>
 */
public final class CombatWalkerGear {
    public static final int DEFAULT_MAX_SPEED_GEAR = 1;
    public static final int ABSOLUTE_MAX_SPEED_GEAR = WalkerBrain.GEAR_SPEED.length;
    private static final int GEAR_BITS = WalkerBrain.GEAR_MASK << WalkerBrain.GEAR_SHIFT;

    private CombatWalkerGear() {
    }

    public static int sanitizeMaxSpeedGear(int maxSpeedGear) {
        return Math.max(DEFAULT_MAX_SPEED_GEAR, Math.min(ABSOLUTE_MAX_SPEED_GEAR, maxSpeedGear));
    }

    /**
     * Highest zero-based gear index allowed by a displayed, one-based gear limit.
     */
    public static int maxGearIndex(int maxSpeedGear) {
        return sanitizeMaxSpeedGear(maxSpeedGear) - 1;
    }

    public static int clampGearIndex(int gearIndex, int maxSpeedGear) {
        return Math.max(0, Math.min(maxGearIndex(maxSpeedGear), gearIndex));
    }

    /**
     * Clamps only the requested gear bits, preserving movement and function keys.
     */
    public static int clampRequestedGear(int keys, int maxSpeedGear) {
        int requested = (keys >>> WalkerBrain.GEAR_SHIFT) & WalkerBrain.GEAR_MASK;
        int allowed = Math.min(requested, maxGearIndex(maxSpeedGear));
        return (keys & ~GEAR_BITS) | (allowed << WalkerBrain.GEAR_SHIFT);
    }
}
