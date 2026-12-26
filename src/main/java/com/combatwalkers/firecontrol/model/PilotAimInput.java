package com.combatwalkers.firecontrol.model;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

/**
 * Transient pilot crosshair ray captured server-side from the controlling
 * player. It is intentionally separate from the direct aim point: tools keep
 * consuming the direct point while weapons can use the selected assist target.
 */
public record PilotAimInput(Vec3 origin, Vec3 direction, @Nullable UUID pilotId, long gameTime) {
    public PilotAimInput {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(direction, "direction");
    }

    public boolean validAt(long now, int maxAgeTicks) {
        return gameTime <= now && now - gameTime <= maxAgeTicks
                && finite(origin) && finite(direction) && direction.lengthSqr() > 1.0E-8D;
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
}
