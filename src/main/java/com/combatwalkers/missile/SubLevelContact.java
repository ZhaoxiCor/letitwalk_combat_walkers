package com.combatwalkers.missile;

import com.combatwalkers.iff.IffService;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** A null point uses the member's live plot center. Only surface hits need coordinates on the wire. */
public record SubLevelContact(int id, UUID member, @Nullable Vec3 localPoint, String displayName) {
    public SubLevelContact(int id, UUID member, @Nullable Vec3 localPoint) {
        this(id, member, localPoint, "");
    }

    public SubLevelContact {
        if (id >= 0 || member == null || displayName == null || displayName.length() > IffService.MAX_NAME_LENGTH
                || localPoint != null && (!Double.isFinite(localPoint.x)
                || !Double.isFinite(localPoint.y) || !Double.isFinite(localPoint.z))) {
            throw new IllegalArgumentException("Invalid sub-level contact");
        }
    }

    SubLevelContact withDisplayName(String name) {
        return displayName.equals(name) ? this : new SubLevelContact(id, member, localPoint, name);
    }

    /** Plot bounds include both end blocks. The client's swept world bounds lag during motion. */
    @Nullable
    public static Vec3 localCenter(SubLevel member) {
        var bounds = member.getPlot().getBoundingBox();
        if (bounds == null) return null;
        return new Vec3((bounds.minX() + 1.0 + bounds.maxX()) * 0.5,
                (bounds.minY() + 1.0 + bounds.maxY()) * 0.5,
                (bounds.minZ() + 1.0 + bounds.maxZ()) * 0.5);
    }
}
