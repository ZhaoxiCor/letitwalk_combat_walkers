package com.combatwalkers.firecontrol.sensor;

import com.combatwalkers.firecontrol.model.AssistTargetKey;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;
import java.util.UUID;

public record TargetObservation(AssistTargetKey key, AABB bounds, String nameKey) {
    public TargetObservation {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(bounds, "bounds");
        nameKey = nameKey == null ? "" : nameKey;
    }

    public static TargetObservation of(AssistTargetKey key, AABB bounds) {
        return new TargetObservation(key, Objects.requireNonNull(bounds, "bounds"), "");
    }

    /**
     * Records a name translation key alongside the identity and bounds. The
     * key is never localized on the server; it only travels into the
     * read-only HUD snapshot.
     */
    public static TargetObservation of(AssistTargetKey key, AABB bounds, String nameKey) {
        return new TargetObservation(key, Objects.requireNonNull(bounds, "bounds"), nameKey);
    }

    public Vec3 center() {
        return bounds.getCenter();
    }
}
