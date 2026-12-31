package com.combatwalkers.firecontrol.sensor;

import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.iff.IffRelation;

import java.util.Objects;

/**
 * One bounded radar HUD contact in normalized radar-screen coordinates:
 * right and forward are in [-1, 1] with forward pointing up on the scope.
 */
public record RadarHudContact(AssistTargetKind kind, float right, float forward, boolean observed, IffRelation relation) {
    public RadarHudContact(AssistTargetKind kind, float right, float forward, boolean observed) {
        this(kind, right, forward, observed, IffRelation.NEUTRAL);
    }

    public RadarHudContact {
        Objects.requireNonNull(relation, "relation");
        Objects.requireNonNull(kind, "kind");
        if (!Float.isFinite(right) || !Float.isFinite(forward)
                || right < -1.0F || right > 1.0F || forward < -1.0F || forward > 1.0F) {
            throw new IllegalArgumentException("radar contact coordinates must be normalized: "
                    + right + ", " + forward);
        }
    }
}
