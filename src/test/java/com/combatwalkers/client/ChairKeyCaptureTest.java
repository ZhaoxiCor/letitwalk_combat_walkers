package com.combatwalkers.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChairKeyCaptureTest {
    @Test
    void boundKeyIsOwnedOnlyWhileActivelyPiloting() {
        assertTrue(ChairKeyCapture.ownsKey(PilotFunction.FORWARD, true, false, true));
        assertFalse(ChairKeyCapture.ownsKey(PilotFunction.FORWARD, false, false, true),
                "a non-piloting rider must keep normal key behaviour");
        assertFalse(ChairKeyCapture.ownsKey(PilotFunction.FORWARD, true, true, true),
                "open screens such as the keymap editor or chat keep keyboard focus");
        assertFalse(ChairKeyCapture.ownsKey(PilotFunction.FORWARD, true, false, false),
                "a pilot controller without a control-chair seat is not exclusive");
    }

    @Test
    void unboundKeyNeverCapturedEvenWhilePiloting() {
        assertFalse(ChairKeyCapture.ownsKey(null, true, false, true));
        assertFalse(ChairKeyCapture.ownsKey(null, true, true, false));
    }
}
