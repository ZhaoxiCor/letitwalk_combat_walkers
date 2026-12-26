package com.combatwalkers.firecontrol.sensor;

import com.combatwalkers.firecontrol.model.AssistTargetKey;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;
import java.util.UUID;

public record TargetObservation(AssistTargetKey key, AABB bounds) {
    public TargetObservation {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(bounds, "bounds");
    }

    public static TargetObservation of(AssistTargetKey key, AABB bounds) {
        return new TargetObservation(key, Objects.requireNonNull(bounds, "bounds"));
    }

    public Vec3 center() {
        return bounds.getCenter();
    }
}
