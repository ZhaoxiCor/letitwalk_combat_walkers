package com.combatwalkers.armament.contract;

import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Bounded, presentation-only explanation of one autocannon ballistic check.
 *
 * @param resolution server-side reason / readiness classification
 * @param roundId registry id of the pending resolved round, or of the raw
 *                container/casing when it cannot yield a round; empty when no
 *                item is available or the station is not an autocannon
 */
public record BallisticDiagnostic(BallisticResolution resolution, String roundId) {
    /** Maximum stored registry id length in {@code String.length()} units. */
    public static final int MAX_ROUND_ID_LENGTH = 160;

    public BallisticDiagnostic {
        Objects.requireNonNull(resolution, "resolution");
        roundId = roundId == null ? "" : roundId;
        if (roundId.length() > MAX_ROUND_ID_LENGTH) {
            roundId = roundId.substring(0, MAX_ROUND_ID_LENGTH);
        }
    }

    /** Convenience constructor for failures that have no pending item id. */
    public BallisticDiagnostic(BallisticResolution resolution) {
        this(resolution, "");
    }

    public static BallisticDiagnostic solverNotConverged(@Nullable BallisticDiagnostic resolved) {
        return new BallisticDiagnostic(BallisticResolution.SOLVER_NOT_CONVERGED,
                resolved == null ? "" : resolved.roundId());
    }
}
