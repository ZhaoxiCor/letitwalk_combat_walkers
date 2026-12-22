package com.combatwalkers.content;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Duck interface mixed into let_it_walk's WalkerCoreBlockEntity so the
 * combat walker controller and combat stats live on the walker itself.
 */
public interface CombatWalkerAccess {
    int AIM_TIMEOUT_TICKS = 10;

    boolean isCombatWalker();

    @Nullable
    CombatWalkerState getCombatWalkerState();

    /**
     * Converts this walker into a combat walker (idempotent).
     *
     * @return true if the walker was converted by this call
     */
    boolean convertToCombatWalker();

    void setConstructionMode(boolean value);

    /**
     * Stores the latest pilot crosshair target in world space.
     */
    void setAimTarget(@Nullable Vec3 target, long gameTime);

    /**
     * @return the fresh crosshair target, or null when none was sent recently
     */
    @Nullable
    Vec3 getAimTarget(long gameTime);

    void clearAimTarget();

    /**
     * Applies damage to this combat walker. Damage is ignored while construction
     * mode is ON and when the source is an environmental type the walker is
     * immune to (suffocation, fall, lava/fire). When armor is depleted the walker
     * is marked destroyed and its structure is removed.
     *
     * @return true if damage was applied
     */
    boolean damageCombatWalker(float amount, @Nullable DamageSource source);

    default boolean damageCombatWalker(float amount) {
        return damageCombatWalker(amount, null);
    }
}
