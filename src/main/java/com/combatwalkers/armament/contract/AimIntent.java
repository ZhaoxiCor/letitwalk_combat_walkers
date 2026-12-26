package com.combatwalkers.armament.contract;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Neutral pilot aiming intent. Phase one deliberately carries only direct
 * crosshair aiming; tracked and radar targets can become other permits later
 * without changing station execution contracts.
 */
public sealed interface AimIntent permits AimIntent.None, AimIntent.Direct {
    AimIntent NONE = new None();

    static AimIntent fromNullable(@Nullable Vec3 point) {
        return point == null ? NONE : new Direct(point);
    }

    @Nullable
    default Vec3 pointOrNull() {
        return this instanceof Direct direct ? direct.point() : null;
    }

    record None() implements AimIntent {
    }

    record Direct(Vec3 point) implements AimIntent {
        public Direct {
            Objects.requireNonNull(point, "point");
        }
    }
}
