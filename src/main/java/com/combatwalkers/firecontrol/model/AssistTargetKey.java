package com.combatwalkers.firecontrol.model;

import java.util.Objects;
import java.util.UUID;

public record AssistTargetKey(AssistTargetKind kind, UUID id) {
    public AssistTargetKey {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
    }
}
