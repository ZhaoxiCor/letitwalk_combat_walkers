package com.combatwalkers.armament;

import com.combatwalkers.armament.contract.BallisticDiagnostic;
import com.combatwalkers.armament.contract.BallisticResolution;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BallisticDiagnosticTest {
    @Test
    void normalizesMissingAndOversizedRoundIds() {
        BallisticDiagnostic missing = new BallisticDiagnostic(BallisticResolution.NO_ROUND);
        assertEquals("", missing.roundId());
        assertEquals("", new BallisticDiagnostic(BallisticResolution.NO_ROUND, null).roundId());

        String oversized = "r".repeat(BallisticDiagnostic.MAX_ROUND_ID_LENGTH + 20);
        BallisticDiagnostic bounded = new BallisticDiagnostic(
                BallisticResolution.UNVERIFIED_FLIGHT_MODEL, oversized);
        assertEquals(BallisticDiagnostic.MAX_ROUND_ID_LENGTH, bounded.roundId().length());
        assertEquals("example:round", new BallisticDiagnostic(
                BallisticResolution.FULL, "example:round").roundId());
    }

    @Test
    void solverFailureKeepsOnlyTheVerifiedRoundsId() {
        BallisticDiagnostic resolved = new BallisticDiagnostic(
                BallisticResolution.FULL, "createbigcannons:machine_gun_round");
        BallisticDiagnostic failed = BallisticDiagnostic.solverNotConverged(resolved);
        assertEquals(BallisticResolution.SOLVER_NOT_CONVERGED, failed.resolution());
        assertEquals(resolved.roundId(), failed.roundId());
        assertEquals("", BallisticDiagnostic.solverNotConverged(null).roundId());
        assertThrows(NullPointerException.class, () -> new BallisticDiagnostic(null));
    }
}
