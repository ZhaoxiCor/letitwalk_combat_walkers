package com.combatwalkers.content;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class CombatWalkerProjectileSweepTest {
    private static final AABB BOX = new AABB(0.0D, 0.0D, 0.0D, 2.0D, 4.0D, 2.0D);

    @Test
    void sweptSegmentEnteringBoxReportsEntryPoint() {
        Vec3 entry = CombatWalkerProjectileSweep.segmentEntry(BOX, new Vec3(-4.0D, 1.0D, 1.0D),
                new Vec3(6.0D, 1.0D, 1.0D));
        assertNotNull(entry);
        assertEquals(0.0D, entry.x, 1.0E-9D);
        assertEquals(1.0D, entry.y, 1.0E-9D);
        assertEquals(1.0D, entry.z, 1.0E-9D);
    }

    @Test
    void segmentStartingInsideBoxEntersAtStart() {
        Vec3 from = new Vec3(1.0D, 2.0D, 1.0D);
        Vec3 entry = CombatWalkerProjectileSweep.segmentEntry(BOX, from, new Vec3(10.0D, 2.0D, 1.0D));
        assertEquals(from, entry);
    }

    @Test
    void segmentMissingBoxReturnsNull() {
        assertNull(CombatWalkerProjectileSweep.segmentEntry(BOX, new Vec3(-4.0D, 5.0D, 1.0D),
                new Vec3(6.0D, 5.0D, 1.0D)));
        assertNull(CombatWalkerProjectileSweep.segmentEntry(BOX, new Vec3(-4.0D, 1.0D, 1.0D),
                new Vec3(-1.0D, 1.0D, 1.0D)));
        assertNull(CombatWalkerProjectileSweep.segmentEntry(BOX, new Vec3(-4.0D, 1.0D, 1.0D),
                new Vec3(-4.0D, 1.0D, 1.0D)));
    }

    @Test
    void diagonalSegmentReportsEntryOnNearFace() {
        Vec3 entry = CombatWalkerProjectileSweep.segmentEntry(BOX, new Vec3(-2.0D, -2.0D, -2.0D),
                new Vec3(4.0D, 4.0D, 4.0D));
        assertNotNull(entry);
        assertEquals(0.0D, entry.x, 1.0E-9D);
        assertEquals(0.0D, entry.y, 1.0E-9D);
        assertEquals(0.0D, entry.z, 1.0E-9D);
    }
}
