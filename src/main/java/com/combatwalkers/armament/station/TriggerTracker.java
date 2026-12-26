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

    public void reset() {
        states.clear();
    }
}
