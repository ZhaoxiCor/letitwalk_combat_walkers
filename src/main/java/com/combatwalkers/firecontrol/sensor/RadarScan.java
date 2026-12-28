package com.combatwalkers.firecontrol.sensor;

import com.combatwalkers.firecontrol.model.AssistTargetKey;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * One completed radar observation cycle. Only keys present in
 * {@link #observations()} are radar-eligible; predicted general-purpose
 * tracks are not included here.
 */
public record RadarScan(long gameTime, RadarCapability capability, Vec3 origin, Vec3 forward,
                        float frameYaw, Map<AssistTargetKey, TargetObservation> observations) {
    public RadarScan {
        Objects.requireNonNull(capability, "capability");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(forward, "forward");
        Objects.requireNonNull(observations, "observations");
        if (!Float.isFinite(frameYaw)) {
            throw new IllegalArgumentException("frameYaw must be finite: " + frameYaw);
        }
        observations = Collections.unmodifiableMap(new LinkedHashMap<>(observations));
    }

    public boolean observes(AssistTargetKey key) {
        return observations.containsKey(key);
    }

    /**
     * Rechecks a previously observed target against the walker's current pose
     * and the target's current world position (for ordinary living targets).
     * A target outside the fresh envelope is denied fire even between scans.
     */
    public boolean stillInEnvelope(ServerLevel level, WalkerCoreBlockEntity core, AssistTargetKey key) {
        TargetObservation observation = observations.get(key);
        if (observation == null) {
            return false;
        }
        Vec3 center = RadarSensor.liveCenter(level, key, observation.center());
        if (center == null) {
            return false;
        }
        RadarGeometry.Frame current = RadarGeometry.frame(level, core);
        return capability.inEnvelope(current.origin(), current.forward(), center);
    }
}
