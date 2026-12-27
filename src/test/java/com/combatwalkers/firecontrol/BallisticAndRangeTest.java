package com.combatwalkers.firecontrol;

import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStation;
import com.combatwalkers.firecontrol.ballistics.BallisticSolver;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Plain JUnit coverage for the deterministic ballistic and range arithmetic.
 * Real CBC assembly and projectile behavior remain covered by GameTests.
 */
class BallisticAndRangeTest {
    private static final ResourceLocation ROUND =
            ResourceLocation.fromNamespaceAndPath("createbigcannons", "machine_gun_round");
    private static final Vec3 MUZZLE = Vec3.ZERO;
    private static final Vec3 AXIS = new Vec3(1.0D, 0.0D, 0.0D);

    @Test
    void materialLifetimeHorizonConvergesBeyondLegacyTwentyTicks() {
        BallisticSolver.Profile profile = new BallisticSolver.Profile(
                ROUND, 0.025D, 0.01D, 0.0D, true, "unit-test");
        Vec3 center = new Vec3(60.0D, 0.0D, 0.0D);
        Vec3 velocity = new Vec3(0.2D, 0.0D, 0.0D);
        AABB bounds = new AABB(59.5D, -0.9D, -0.5D, 60.5D, 0.9D, 0.5D);

        BallisticSolver.Solution bounded = BallisticSolver.solve(
                new BallisticSolver.Request(MUZZLE, AXIS, 3.0D, center, velocity, bounds),
                ROUND, profile);
        assertFalse(bounded.converged(), "legacy 20-tick horizon must not claim convergence");
        assertFalse(bounded.allowsFire(), "an unconverged solution must never allow fire");
        assertEquals(BallisticSolver.DEFAULT_PREDICTION_TICKS, bounded.flightTicks());

        BallisticSolver.Solution extended = BallisticSolver.solve(
                new BallisticSolver.Request(MUZZLE, AXIS, 3.0D, center, velocity, bounds, 60),
                ROUND, profile);
        assertTrue(extended.converged());
        assertTrue(extended.allowsFire());
        assertEquals(BallisticSolver.Mode.FULL, extended.mode());
        assertTrue(extended.flightTicks() > BallisticSolver.DEFAULT_PREDICTION_TICKS);
        assertTrue(extended.flightTicks() <= 60.0D);
        assertEquals(center.x + velocity.x * extended.flightTicks(), extended.aimPoint().x, 1.0E-6D);
        assertEquals(BallisticSolver.dropAt(profile, extended.flightTicks(), profile.gravity()),
                extended.aimPoint().y, 1.0E-6D);
    }

    @Test
    void unreachableRangeAtHorizonRemainsTrackingOnly() {
        BallisticSolver.Profile profile = new BallisticSolver.Profile(
                ROUND, 0.025D, 0.01D, 0.0D, true, "unit-test");
        BallisticSolver.Request request = new BallisticSolver.Request(
                MUZZLE, AXIS, 3.0D, new Vec3(1000.0D, 0.0D, 0.0D), Vec3.ZERO,
                new AABB(999.5D, -0.9D, -0.5D, 1000.5D, 0.9D, 0.5D), 60);

        BallisticSolver.Solution solution = BallisticSolver.solve(request, ROUND, profile);

        assertEquals(BallisticSolver.Mode.FULL, solution.mode());
        assertFalse(solution.converged());
        assertFalse(solution.allowsFire());
        assertEquals(60.0D, solution.flightTicks());
        assertTrue(Double.isFinite(solution.aimPoint().x));
        assertTrue(Double.isFinite(solution.aimPoint().y));
        assertTrue(Double.isFinite(solution.aimPoint().z));
    }

    @Test
    void autonomousCbcRangeIsMaterialRangeCappedAtSixtyFour() {
        assertEquals(64.0D, CbcCannonMountStation.MAX_AUTONOMOUS_ENGAGEMENT_RANGE);
        assertEquals(64.0D, CbcCannonMountStation.autonomousEngagementRange(10.0D, 100));
        assertEquals(33.0D, CbcCannonMountStation.autonomousEngagementRange(3.0D, 11));
        assertEquals(0.0D, CbcCannonMountStation.autonomousEngagementRange(0.0D, 60));
        assertEquals(0.0D, CbcCannonMountStation.autonomousEngagementRange(Double.NaN, 60));
    }
}
