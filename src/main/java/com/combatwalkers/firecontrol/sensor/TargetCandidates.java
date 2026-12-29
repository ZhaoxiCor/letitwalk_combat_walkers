package com.combatwalkers.firecontrol.sensor;

import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One walker's server tick. Register all due sensors before the first read so
 * one entity query covers their union. No live entity survives into another tick.
 */
public final class TargetCandidates {
    private final ServerLevel level;
    private final WalkerCoreBlockEntity core;
    private final EngagementPolicy policy;
    private List<TargetObservation> raw = List.of();
    private Map<UUID, PilotView> views;
    private @Nullable AABB observationBounds;
    private @Nullable AABB missileBounds;
    private List<Entity> missiles = List.of();
    private boolean collected;

    public TargetCandidates(ServerLevel level, WalkerCoreBlockEntity core, EngagementPolicy policy) {
        this.level = level;
        this.core = core;
        this.policy = policy;
    }

    public void include(Vec3 origin, double range) {
        observationBounds = extend(observationBounds, origin, range);
    }

    public void includeMissiles(Vec3 origin, double range) {
        missileBounds = extend(missileBounds, origin, range);
    }

    private AABB extend(@Nullable AABB bounds, Vec3 origin, double range) {
        if (collected) {
            throw new IllegalStateException("Register sensor windows before reading candidates");
        }
        AABB window = new AABB(origin, origin).inflate(range);
        return bounds == null ? window : bounds.minmax(window);
    }

    private void collect() {
        if (collected) return;
        collected = true;
        if (observationBounds != null) raw = new ArrayList<>();
        if (missileBounds != null) {
            AABB union = observationBounds == null ? missileBounds : missileBounds.minmax(observationBounds);
            // Keep the union list. The missile cone checks actual centers, so entities
            // outside the missile search window cannot be acquired.
            missiles = level.getEntities((Entity) null, union,
                    entity -> entity instanceof LivingEntity || missileBounds.intersects(entity.getBoundingBox()));
            if (observationBounds != null) {
                AssistTargetSensor.collectRaw(level, core, observationBounds, missiles, raw, policy);
            }
        } else if (observationBounds != null) {
            AssistTargetSensor.collectRaw(level, core, observationBounds,
                    level.getEntitiesOfClass(LivingEntity.class, observationBounds), raw, policy);
        }
    }

    /** Mutable copy, uncapped and in source order. Each consumer retains its own range and ranking. */
    public List<TargetObservation> observations(Vec3 origin, double range, @Nullable UUID pilotId) {
        AABB window = new AABB(origin, origin).inflate(range);
        List<TargetObservation> result = new ArrayList<>();
        for (TargetObservation observation : view(pilotId).allowed()) {
            if (window.intersects(observation.bounds())) result.add(observation);
        }
        return result;
    }

    @Nullable
    String pilotTeam(@Nullable UUID pilotId) {
        return view(pilotId).team();
    }

    private PilotView view(@Nullable UUID pilotId) {
        collect();
        if (views == null) views = new HashMap<>();
        return views.computeIfAbsent(pilotId, id -> {
            String team = EngagementPolicy.pilotTeam(level, id);
            List<TargetObservation> allowed = new ArrayList<>();
            for (TargetObservation observation : raw) {
                if (policy.isEngageable(level, core, id, team, observation.key())) allowed.add(observation);
            }
            return new PilotView(team, allowed);
        });
    }

    /** Missile-specific pilot exclusion, cone and eligibility checks belong to the tracker. */
    public Iterable<Entity> missileEntities() {
        collect();
        return missiles;
    }

    private record PilotView(@Nullable String team, List<TargetObservation> allowed) {}
}
