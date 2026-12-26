package com.combatwalkers.armament.contract;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Neutral pilot aiming intent. Direct carries the crosshair point; Assisted
 * carries a resolved crosshair-assist lock whose lead is solved per weapon.
 */
public sealed interface AimIntent permits AimIntent.None, AimIntent.Direct, AimIntent.Assisted {
    AimIntent NONE = new None();

    static AimIntent fromNullable(@Nullable Vec3 point) {
        return point == null ? NONE : new Direct(point);
    }

    @Nullable
    default Vec3 pointOrNull() {
        return switch (this) {
            case Direct direct -> direct.point();
            case Assisted assisted -> assisted.point();
            case None ignored -> null;
        };
    }

    record None() implements AimIntent {
    }

    record Direct(Vec3 point) implements AimIntent {
        public Direct {
            Objects.requireNonNull(point, "point");
        }
    }

    /**
     * @param point            resolved visible target point before lead
     * @param velocityPerTick  estimated target velocity for first-order lead
     * @param observerEye      pilot eye position used for range/flight time
     */
    record Assisted(Vec3 point, Vec3 velocityPerTick, Vec3 observerEye) implements AimIntent {
        private static final double MAX_LEAD_TICKS = 20.0D;

        public Assisted {
            Objects.requireNonNull(point, "point");
            Objects.requireNonNull(velocityPerTick, "velocityPerTick");
            Objects.requireNonNull(observerEye, "observerEye");
        }

        /**
         * @param projectileSpeed blocks per tick; zero or negative means hitscan
         */
        public Vec3 aimPointFor(double projectileSpeed) {
            if (!(projectileSpeed > 1.0E-6D) || velocityPerTick.lengthSqr() < 1.0E-9D) {
                return point;
            }
            double distance = point.distanceTo(observerEye);
            double leadTicks = Math.min(MAX_LEAD_TICKS, distance / projectileSpeed);
            return point.add(velocityPerTick.scale(leadTicks));
        }
    }
}
