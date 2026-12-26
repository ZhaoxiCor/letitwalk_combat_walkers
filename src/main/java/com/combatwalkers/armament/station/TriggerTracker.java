package com.combatwalkers.armament.station;

import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;

import java.util.EnumMap;
import java.util.Map;

/**
 * Turns raw held buttons into per-group edge and toggle intent.
 *
 * <p>Edges follow the raw button even while safety-locked, so re-arming while
 * a button is still held cannot fabricate a fresh press. Toggle latches are
 * cleared whenever the safety gate is closed.</p>
 *
 * <p>The tracker works for every {@link TriggerGroup}. HOLD/PRESS semantics are
 * driven by the returned intent's edges; TOGGLE semantics flip
 * {@code toggledOn} only on an authorized rising edge while the input stream is
 * fresh.</p>
 */
public final class TriggerTracker {
    private static final class State {
        boolean held;
        boolean toggledOn;
    }

    private final Map<TriggerGroup, State> states = new EnumMap<>(TriggerGroup.class);

    public TriggerIntent update(TriggerGroup group, boolean held, boolean authorized) {
        State state = states.computeIfAbsent(group, ignored -> new State());
        boolean pressed = held && !state.held;
        boolean released = !held && state.held;
        if (!authorized) {
            state.toggledOn = false;
        } else if (pressed) {
            state.toggledOn = !state.toggledOn;
        }
        state.held = held;
        return new TriggerIntent(group, held, pressed, released, state.toggledOn && authorized, authorized);
    }

    /**
     * Tick of a group whose pilot input stream is stale (timed out or the game
     * time went backwards). No edge is produced and the toggle latch is
     * cleared so held or latched groups stop firing, but the last known raw
     * button state is kept: when a fresh packet arrives while the same key is
     * still down it is not a new press and cannot switch an autonomous group
     * back on. An explicit {@link #reset()} (release-all, seat change, safety
     * lock) is required to forget the raw button state.
     *
     * <p>The {@code authorized} argument mirrors {@link #update} call sites;
     * a suspended intent is never authorized, so every activation mode reports
     * inactive.</p>
     */
    public TriggerIntent updateSuspended(TriggerGroup group, boolean authorized) {
        State state = states.computeIfAbsent(group, ignored -> new State());
        state.toggledOn = false;
        // state.held is intentionally preserved: see javadoc above.
        return new TriggerIntent(group, false, false, false, false, false);
    }

    /**
     * Clears every toggle latch while keeping the last known raw button state.
     * Used when the mounted station set or a binding changes, so a group key
     * that is still held does not turn a freshly bound autonomous group on.
     */
    public void clearLatches() {
        for (State state : states.values()) {
            state.toggledOn = false;
        }
    }

    /**
     * Forgets every raw button state and toggle latch. Used for explicit
     * resets (release-all, seat change) where the next held packet is a new
     * press.
     */
    public void reset() {
        states.clear();
    }
}
