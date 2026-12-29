package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WalkerMinerTest {
    private static final double EPS = 1.0E-9D;
    private static final WalkerEquipmentSlot LASER = WalkerEquipmentSlot.MINING_LASER;
    private static final WalkerEquipmentSlot SURFACE = WalkerEquipmentSlot.SURFACE_MINER;

    @Test
    void minerProfilesMatchRequestedLoadsCostsRangeFiltersConcurrencyAndSpeed() {
        assertMiner(LASER, "combat_walker_mining_laser", "MiningLaserPos",
                2.0D, 4.0D, 0.2D, 32.0D, 3, 1, 8.0F);
        assertMiner(SURFACE, "combat_walker_surface_miner", "SurfaceMinerPos",
                5.0D, 10.0D, 0.1D, 16.0D, 9, 4, 6.0F);
        assertEquals(14.0D, LASER.powerGridLoad() + SURFACE.powerGridLoad(), EPS);
        assertEquals(7.0D, LASER.cpuLoad() + SURFACE.cpuLoad(), EPS);
    }

    @Test
    void progressUsesHardnessFormulaWithDiamondTierAndRequestedToolSpeed() {
        // Vanilla: toolSpeed / hardness / 30 when the tool is correct for drops.
        // Mining laser speed 8 breaks stone in 8.4375 ticks and ancient debris
        // (hardness 30) in 112.5 ticks.
        assertEquals(8.0D / 1.5D / 30.0D, WalkerMinerRules.progressPerTick(LASER, 1.5F), EPS);
        assertEquals(8.0D / 30.0D / 30.0D, WalkerMinerRules.progressPerTick(LASER, 30.0F), EPS);
        assertEquals(112.5D, 1.0D / WalkerMinerRules.progressPerTick(LASER, 30.0F), 1.0E-6D);
        // Surface miner speed 6: iron-tool speed but diamond harvest tier, so
        // ancient debris takes 150 ticks.
        assertEquals(6.0D / 1.5D / 30.0D, WalkerMinerRules.progressPerTick(SURFACE, 1.5F), EPS);
        assertEquals(6.0D / 30.0D / 30.0D, WalkerMinerRules.progressPerTick(SURFACE, 30.0F), EPS);
        assertEquals(150.0D, 1.0D / WalkerMinerRules.progressPerTick(SURFACE, 30.0F), 1.0E-6D);
        // Instant-break blocks complete immediately; unbreakable blocks never do.
        assertEquals(1.0D, WalkerMinerRules.progressPerTick(LASER, 0.0F), EPS);
        assertEquals(0.0D, WalkerMinerRules.progressPerTick(SURFACE, -1.0F), EPS);
        assertEquals(0.0D, WalkerMinerRules.progressPerTick(WalkerEquipmentSlot.RADAR_CONTROLLER, 1.5F), EPS);
    }

    @Test
    void rangeIsEuclideanFromMinerCentreToBlockCentreInclusive() {
        Vec3 origin = new Vec3(0.5D, 0.5D, 0.5D);
        assertTrue(WalkerMinerRules.withinRange(origin, new BlockPos(32, 0, 0), 32.0D));
        assertFalse(WalkerMinerRules.withinRange(origin, new BlockPos(33, 0, 0), 32.0D));
        assertTrue(WalkerMinerRules.withinRange(origin, new BlockPos(16, 0, 0), 16.0D));
        assertFalse(WalkerMinerRules.withinRange(origin, new BlockPos(17, 0, 0), 16.0D));
        assertTrue(WalkerMinerRules.withinRange(origin, new BlockPos(9, 9, 9), 16.0D));
        assertFalse(WalkerMinerRules.withinRange(origin, new BlockPos(10, 10, 10), 16.0D));
    }

    private static void assertMiner(WalkerEquipmentSlot slot, String id, String positionTag,
                                    double cpu, double powerGrid, double energy, double range,
                                    int filterSlots, int concurrent, float speed) {
        assertEquals(id, slot.serializedName(), slot.name());
        assertEquals(positionTag, slot.positionTag(), slot.name());
        assertEquals(cpu, slot.cpuLoad(), EPS, slot.name());
        assertEquals(cpu, slot.loadRequirement().cpu(), EPS, slot.name());
        assertEquals(powerGrid, slot.powerGridLoad(), EPS, slot.name());
        assertEquals(powerGrid, slot.loadRequirement().powerGrid(), EPS, slot.name());
        assertEquals(energy, slot.energyCost(), EPS, slot.name());
        assertEquals(range, slot.minerRange(), EPS, slot.name());
        assertEquals(filterSlots, slot.filterSlotCount(), slot.name());
        assertEquals(concurrent, slot.maxConcurrentBlocks(), slot.name());
        assertEquals(speed, slot.toolSpeed(), 0.0F, slot.name());
        assertTrue(slot.isMiner(), slot.name());
        assertFalse(slot.isHealthEquipment(), slot.name());
        assertFalse(slot.isAmplifier(), slot.name());
        assertFalse(slot.isCyclicEquipment(), slot.name());
        assertEquals(0, slot.cycleTicks(), slot.name());
        assertEquals(0.0D, slot.restoreAmount(), EPS, slot.name());
        assertSame(slot, WalkerEquipmentSlot.byName(id), slot.name());
    }
}
