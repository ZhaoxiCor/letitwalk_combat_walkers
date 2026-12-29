package com.combatwalkers.missile;

import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** A negative cockpit-local id represents a connected component, never a Minecraft entity.
 * The selected surface point moves with its member's pose between radar sweeps. */
public record SubLevelContact(int id, UUID member, Vec3 localPoint) {
    public SubLevelContact {
        if (id >= 0 || member == null || !Double.isFinite(localPoint.x)
                || !Double.isFinite(localPoint.y) || !Double.isFinite(localPoint.z)) {
            throw new IllegalArgumentException("Invalid sub-level contact");
        }
    }
}
