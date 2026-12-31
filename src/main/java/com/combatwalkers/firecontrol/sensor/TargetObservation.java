package com.combatwalkers.firecontrol.sensor;

import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.iff.IffRelation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

public record TargetObservation(AssistTargetKey key, AABB bounds, String nameKey, IffRelation relation) {
    public TargetObservation(AssistTargetKey key, AABB bounds, String nameKey) {
        this(key, bounds, nameKey, IffRelation.NEUTRAL);
    }

    public TargetObservation identifiedAs(IffRelation relation) {
        return new TargetObservation(key, bounds, nameKey, relation);
    }

    public TargetObservation {
        Objects.requireNonNull(relation, "relation");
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
