package com.combatwalkers.armament.contract;

/**
 * How a station turns pilot trigger input into an activation request.
 */
public enum ActivationMode {
    /** Active for as long as the trigger is held. */
    HOLD,
    /** Active only on the tick the trigger is newly pressed. */
    PRESS,
    /** Each authorized press flips a latched on/off state. */
    TOGGLE
}
