package com.combatwalkers.content;

import org.jetbrains.annotations.Nullable;

/**
 * Duck interface mixed into let_it_walk's WalkerCoreBlockEntity so the
 * combat walker controller and combat stats live on the walker itself.
 */
public interface CombatWalkerAccess {
    boolean isCombatWalker();

    @Nullable
    CombatWalkerState getCombatWalkerState();

    /**
     * Converts this walker into a combat walker (idempotent).
     *
     * @return true if the walker was converted by this call
     */
    boolean convertToCombatWalker();

    /**
     * Applies damage to this combat walker. When armor is depleted the walker
     * is marked destroyed and its structure is removed.
     *
     * @return true if damage was applied
     */
    boolean damageCombatWalker(float amount);
}
