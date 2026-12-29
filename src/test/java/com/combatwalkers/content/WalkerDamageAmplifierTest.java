package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WalkerDamageAmplifierTest {
    private static final double EPS = 1.0E-9D;
    private static final WalkerEquipmentSlot ACTIVE_SHIELD = WalkerEquipmentSlot.ADAPTIVE_SHIELD_AMPLIFIER;
    private static final WalkerEquipmentSlot ACTIVE_ARMOR = WalkerEquipmentSlot.REACTIVE_ARMOR_AMPLIFIER;
    private static final WalkerEquipmentSlot PASSIVE_SHIELD = WalkerEquipmentSlot.SELF_TUNING_SHIELD_MASK;
    private static final WalkerEquipmentSlot PASSIVE_ARMOR = WalkerEquipmentSlot.VOLTAGE_NANOFILM;

    @Test
    void amplifierTableMatchesRequestedLoadsEnergyReductionAndDuration() {
        assertAmplifier(ACTIVE_SHIELD, 2.0D, 1.0D, 2.0D, 0.25D, 100, true, true);
        assertAmplifier(ACTIVE_ARMOR, 1.0D, 1.0D, 2.0D, 0.25D, 100, true, false);
        assertAmplifier(PASSIVE_SHIELD, 2.0D, 1.0D, 0.0D, 0.10D, 0, false, true);
        assertAmplifier(PASSIVE_ARMOR, 1.0D, 1.0D, 0.0D, 0.10D, 0, false, false);

        // The four new slots are amps, not the six restorative health blocks.
        for (WalkerEquipmentSlot slot : new WalkerEquipmentSlot[]{ACTIVE_SHIELD, ACTIVE_ARMOR,
                PASSIVE_SHIELD, PASSIVE_ARMOR}) {
            assertFalse(slot.isHealthEquipment(), slot.name());
            assertTrue(slot.isAmplifier(), slot.name());
            assertEquals(slot.isRedstoneAmplifier(), slot.isCyclicEquipment(), slot.name());
        }
        assertEquals(100, ACTIVE_SHIELD.cycleTicks());
        assertEquals(100, ACTIVE_ARMOR.cycleTicks());
        assertEquals(0, PASSIVE_SHIELD.cycleTicks());
        assertEquals(0, PASSIVE_ARMOR.cycleTicks());
    }

    @Test
    void redstoneShieldAmplifierPaysAndKeepsFiveSecondWindowThroughPowerLoss() {
        CombatWalkerState state = new CombatWalkerState();
        WalkerEquipmentRules.Snapshot snapshot = Snapshots.of(ACTIVE_SHIELD);
        WalkerEquipmentState equipment = installed(ACTIVE_SHIELD);

        // Unpowered and idle: no payment, no benefit.
        assertEquals(0, WalkerHealthEquipment.tick(state, ACTIVE_SHIELD, 0, false));
        assertEquals(10.0D, state.capacitance(), EPS);
        assertEquals(1.0D, WalkerDamageReduction.shieldMultiplier(snapshot, equipment), EPS);

        int cooldown = WalkerHealthEquipment.tick(state, ACTIVE_SHIELD, 0, true);
        assertEquals(100, cooldown);
        assertEquals(8.0D, state.capacitance(), EPS);
        assertTrue(equipment.setCooldownTicks(ACTIVE_SHIELD, cooldown));
        assertEquals(0.75D, WalkerDamageReduction.shieldMultiplier(snapshot, equipment), EPS);
        assertEquals(1.0D, WalkerDamageReduction.armorMultiplier(snapshot, equipment), EPS);
        // The amplifier never restores or damages the pools themselves.
        assertEquals(10.0D, state.shield(), EPS);
        assertEquals(10.0D, state.armor(), EPS);

        // Simulate 40 ticks unpowered: cooldown keeps running and the benefit
        // is still active; no second payment and no retrigger.
        for (int i = 0; i < 40; i++) {
            cooldown = WalkerHealthEquipment.tick(state, ACTIVE_SHIELD, cooldown, i % 2 == 0);
            assertTrue(equipment.setCooldownTicks(ACTIVE_SHIELD, cooldown));
        }
        assertEquals(60, cooldown);
        assertEquals(8.0D, state.capacitance(), EPS);
        assertEquals(0.75D, WalkerDamageReduction.shieldMultiplier(snapshot, equipment), EPS);

        // Let the window run completely out unpowered: benefit ends, idle.
        for (int i = 0; i < 59; i++) {
            cooldown = WalkerHealthEquipment.tick(state, ACTIVE_SHIELD, cooldown, false);
        }
        assertEquals(1, cooldown);
        assertEquals(8.0D, state.capacitance(), EPS);
        cooldown = WalkerHealthEquipment.tick(state, ACTIVE_SHIELD, cooldown, false);
        assertEquals(0, cooldown);
        assertTrue(equipment.setCooldownTicks(ACTIVE_SHIELD, cooldown));
        assertEquals(1.0D, WalkerDamageReduction.shieldMultiplier(snapshot, equipment), EPS);
        assertEquals(0, WalkerHealthEquipment.tick(state, ACTIVE_SHIELD, 0, false));
        assertEquals(8.0D, state.capacitance(), EPS);

        // Power returns: a fresh cycle pays immediately and lasts 100 ticks.
        cooldown = WalkerHealthEquipment.tick(state, ACTIVE_SHIELD, 0, true);
        assertEquals(100, cooldown);
        assertEquals(6.0D, state.capacitance(), EPS);
    }

    @Test
    void redstoneArmorAmplifierCycleMatchesShieldAndRenewsOnlyWhenWindowEndsPowered() {
        CombatWalkerState state = new CombatWalkerState();
        WalkerEquipmentRules.Snapshot snapshot = Snapshots.of(ACTIVE_ARMOR);
        WalkerEquipmentState equipment = installed(ACTIVE_ARMOR);

        int cooldown = WalkerHealthEquipment.tick(state, ACTIVE_ARMOR, 0, true);
        assertEquals(100, cooldown);
        assertEquals(8.0D, state.capacitance(), EPS);
        assertTrue(equipment.setCooldownTicks(ACTIVE_ARMOR, cooldown));
        assertEquals(1.0D, WalkerDamageReduction.shieldMultiplier(snapshot, equipment), EPS);
        assertEquals(0.75D, WalkerDamageReduction.armorMultiplier(snapshot, equipment), EPS);

        // Power flickers during the window: cannot shorten or extend it.
        for (int i = 1; i <= 98; i++) {
            cooldown = WalkerHealthEquipment.tick(state, ACTIVE_ARMOR, cooldown, i % 3 == 0);
            assertEquals(100 - i, cooldown);
            assertEquals(8.0D, state.capacitance(), EPS, "tick " + i);
        }
        assertEquals(2, cooldown);
        // cooldown 2 -> 1 without any activation
        cooldown = WalkerHealthEquipment.tick(state, ACTIVE_ARMOR, cooldown, true);
        assertEquals(1, cooldown);
        assertEquals(8.0D, state.capacitance(), EPS);

        // At the end of the window, still powered: renew for another 100 ticks.
        cooldown = WalkerHealthEquipment.tick(state, ACTIVE_ARMOR, cooldown, true);
        assertEquals(100, cooldown);
        assertEquals(6.0D, state.capacitance(), EPS);

        // If power is off at the end instead, the benefit simply lapses.
        cooldown = WalkerHealthEquipment.tick(state, ACTIVE_ARMOR, 1, false);
        assertEquals(0, cooldown);
        assertEquals(6.0D, state.capacitance(), EPS);
    }

    @Test
    void insufficientEnergyFailsAtomicallyAndRetriesWhilePowered() {
        for (WalkerEquipmentSlot slot : new WalkerEquipmentSlot[]{ACTIVE_SHIELD, ACTIVE_ARMOR}) {
            CombatWalkerState state = new CombatWalkerState();
            assertTrue(state.spendCapacitance(9.0D)); // 1 energy left, needs 2
            assertEquals(0, WalkerHealthEquipment.tick(state, slot, 0, true), slot.name());
            assertEquals(1.0D, state.capacitance(), EPS, slot.name());
            assertEquals(10.0D, state.shield(), EPS, slot.name());
            assertEquals(10.0D, state.armor(), EPS, slot.name());

            // Retry on the next powered tick succeeds once energy is available.
            state.addCapacitance(1.0D);
            assertEquals(100, WalkerHealthEquipment.tick(state, slot, 0, true), slot.name());
            assertEquals(0.0D, state.capacitance(), EPS, slot.name());

            // A powered retry while unpowered never happens.
            assertEquals(0, WalkerHealthEquipment.tick(state, slot, 0, false), slot.name());
        }
    }

    @Test
    void passiveAmplifiersApplyConstantlyWithoutStateEnergyOrRedstone() {
        WalkerEquipmentRules.Snapshot shieldOnly = Snapshots.of(PASSIVE_SHIELD);
        assertEquals(0.90D, WalkerDamageReduction.shieldMultiplier(shieldOnly, null), EPS);
        assertEquals(1.0D, WalkerDamageReduction.armorMultiplier(shieldOnly, null), EPS);

        WalkerEquipmentRules.Snapshot armorOnly = Snapshots.of(PASSIVE_ARMOR);
        assertEquals(1.0D, WalkerDamageReduction.shieldMultiplier(armorOnly, null), EPS);
        assertEquals(0.90D, WalkerDamageReduction.armorMultiplier(armorOnly, null), EPS);

        // Both passive blocks installed and no timers at all: both apply.
        WalkerEquipmentRules.Snapshot both = Snapshots.of(PASSIVE_SHIELD, PASSIVE_ARMOR);
        assertEquals(0.90D, WalkerDamageReduction.shieldMultiplier(both, new WalkerEquipmentState()), EPS);
        assertEquals(0.90D, WalkerDamageReduction.armorMultiplier(both, new WalkerEquipmentState()), EPS);
        assertEquals(0.0D, PASSIVE_SHIELD.energyCost(), EPS);
        assertEquals(0.0D, PASSIVE_ARMOR.energyCost(), EPS);
        assertEquals(0, WalkerHealthEquipment.tick(new CombatWalkerState(), PASSIVE_SHIELD, 0, true));
        assertEquals(0, WalkerHealthEquipment.tick(new CombatWalkerState(), PASSIVE_ARMOR, 0, true));
    }

    @Test
    void reductionsOnTheSamePoolStackMultiplicatively() {
        // 25% and 10% combine to 0.75 * 0.90 = 0.675 (32.5% total), not 0.65.
        CombatWalkerState state = new CombatWalkerState();
        WalkerEquipmentState equipment = installed(ACTIVE_SHIELD, PASSIVE_SHIELD,
                ACTIVE_ARMOR, PASSIVE_ARMOR);
        WalkerEquipmentRules.Snapshot all = Snapshots.of(ACTIVE_SHIELD, PASSIVE_SHIELD,
                ACTIVE_ARMOR, PASSIVE_ARMOR);
        int shieldCooldown = WalkerHealthEquipment.tick(state, ACTIVE_SHIELD, 0, true);
        int armorCooldown = WalkerHealthEquipment.tick(state, ACTIVE_ARMOR, 0, true);
        assertTrue(equipment.setCooldownTicks(ACTIVE_SHIELD, shieldCooldown));
        assertTrue(equipment.setCooldownTicks(ACTIVE_ARMOR, armorCooldown));
        assertEquals(6.0D, state.capacitance(), EPS);
        assertEquals(0.675D, WalkerDamageReduction.shieldMultiplier(all, equipment), EPS);
        assertEquals(0.675D, WalkerDamageReduction.armorMultiplier(all, equipment), EPS);
        assertFalse(Math.abs(WalkerDamageReduction.shieldMultiplier(all, equipment) - 0.65D) < 1.0E-6D);

        // Without the active windows only the passive 10% remains.
        equipment.setCooldownTicks(ACTIVE_SHIELD, 0);
        equipment.setCooldownTicks(ACTIVE_ARMOR, 0);
        assertEquals(0.90D, WalkerDamageReduction.shieldMultiplier(all, equipment), EPS);
        assertEquals(0.90D, WalkerDamageReduction.armorMultiplier(all, equipment), EPS);

        assertEquals(0.75D, WalkerDamageReduction.stack(1.0D, 0.25D), EPS);
        assertEquals(0.675D, WalkerDamageReduction.stack(0.75D, 0.10D), EPS);
        assertEquals(0.675D, WalkerDamageReduction.stack(0.90D, 0.25D), EPS);
    }

    @Test
    void hurtAppliesPoolMultipliersSeparatelyAndClampsOverflow() {
        // Shield-only reduction: 4 * 0.675 = 2.7 removed from shield.
        CombatWalkerState shieldHit = new CombatWalkerState();
        assertTrue(shieldHit.hurt(4.0D, 0.675D, 1.0D));
        assertEquals(7.3D, shieldHit.shield(), EPS);
        assertEquals(10.0D, shieldHit.armor(), EPS);

        // Armor-only reduction: shield 0, armor takes 4 * 0.675 = 2.7.
        CombatWalkerState armorHit = new CombatWalkerState();
        assertTrue(armorHit.hurt(10.0D)); // shield to 0, armor still 10
        assertTrue(armorHit.hurt(4.0D, 1.0D, 0.675D));
        assertEquals(0.0D, armorHit.shield(), EPS);
        assertEquals(7.3D, armorHit.armor(), EPS);

        // Partial shield absorption then armor overflow: shield 2, armor 10.
        // shield takes 10 * 0.675 = 6.75 -> absorbs 2, overflow 4.75;
        // armor takes 4.75 * 0.675 = 3.20625 -> armor 6.79375.
        CombatWalkerState overflow = new CombatWalkerState();
        assertTrue(overflow.hurt(8.0D));
        assertEquals(2.0D, overflow.shield(), EPS);
        assertTrue(overflow.hurt(10.0D, 0.675D, 0.675D));
        assertEquals(0.0D, overflow.shield(), EPS);
        assertEquals(6.79375D, overflow.armor(), EPS);
        assertFalse(overflow.isDestroyed());

        // Legacy single-argument call is unchanged (multipliers of 1.0).
        CombatWalkerState legacy = new CombatWalkerState();
        assertTrue(legacy.hurt(8.0D));
        assertTrue(legacy.hurt(12.0D)); // 2 shield + 10 overflow armor
        assertEquals(0.0D, legacy.armor(), EPS);
        assertTrue(legacy.isDestroyed());

        // A reduced hit can still destroy the walker; clamping never revives.
        CombatWalkerState destroyed = new CombatWalkerState();
        assertTrue(destroyed.hurt(10.0D)); // shield 0
        assertTrue(destroyed.hurt(9.0D, 1.0D, 1.0D)); // armor 1
        assertTrue(destroyed.hurt(2.0D, 1.0D, 0.675D)); // 1.35 damage > 1 armor
        assertEquals(0.0D, destroyed.armor(), EPS);
        assertTrue(destroyed.isDestroyed());

        // Invalid multipliers are sanitized: non-finite means no reduction,
        // negative means no reduction, and >1 cannot amplify damage.
        assertEquals(1.0D, WalkerDamageReduction.sanitizeMultiplier(Double.NaN), EPS);
        assertEquals(1.0D, WalkerDamageReduction.sanitizeMultiplier(-2.0D), EPS);
        assertEquals(1.0D, WalkerDamageReduction.sanitizeMultiplier(5.0D), EPS);
        assertEquals(0.0D, WalkerDamageReduction.sanitizeMultiplier(0.0D), EPS);
        CombatWalkerState sanitized = new CombatWalkerState();
        assertTrue(sanitized.hurt(4.0D, -1.0D, Double.POSITIVE_INFINITY));
        assertEquals(6.0D, sanitized.shield(), EPS);
    }

    @Test
    void activeAmplifierTimerPersistsInNbtAndClearsWithItsBlock() {
        WalkerEquipmentState state = new WalkerEquipmentState();
        BlockPos pos = new BlockPos(3, 64, -7);
        assertTrue(state.setPosition(ACTIVE_SHIELD, pos));
        assertTrue(state.setPosition(ACTIVE_ARMOR, pos.offset(1, 0, 0)));
        assertTrue(state.setCooldownTicks(ACTIVE_SHIELD, 100));
        assertEquals(100, state.cooldownTicks(ACTIVE_SHIELD));
        assertTrue(state.setCooldownTicks(ACTIVE_ARMOR, 250)); // clamped to 100
        assertEquals(100, state.cooldownTicks(ACTIVE_ARMOR));
        assertFalse(state.setCooldownTicks(PASSIVE_SHIELD, 10));
        assertFalse(state.setCooldownTicks(PASSIVE_ARMOR, 10));
        assertEquals(0, state.cooldownTicks(PASSIVE_SHIELD));

        CompoundTag saved = state.save(null);
        assertTrue(saved.contains("Cooldown_" + ACTIVE_SHIELD.serializedName()));
        WalkerEquipmentState loaded = WalkerEquipmentState.load(saved, null);
        assertEquals(pos, loaded.position(ACTIVE_SHIELD));
        assertEquals(100, loaded.cooldownTicks(ACTIVE_SHIELD));
        assertEquals(100, loaded.cooldownTicks(ACTIVE_ARMOR));
        assertEquals(0.75D, WalkerDamageReduction.shieldMultiplier(Snapshots.of(ACTIVE_SHIELD), loaded), EPS);
        assertEquals(0.75D, WalkerDamageReduction.armorMultiplier(Snapshots.of(ACTIVE_ARMOR), loaded), EPS);

        // Removing or replacing the block kills that slot's running benefit.
        WalkerEquipmentRules.Snapshot both = Snapshots.of(ACTIVE_SHIELD, ACTIVE_ARMOR);
        assertTrue(loaded.setPosition(ACTIVE_SHIELD, null));
        assertEquals(0, loaded.cooldownTicks(ACTIVE_SHIELD));
        assertEquals(1.0D, WalkerDamageReduction.shieldMultiplier(both, loaded), EPS);
        assertEquals(0.75D, WalkerDamageReduction.armorMultiplier(both, loaded), EPS);
        assertTrue(loaded.setPosition(ACTIVE_ARMOR, pos.offset(5, 0, 0)));
        assertEquals(0, loaded.cooldownTicks(ACTIVE_ARMOR));
        assertEquals(1.0D, WalkerDamageReduction.armorMultiplier(both, loaded), EPS);
    }

    private static void assertAmplifier(WalkerEquipmentSlot slot, double cpu, double powerGrid,
                                        double energy, double reduction, int durationTicks,
                                        boolean redstone, boolean shield) {
        assertEquals(cpu, slot.cpuLoad(), EPS, slot.name());
        assertEquals(powerGrid, slot.powerGridLoad(), EPS, slot.name());
        assertEquals(energy, slot.energyCost(), EPS, slot.name());
        assertEquals(reduction, slot.damageReduction(), EPS, slot.name());
        assertEquals(durationTicks, slot.durationTicks(), slot.name());
        assertEquals(redstone, slot.isRedstoneAmplifier(), slot.name());
        assertEquals(!redstone, slot.isPassiveAmplifier(), slot.name());
        assertEquals(shield, slot.isShieldAmplifier(), slot.name());
        assertEquals(!shield, slot.isArmorAmplifier(), slot.name());
        assertEquals(slot, WalkerEquipmentSlot.byName(slot.serializedName()), slot.name());
    }

    private static WalkerEquipmentState installed(WalkerEquipmentSlot... slots) {
        WalkerEquipmentState state = new WalkerEquipmentState();
        for (int i = 0; i < slots.length; i++) {
            assertTrue(state.setPosition(slots[i], new BlockPos(i, 64, i)));
        }
        return state;
    }

    /** Snapshot helper independent of any world; positions are placeholders. */
    private static final class Snapshots {
        private Snapshots() {
        }

        static WalkerEquipmentRules.Snapshot of(WalkerEquipmentSlot... slots) {
            EnumMap<WalkerEquipmentSlot, BlockPos> positions = new EnumMap<>(WalkerEquipmentSlot.class);
            for (int i = 0; i < slots.length; i++) {
                positions.put(slots[i], new BlockPos(i, 64, i));
            }
            return new WalkerEquipmentRules.Snapshot(positions);
        }
    }
}
