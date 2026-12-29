package com.combatwalkers.content;

/**
 * Pure server-side rules for the cyclic equipment blocks: the six redstone
 * rechargers/repairers and the two redstone-triggered amplifiers.
 *
 * <p>Each health slot is an independent cycle, started by redstone power:</p>
 * <ul>
 *   <li>Shield rechargers act immediately (pay energy, restore shield), then
 *   cool down for {@link #COOLDOWN_TICKS}. After the cooldown they act again
 *   on the same tick only when the signal is still present.</li>
 *   <li>Redstone-triggered amplifiers act immediately when powered (pay
 *   energy, start a {@link WalkerEquipmentSlot#durationTicks()} benefit
 *   window) and keep that benefit for the whole window even if power is cut.
 *   Once the window ends they renew only while power is present; a failed
 *   payment ends the window and they retry on the next powered tick.</li>
 *   <li>Armor repairers pay energy when a cycle starts and then wind up for
 *   {@link #COOLDOWN_TICKS}; at the end of the cooldown they restore armor
 *   (the already-paid cycle always completes, even if power was cut). The
 *   next cycle starts, with another upfront payment, only while powered.</li>
 * </ul>
 *
 * <p>Cooldowns advance every tick regardless of redstone power. Cutting the
 * signal never resets an active cooldown or cancels the current armor repair
 * cycle: an armor repairer still restores that paid cycle once when its windup ends,
 * then returns to idle if power is absent instead of starting another cycle.
 * Re-applying power cannot shorten the remaining cooldown or create extra
 * activations.</p>
 *
 * <p>A full target is still charged the full energy cost and still enters or
 * completes its cooldown cycle; restored shield or armor is clipped to the
 * corresponding maximum. A failed payment (insufficient energy) leaves
 * capacitor charge and the target stat untouched and starts no cycle; every
 * cyclic device retries on its next powered tick. Destroyed walkers are never
 * charged or repaired. State mutation is limited to
 * {@link CombatWalkerState}; cycle storage and redstone sensing live in
 * {@link WalkerHealthEquipmentRuntime}, and benefit windows are read by
 * {@link WalkerDamageReduction}.</p>
 */
public final class WalkerHealthEquipment {
    public static final int COOLDOWN_TICKS = 40;
    public static final double COOLDOWN_SECONDS = COOLDOWN_TICKS / (double) CombatWalkerState.TICKS_PER_SECOND;

    private WalkerHealthEquipment() {
    }

    /**
     * Advances one health-equipment cycle for a single server tick.
     *
     * @param combat        live walker stats, mutated only by a successful activation
     * @param slot          the installed equipment slot
     * @param cooldownTicks remaining cooldown from the previous tick
     * @param powered       whether the equipment block currently receives redstone power
     * @return cooldown remaining after this tick; an existing cooldown keeps
     *         counting down even while unpowered
     */
    public static int tick(CombatWalkerState combat, WalkerEquipmentSlot slot,
                           int cooldownTicks, boolean powered) {
        if (combat == null || slot == null || !slot.isCyclicEquipment()
                || combat.isDestroyed()) {
            return 0;
        }
        int cycleTicks = slot.cycleTicks();
        int cooldown = Math.max(0, Math.min(cycleTicks, cooldownTicks));
        if (slot.isArmorRepairer()) {
            // Armor repairers pay the full energy cost when a cycle starts,
            // then wind up. The already-paid cycle always restores armor when
            // its windup ends, even if redstone power was cut meanwhile.
            if (cooldown <= 0) {
                return powered && combat.spendCapacitance(slot.energyCost()) ? cycleTicks : 0;
            }
            int remaining = cooldown - 1;
            if (remaining > 0) {
                return remaining;
            }
            combat.addArmor(slot.restoreAmount());
            // Starting the next cycle needs present power and another upfront
            // payment on this tick; otherwise the repairer idles and retries
            // on its next powered tick.
            return powered && combat.spendCapacitance(slot.energyCost()) ? cycleTicks : 0;
        }

        // Shield rechargers and redstone amplifiers apply their effect (or
        // open their damage-reduction window) on the tick they pay.
        if (cooldown > 1) {
            return cooldown - 1;
        }
        // Cooldown zero is ready and cooldown one finishes this tick. The
        // already-applied cycle never repeats; only present power can
        // start the next cycle, and a full shield still pays and cools.
        // For amplifiers, entering the cycle is what grants the timed
        // damage reduction, so the same rule applies.
        return powered && apply(combat, slot) ? cycleTicks : 0;
    }

    /**
     * Attempts one atomic activation: the full capacitor cost must be
     * available, and only then are energy and the health stat changed. A full
     * target is deliberately not a precondition: it still pays the whole cost,
     * and the clamped add simply restores nothing beyond the cap. Amplifiers
     * only pay here; their benefit is the cycle started by the returned true.
     */
    private static boolean apply(CombatWalkerState combat, WalkerEquipmentSlot slot) {
        if (!combat.spendCapacitance(slot.energyCost())) {
            return false;
        }
        if (slot.isShieldRecharger()) {
            combat.addShield(slot.restoreAmount());
        }
        return true;
    }
}
