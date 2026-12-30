package com.combatwalkers.content;

import com.combatwalkers.armament.contract.ArmamentReadout;
import com.combatwalkers.firecontrol.model.AssistAimState;
import com.combatwalkers.firecontrol.model.PilotAimInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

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
     * The combat walker core currently installed in the controller's core slot,
     * or an empty stack when no core is installed. Persisted on the walker.
     */
    ItemStack getInstalledCore();

    /**
     * Replaces the installed core. Installing a core raises only stat maxima and
     * the allowed speed-gear ceiling; current values are kept (clamped if they
     * exceed a newly lowered ceiling). Removing the core resets every numeric
     * value and the gear ceiling to the controller's initial defaults.
     * Always stores at most one item.
     */
    void setInstalledCore(ItemStack stack);

    /** Dedicated equipment installed on this combat walker, or null when none was created. */
    @Nullable
    default WalkerEquipmentState getEquipmentState() {
        return null;
    }

    /** Returns the equipment state, creating it on first use. */
    @Nullable
    default WalkerEquipmentState getOrCreateEquipmentState() {
        return getEquipmentState();
    }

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
     * Applies damage to this combat walker. Any vanilla or modded damage type is
     * accepted by default; only the environmental blacklist in
     * {@link CombatWalkerProtection#isImmuneDamage(DamageSource)} is rejected.
     * Damage is ignored while construction mode is ON. When armor is depleted the
     * walker is marked destroyed and its structure is removed.
     *
     * <p>External integrations should prefer {@link CombatWalkerDamage#hurt}, which
     * resolves the owning walker from a hit block position first.</p>
     *
     * @return true if damage was applied
     */
    boolean damageCombatWalker(float amount, @Nullable DamageSource source);

    default boolean damageCombatWalker(float amount) {
        return damageCombatWalker(amount, null);
    }

    /**
     * Per-hand weapon configuration (weapon item, ammo filters and supplied ammo),
     * or null when the walker has never been configured.
     */
    @Nullable
    default WalkerWeaponState getWeaponState() {
        return null;
    }

    /**
     * Returns the weapon configuration, creating it on first use.
     */
    @Nullable
    default WalkerWeaponState getOrCreateWeaponState() {
        return getWeaponState();
    }

    int FIRE_TIMEOUT_TICKS = 10;
    /** Number of bits in the unified pilot trigger mask (PLAN 4.4). */
    int PILOT_TRIGGER_BITS = 10;
    /** Mask of every defined pilot trigger bit ({@code 0x3FF}). */
    int PILOT_TRIGGER_MASK = (1 << PILOT_TRIGGER_BITS) - 1;

    /**
     * Stores the unified 10-bit pilot trigger mask transiently together with
     * the server game time it was received. Only the low
     * {@link #PILOT_TRIGGER_BITS} bits are kept. Never persisted.
     */
    default void setPilotTriggerMask(int mask, long gameTime) {
    }

    /**
     * The pilot trigger mask when the stored input is fresh
     * ({@code 0 <= gameTime - time <= FIRE_TIMEOUT_TICKS}), otherwise 0.
     */
    default int pilotTriggerMask(long gameTime) {
        return 0;
    }

    /**
     * Alias of {@link #pilotTriggerMask(long)} using the PLAN 6.1 coordinator
     * spelling.
     */
    default int getPilotTriggerMask(long gameTime) {
        return pilotTriggerMask(gameTime);
    }

    /**
     * Whether the stored pilot input stream may drive the trigger tracker on
     * this tick. Fresh input is true; an input stream that was received and
     * has since timed out or whose timestamp lies in the future is false and
     * must be fed through
     * {@code TriggerTracker.updateSuspended}. A cleared or never received
     * stream (nothing recorded since reset/read) is neutral: it reports true
     * with a zero mask so armed stations keep aiming without any held input.
     */
    default boolean hasFreshPilotTriggerInput(long gameTime) {
        return true;
    }

    /**
     * Explicit release of every held key and latch: zeroes the mask, records a
     * fresh zero input at the current game time and advances
     * {@link #triggerResetRevision()} so the coordinator resets its tracker.
     */
    default void clearPilotTriggers() {
    }

    /**
     * Hard clear used for safety lock / seat change / forced clearing: zeroes
     * the mask and drops the input timestamp so no input is considered
     * received, and advances {@link #triggerResetRevision()}.
     */
    default void resetPilotTriggers() {
    }

    /**
     * Monotonic transient revision advanced by every explicit trigger reset
     * (including {@link #clearFireHeld()}). The coordinator compares it each
     * tick and resets its trigger tracker when it changes.
     */
    default int triggerResetRevision() {
        return 0;
    }

    /** Stores the coordinator's display snapshot transiently. Never persisted. */
    default void setArmamentReadout(@Nullable ArmamentReadout readout) {
    }

    @Nullable
    default ArmamentReadout getArmamentReadout() {
        return null;
    }

    default void clearArmamentReadout() {
    }

    /**
     * Stores the pilot's current mouse fire buttons (left/right hand) transiently
     * as the low two bits ({@code PRIMARY}/{@code SECONDARY}) of the unified
     * trigger mask, preserving the higher group bits, and refreshes its time.
     */
    void setFireHeld(boolean left, boolean right, long gameTime);

    /**
     * Reads the corresponding bit of the fresh unified trigger mask.
     *
     * @param rightHand true for mech-right (right mouse = SECONDARY), false for mech-left (PRIMARY)
     */
    boolean isFireHeld(boolean rightHand, long gameTime);

    /**
     * Zeroes the unified trigger mask (including all group bits) and advances
     * {@link #triggerResetRevision()} so every toggle latch is cleared.
     */
    void clearFireHeld();

    /**
     * Whether the controlling chair has fire control unlocked, i.e. the fire
     * control insurance is OFF and the hands are allowed to aim at and fire
     * toward the crosshair. Transient; defaults to false (insurance ON).
     */
    boolean isFireControlArmed();

    /**
     * Sets the fire-control armed state and latches it on the walker core.
     * Disarming immediately clears held fire buttons and the aim target so
     * no weapon can fire and the arms return to stock motion.
     */
    void setFireControlArmed(boolean armed);

    /**
     * Whether the pilot has selected crosshair-assisted aiming (fire control 2)
     * instead of direct crosshair aiming (fire control 1).
     */
    default boolean isAssistAimEnabled() {
        return false;
    }

    default void setAssistAimEnabled(boolean enabled) {
    }

    /**
     * Stores the server-captured pilot crosshair ray used for assist target
     * selection. The direct aim point stays separate for tools.
     */
    default void setPilotAimInput(Vec3 origin, Vec3 direction, @Nullable UUID pilotId, long gameTime) {
    }

    @Nullable
    default PilotAimInput getPilotAimInput(long gameTime) {
        return null;
    }

    /**
     * Stores the assist target resolved for this tick, consumed by arm IK and
     * the HUD target-box sync. Null means no assist lock.
     */
    default void setAssistAimState(@Nullable AssistAimState state) {
    }

    @Nullable
    default AssistAimState getAssistAimState(long gameTime) {
        return null;
    }

    default void clearAssistAim() {
    }

    /**
     * Binds the player authenticated by the latest accepted chair packet as
     * the transient driver of this walker. Never persisted; cleared when fire
     * control is disarmed or the core is re-read.
     */
    default void bindAuthenticatedPilot(@Nullable Player pilot, long gameTime) {
    }

    /**
     * The authenticated pilot while the binding is fresh, or null when there
     * is no fresh authorized driver. Used for weapon damage attribution and
     * friendly-fire decisions.
     */
    @Nullable
    default Player getAuthenticatedPilot(long gameTime) {
        return null;
    }
}
