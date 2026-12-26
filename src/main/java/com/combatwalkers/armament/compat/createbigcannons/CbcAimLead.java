package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.armament.contract.AimIntent;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Pure per-family resolution of the coordinator's aim intent into the single
 * logical world-space point a CBC cannon station should aim at (PLAN 6.3).
 *
 * <ul>
 *     <li>{@link AimIntent.Direct}: the crosshair point is used verbatim.</li>
 *     <li>{@link AimIntent.None}: no target ({@code null}).</li>
 *     <li>{@link AimIntent.Assisted} for autocannons: first-order lead through
 *     {@link AimIntent.Assisted#aimPointFor(double)} with the muzzle speed
 *     derived from the installed autocannon material and barrel count. A
 *     missing/unresolved speed is represented as {@code 0}, which degrades to
 *     the locked target point without any prediction.</li>
 *     <li>{@link AimIntent.Assisted} for big cannons: the locked target point
 *     without lead. CBC derives a big cannon's muzzle velocity from the
 *     actually loaded propellant and projectile inside {@code fireShot}, so a
 *     constant guessed speed would systematically over-lead.</li>
 * </ul>
 *
 * <p>The returned value is always a logical world-space position. No Sable
 * plot-frame conversion happens here: the mount bridge converts the same
 * world point for both aiming and the alignment check.</p>
 */
public final class CbcAimLead {
    private CbcAimLead() {
    }

    /**
     * Resolves the world-space aim point for a classified cannon head.
     */
    @Nullable
    public static Vec3 resolve(AimIntent aim, CbcCannonHeadClassifier.Head head) {
        Objects.requireNonNull(aim, "aim");
        Objects.requireNonNull(head, "head");
        return resolve(aim, head.family(), head.autocannonLeadSpeed());
    }

    /**
     * Family/speed overload kept free of world state so the lead rules can be
     * tested as pure logic.
     *
     * @param autocannonLeadSpeed autocannon muzzle speed in blocks per tick;
     *                            values {@code <= 0} (or non-finite) mean the
     *                            speed is unavailable and no lead is applied
     */
    @Nullable
    public static Vec3 resolve(AimIntent aim, CbcCannonHeadClassifier.Family family, double autocannonLeadSpeed) {
        Objects.requireNonNull(aim, "aim");
        Objects.requireNonNull(family, "family");
        return switch (aim) {
            case AimIntent.None none -> null;
            case AimIntent.Direct direct -> direct.point();
            case AimIntent.Assisted assisted -> {
                if (family == CbcCannonHeadClassifier.Family.AUTOCANNON
                        && Double.isFinite(autocannonLeadSpeed) && autocannonLeadSpeed > 0.0D) {
                    yield assisted.aimPointFor(autocannonLeadSpeed);
                }
                // Big cannons never lead; an autocannon without a resolved
                // muzzle speed degrades to the locked target point.
                yield assisted.point();
            }
        };
    }
}
