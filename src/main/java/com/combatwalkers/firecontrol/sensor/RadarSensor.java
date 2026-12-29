package com.combatwalkers.firecontrol.sensor;

import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Shared walker radar scanner. It performs one bounded candidate query and
 * filters by the existing engagement policy, spherical range and horizontal
 * forward field of view. No line-of-sight test is performed here: detection
 * behind cover is allowed, while each weapon still checks its own firing line.
 */
public final class RadarSensor {
    private RadarSensor() {
    }

    public static RadarScan scan(ServerLevel level, WalkerCoreBlockEntity core, RadarCapability capability,
                                 @Nullable UUID pilotId, @Nullable String ownTeam,
                                 EngagementPolicy policy, long gameTime) {
        return scan(level, core, capability, pilotId, ownTeam, policy, gameTime, null);
    }

    public static RadarScan scan(ServerLevel level, WalkerCoreBlockEntity core, RadarCapability capability,
                                 @Nullable UUID pilotId, @Nullable String ownTeam,
                                 EngagementPolicy policy, long gameTime, @Nullable TargetCandidates pool) {
        RadarGeometry.Frame frame = RadarGeometry.frame(level, core);
        if (pool == null) {
            pool = new TargetCandidates(level, core, policy);
            pool.include(frame.origin(), capability.range());
        }
        List<TargetObservation> candidates = pool.observations(frame.origin(), capability.range(), pilotId);
        boolean differentTeam = !Objects.equals(ownTeam, pool.pilotTeam(pilotId));
        // Only walkers have extra autonomous IFF unless the caller overrides the pilot's team.
        candidates.removeIf(observation -> !capability.inEnvelope(frame.origin(), frame.forward(), observation.center())
                || ((differentTeam || observation.key().kind() == AssistTargetKind.COMBAT_WALKER)
                && !policy.isEngageableForAutonomous(level, core, pilotId, ownTeam, observation.key())));
        candidates.sort(Comparator
                .comparingDouble((TargetObservation observation) ->
                        observation.center().distanceToSqr(frame.origin()))
                .thenComparing(observation -> observation.key().kind())
                .thenComparing(observation -> observation.key().id()));
        Map<AssistTargetKey, TargetObservation> observations = new LinkedHashMap<>();
        for (TargetObservation observation : candidates) {
            if (observations.size() >= capability.maxTracks()) {
                break;
            }
            observations.putIfAbsent(observation.key(), observation);
        }
        return new RadarScan(gameTime, capability, frame.origin(), frame.forward(), frame.frameYaw(), observations);
    }

    /**
     * Current world centre for living/player targets so a firing check does
     * not rely solely on the last scan position. Composite bodies keep their
     * last observed centre until the next shared sensor cycle.
     */
    @Nullable
    static Vec3 liveCenter(ServerLevel level, AssistTargetKey key, Vec3 fallback) {
        switch (key.kind()) {
            case LIVING, PLAYER -> {
                Entity entity = level.getEntity(key.id());
                if (entity instanceof LivingEntity living && !living.isRemoved() && living.isAlive()) {
                    return living.getBoundingBox().getCenter();
                }
                return null;
            }
            case COMBAT_WALKER, SABLELIFE -> {
                return fallback;
            }
        }
        return fallback;
    }
}
