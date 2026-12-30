package com.combatwalkers.firecontrol;

import com.combatwalkers.armament.compat.createbigcannons.CbcMuzzlePose;
import com.combatwalkers.firecontrol.ballistics.BallisticPath;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BallisticPathTest {
    private static final double EPS = 1.0E-9D;

    @Test
    void integratesCbcMidpointPositionAndLinearDragForces() {
        List<BallisticPath.Segment> path = BallisticPath.simulate(
                new Vec3(0.0D, 10.0D, 0.0D), new Vec3(3.0D, 2.0D, -1.0D),
                0.025D, 0.01D, 2);

        assertEquals(2, path.size());
        assertVec(new Vec3(0.0D, 10.0D, 0.0D), path.get(0).from());
        assertVec(new Vec3(2.985D, 11.9775D, -0.995D), path.get(0).to());
        assertVec(new Vec3(2.985D, 11.9775D, -0.995D), path.get(1).from());
        assertVec(new Vec3(5.94015D, 13.910225D, -1.98005D), path.get(1).to());
    }

    @Test
    void zeroGravityZeroDragIsExactStraightLineMotion() {
        List<BallisticPath.Segment> path = BallisticPath.simulate(
                new Vec3(1.0D, 2.0D, 3.0D), new Vec3(4.0D, 0.0D, -2.0D), 0.0D, 0.0D, 3);

        assertEquals(3, path.size());
        assertVec(new Vec3(5.0D, 2.0D, 1.0D), path.get(0).to());
        assertVec(new Vec3(9.0D, 2.0D, -1.0D), path.get(1).to());
        assertVec(new Vec3(13.0D, 2.0D, -3.0D), path.get(2).to());
    }

    @Test
    void gravityDropsThePathBelowAFlatProjectile() {
        List<BallisticPath.Segment> falling = BallisticPath.simulate(
                Vec3.ZERO, new Vec3(5.0D, 0.0D, 0.0D), 0.025D, 0.01D, 10);
        List<BallisticPath.Segment> flat = BallisticPath.simulate(
                Vec3.ZERO, new Vec3(5.0D, 0.0D, 0.0D), 0.0D, 0.01D, 10);

        assertEquals(10, falling.size());
        assertEquals(flat.get(9).to().x, falling.get(9).to().x, EPS);
        assertEquals(0.0D, flat.get(9).to().y, EPS);
        assertEquals(-1.2150411584401168D, falling.get(9).to().y, EPS);
    }

    @Test
    void rejectsInvalidProjectileParameters() {
        assertThrows(IllegalArgumentException.class,
                () -> BallisticPath.simulate(Vec3.ZERO, Vec3.ZERO, -1.0D, 0.01D, 1));
        assertThrows(IllegalArgumentException.class,
                () -> BallisticPath.simulate(Vec3.ZERO, Vec3.ZERO, 0.0D, 1.0D, 1));
        assertThrows(IllegalArgumentException.class,
                () -> BallisticPath.simulate(Vec3.ZERO, Vec3.ZERO, 0.0D, 0.0D, -1));
        assertThrows(IllegalArgumentException.class,
                () -> BallisticPath.simulate(new Vec3(Double.NaN, 0.0D, 0.0D),
                        Vec3.ZERO, 0.0D, 0.0D, 1));
    }

    @Test
    void muzzlePoseCarriesFamilySpecificCbcSpawnBackoff() {
        Vec3 reference = new Vec3(4.0D, 5.0D, 6.0D);
        Vec3 axis = new Vec3(0.0D, 0.0D, 1.0D);

        CbcMuzzlePose autocannon = new CbcMuzzlePose(reference, axis);
        CbcMuzzlePose bigCannon = new CbcMuzzlePose(reference, axis, CbcMuzzlePose.BIG_CANNON_SPAWN_BACKOFF);

        assertEquals(1.5D, autocannon.spawnBackoff(), EPS);
        assertEquals(2.0D, bigCannon.spawnBackoff(), EPS);
        assertVec(new Vec3(4.0D, 5.0D, 4.5D), autocannon.spawnPoint());
        assertVec(new Vec3(4.0D, 5.0D, 4.0D), bigCannon.spawnPoint());
    }

    private static void assertVec(Vec3 expected, Vec3 actual) {
        assertEquals(expected.x, actual.x, EPS);
        assertEquals(expected.y, actual.y, EPS);
        assertEquals(expected.z, actual.z, EPS);
    }
}
