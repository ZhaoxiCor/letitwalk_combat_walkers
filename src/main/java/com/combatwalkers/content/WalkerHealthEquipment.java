package com.combatwalkers.content;

/**
 * Pure server-side rules for the six redstone-driven health equipment blocks.
 *
 * <p>While powered, each health slot is an independent cycle:</p>
 * <ul>
 *   <li>Shield rechargers act immediately (pay energy, restore shield), then
 *   cool down for {@link #COOLDOWN_TICKS}. After the cooldown they act again
 *   on the same tick when the signal is still present.</li>
 *   <li>Armor repairers wind up for {@link #COOLDOWN_TICKS} first; at the end
 *   of the cooldown they pay energy and restore armor, then start the next
 *   cycle. Cutting the signal cancels an unfinished repair without charging
 *   energy.</li>
 * </ul>
 *
 * <p>A full target is left alone and costs no energy. A failed payment leaves
 * capacitor charge and the target stat untouched; a shield recharger retries
 * on the next tick, while an armor repairer retries at the end of its next
 * cooldown cycle. Destroyed walkers are never repaired. State mutation is
 * limited to {@link CombatWalkerState}; cooldown storage and redstone sensing
 * live in {@link WalkerHealthEquipmentRuntime}.</p>
 */
public final class WalkerHealthEquipment {
    public static final int COOLDOWN_TICKS = 40;
    public static final double COOLDOWN_SECONDS = COOLDOWN_TICKS / (double) CombatWalkerState.TICKS_PER_SECOND;
    private static final double EPSILON = 1.0E-9D;

    private WalkerHealthEquipment() {
    }

    /**
     * Advances one health-equipment cycle for a single server tick.
     *
     * @param combat        live walker stats, mutated only by a successful activation
     * @param slot          the installed equipment slot
     * @param cooldownTicks remaining cooldown from the previous tick
     * @param powered       whether the equipment block currently receives redstone power
     * @return cooldown remaining after this tick; zero whenever unpowered or not applicable
     */
    public static int tick(CombatWalkerState combat, WalkerEquipmentSlot slot,
                           int cooldownTicks, boolean powered) {
        if (combat == null || slot == null || !slot.isHealthEquipment()
                || !powered || combat.isDestroyed()) {
            return 0;
        }
        int cooldown = Math.max(0, Math.min(COOLDOWN_TICKS, cooldownTicks));
        if (slot.isShieldRecharger()) {
            if (cooldown > 1) {
                return cooldown - 1;
            }
            // A cooldown of one still finishes this tick, so continuous power
            // produces one activation exactly every COOLDOWN_TICKS.
            return apply(combat, slot) ? COOLDOWN_TICKS : 0;
        }

        // Armor repairers wind up before acting, then begin the next cycle.
        if (cooldown <= 0) {
            return COOLDOWN_TICKS;
        }
        int remaining = cooldown - 1;
        if (remaining > 0) {
            return remaining;
        }
        apply(combat, slot);
        return COOLDOWN_TICKS;
    }

    /**
     * Attempts one atomic activation: the target must not be full, the full
     * capacitor cost must be available, and only then are energy and the
     * health stat changed.
     */
    private static boolean apply(CombatWalkerState combat, WalkerEquipmentSlot slot) {
        boolean shield = slot.isShieldRecharger();
        double current = shield ? combat.shield() : combat.armor();
        double maximum = shield ? combat.maxShield() : combat.maxArmor();
        if (current >= maximum - EPSILON) {
            return false;
        }
        if (!combat.spendCapacitance(slot.energyCost())) {
            return false;
        }
        return shield
                ? combat.addShield(slot.restoreAmount())
                : combat.addArmor(slot.restoreAmount());
    }
}
