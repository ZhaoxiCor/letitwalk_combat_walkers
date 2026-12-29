package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WalkerHealthEquipmentTest {
    private static final double EPS = 1.0E-9D;
    private static final WalkerEquipmentSlot[] SHIELD_SLOTS = {
            WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER,
            WalkerEquipmentSlot.MEDIUM_SHIELD_RECHARGER,
            WalkerEquipmentSlot.LARGE_SHIELD_RECHARGER
    };
    private static final WalkerEquipmentSlot[] ARMOR_SLOTS = {
            WalkerEquipmentSlot.SMALL_ARMOR_REPAIRER,
            WalkerEquipmentSlot.MEDIUM_ARMOR_REPAIRER,
            WalkerEquipmentSlot.LARGE_ARMOR_REPAIRER
    };

    @Test
    void equipmentTableMatchesRequestedLoadsEnergyAndRestoreValues() {
        assertEquipment(WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER, 5.0D, 2.0D, 2.0D, 2.0D, true);
        assertEquipment(WalkerEquipmentSlot.MEDIUM_SHIELD_RECHARGER, 10.0D, 4.0D, 4.0D, 5.0D, true);
        assertEquipment(WalkerEquipmentSlot.LARGE_SHIELD_RECHARGER, 15.0D, 6.0D, 7.0D, 10.0D, true);
        assertEquipment(WalkerEquipmentSlot.SMALL_ARMOR_REPAIRER, 2.0D, 5.0D, 2.0D, 2.0D, false);
        assertEquipment(WalkerEquipmentSlot.MEDIUM_ARMOR_REPAIRER, 4.0D, 10.0D, 4.0D, 5.0D, false);
        assertEquipment(WalkerEquipmentSlot.LARGE_ARMOR_REPAIRER, 6.0D, 15.0D, 7.0D, 10.0D, false);
        assertEquals(40, WalkerHealthEquipment.COOLDOWN_TICKS);
        assertEquals(2.0D, WalkerHealthEquipment.COOLDOWN_SECONDS, EPS);
        assertFalse(WalkerEquipmentSlot.RADAR_CONTROLLER.isHealthEquipment());
        assertFalse(WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER.isHealthEquipment());
    }

    @Test
    void shieldRechargersActImmediatelyAndRepeatEveryFortyTicks() {
        for (WalkerEquipmentSlot slot : SHIELD_SLOTS) {
            CombatWalkerState state = damagedShield(6.0D); // shield 4 / armor 10 / energy 10
            int cooldown = WalkerHealthEquipment.tick(state, slot, 0, true);
            assertEquals(40, cooldown, slot.name());
            assertEquals(Math.min(10.0D, 4.0D + slot.restoreAmount()), state.shield(), EPS, slot.name());
            assertEquals(10.0D - slot.energyCost(), state.capacitance(), EPS, slot.name());
            assertEquals(10.0D, state.armor(), EPS, slot.name());

            reduceShieldTo(state, 2.0D);
            double energyAfterFirst = state.capacitance();
            for (int i = 1; i < 40; i++) {
                cooldown = WalkerHealthEquipment.tick(state, slot, cooldown, true);
            }
            assertEquals(1, cooldown, slot.name());
            assertEquals(2.0D, state.shield(), EPS, slot.name());
            assertEquals(energyAfterFirst, state.capacitance(), EPS, slot.name());

            refillEnergy(state);
            cooldown = WalkerHealthEquipment.tick(state, slot, cooldown, true);
            assertEquals(40, cooldown, slot.name());
            assertEquals(Math.min(10.0D, 2.0D + slot.restoreAmount()), state.shield(), EPS, slot.name());
            assertEquals(10.0D - slot.energyCost(), state.capacitance(), EPS, slot.name());
        }
    }

    @Test
    void armorRepairersPayOnStartThenRestoreAfterWindup() {
        for (WalkerEquipmentSlot slot : ARMOR_SLOTS) {
            CombatWalkerState state = damagedArmor(9.0D); // armor 1 / shield 0 / energy 10
            int cooldown = WalkerHealthEquipment.tick(state, slot, 0, true);
            assertEquals(40, cooldown, slot.name());
            assertEquals(1.0D, state.armor(), EPS, slot.name());
            // The full energy cost is paid when the cycle starts, before the
            // armor is restored at the end of the windup.
            assertEquals(10.0D - slot.energyCost(), state.capacitance(), EPS, slot.name());

            for (int i = 1; i < 40; i++) {
                cooldown = WalkerHealthEquipment.tick(state, slot, cooldown, true);
                assertEquals(1.0D, state.armor(), EPS, slot.name() + " tick " + i);
                assertEquals(10.0D - slot.energyCost(), state.capacitance(), EPS, slot.name() + " tick " + i);
            }
            assertEquals(1, cooldown, slot.name());
            // Enough energy for the next upfront payment so the completion
            // tick restores armor and immediately starts the next paid cycle.
            refillEnergy(state);
            cooldown = WalkerHealthEquipment.tick(state, slot, cooldown, true);
            assertEquals(40, cooldown, slot.name());
            assertEquals(Math.min(10.0D, 1.0D + slot.restoreAmount()), state.armor(), EPS, slot.name());
            assertEquals(10.0D - slot.energyCost(), state.capacitance(), EPS, slot.name());

            // The next activation is another full two-second wind-up with its
            // own upfront payment, not an immediate heal on the following tick.
            reduceArmorTo(state, 1.0D);
            refillEnergy(state);
            for (int i = 1; i < 40; i++) {
                cooldown = WalkerHealthEquipment.tick(state, slot, cooldown, true);
            }
            assertEquals(1, cooldown, slot.name());
            assertEquals(1.0D, state.armor(), EPS, slot.name());
            assertEquals(10.0D, state.capacitance(), EPS, slot.name());
            cooldown = WalkerHealthEquipment.tick(state, slot, cooldown, true);
            assertEquals(40, cooldown, slot.name());
            assertEquals(Math.min(10.0D, 1.0D + slot.restoreAmount()), state.armor(), EPS, slot.name());
            assertEquals(10.0D - slot.energyCost(), state.capacitance(), EPS, slot.name());
        }
    }

    @Test
    void fullTargetsStillPayAndEnterOrContinueCooldownCycle() {
        for (WalkerEquipmentSlot slot : SHIELD_SLOTS) {
            CombatWalkerState state = new CombatWalkerState();
            int cooldown = WalkerHealthEquipment.tick(state, slot, 0, true);
            assertEquals(40, cooldown, slot.name());
            assertEquals(10.0D, state.shield(), EPS, slot.name());
            assertEquals(10.0D - slot.energyCost(), state.capacitance(), EPS, slot.name());

            // Even at the cap, the next completed cycle pays and cools again.
            refillEnergy(state);
            for (int i = 1; i < 40; i++) {
                cooldown = WalkerHealthEquipment.tick(state, slot, cooldown, true);
            }
            assertEquals(1, cooldown, slot.name());
            assertEquals(10.0D, state.capacitance(), EPS, slot.name());
            cooldown = WalkerHealthEquipment.tick(state, slot, cooldown, true);
            assertEquals(40, cooldown, slot.name());
            assertEquals(10.0D, state.shield(), EPS, slot.name());
            assertEquals(10.0D - slot.energyCost(), state.capacitance(), EPS, slot.name());
        }
        for (WalkerEquipmentSlot slot : ARMOR_SLOTS) {
            CombatWalkerState state = new CombatWalkerState();
            int cooldown = WalkerHealthEquipment.tick(state, slot, 0, true);
            assertEquals(40, cooldown, slot.name());
            assertEquals(10.0D - slot.energyCost(), state.capacitance(), EPS, slot.name());
            for (int i = 1; i < 40; i++) {
                cooldown = WalkerHealthEquipment.tick(state, slot, cooldown, true);
            }
            assertEquals(1, cooldown, slot.name());
            refillEnergy(state);
            cooldown = WalkerHealthEquipment.tick(state, slot, cooldown, true);
            assertEquals(40, cooldown, slot.name());
            assertEquals(10.0D, state.armor(), EPS, slot.name());
            assertEquals(10.0D - slot.energyCost(), state.capacitance(), EPS, slot.name());
        }
    }

    @Test
    void insufficientEnergyLeavesStatsAndChargeUntouched() {
        for (WalkerEquipmentSlot slot : SHIELD_SLOTS) {
            CombatWalkerState state = damagedShield(9.0D); // shield 1
            double shortByHalf = slot.energyCost() - 0.5D;
            assertTrue(state.spendCapacitance(10.0D - shortByHalf));
            assertEquals(0, WalkerHealthEquipment.tick(state, slot, 0, true), slot.name());
            assertEquals(1.0D, state.shield(), EPS, slot.name());
            assertEquals(shortByHalf, state.capacitance(), EPS, slot.name());

            // Once the whole cost is available, no cooldown is pending and the
            // shield recharger acts on the next tick.
            state.addCapacitance(slot.energyCost());
            double energyBefore = state.capacitance();
            assertEquals(40, WalkerHealthEquipment.tick(state, slot, 0, true), slot.name());
            assertEquals(Math.min(10.0D, 1.0D + slot.restoreAmount()), state.shield(), EPS, slot.name());
            assertEquals(energyBefore - slot.energyCost(), state.capacitance(), EPS, slot.name());
        }
        for (WalkerEquipmentSlot slot : ARMOR_SLOTS) {
            CombatWalkerState state = damagedArmor(9.0D); // armor 1
            double shortByHalf = slot.energyCost() - 0.5D;
            assertTrue(state.spendCapacitance(10.0D - shortByHalf));
            // No cycle starts and nothing is charged or partially restored.
            assertEquals(0, WalkerHealthEquipment.tick(state, slot, 0, true), slot.name());
            assertEquals(1.0D, state.armor(), EPS, slot.name());
            assertEquals(shortByHalf, state.capacitance(), EPS, slot.name());
            state.addCapacitance(slot.energyCost());
            double energyBefore = state.capacitance();
            int cooldown = WalkerHealthEquipment.tick(state, slot, 0, true);
            assertEquals(40, cooldown, slot.name());
            assertEquals(1.0D, state.armor(), EPS, slot.name());
            assertEquals(energyBefore - slot.energyCost(), state.capacitance(), EPS, slot.name());
            for (int i = 1; i < 40; i++) {
                cooldown = WalkerHealthEquipment.tick(state, slot, cooldown, true);
            }
            assertEquals(1, cooldown, slot.name());
            // Completion restores armor; the leftover energy cannot pay for
            // another full cycle, so the next cycle does not start.
            cooldown = WalkerHealthEquipment.tick(state, slot, cooldown, true);
            assertEquals(0, cooldown, slot.name());
            assertEquals(Math.min(10.0D, 1.0D + slot.restoreAmount()), state.armor(), EPS, slot.name());
            assertEquals(energyBefore - slot.energyCost(), state.capacitance(), EPS, slot.name());
        }
    }

    @Test
    void clippingAndDestroyedGuardsPreserveAtomicPayment() {
        CombatWalkerState shield = damagedShield(2.0D); // shield 8
        assertEquals(40, WalkerHealthEquipment.tick(shield, WalkerEquipmentSlot.MEDIUM_SHIELD_RECHARGER, 0, true));
        assertEquals(10.0D, shield.shield(), EPS);
        assertEquals(6.0D, shield.capacitance(), EPS);

        CombatWalkerState armor = damagedArmor(1.0D); // armor 9
        int cooldown = WalkerHealthEquipment.tick(armor, WalkerEquipmentSlot.MEDIUM_ARMOR_REPAIRER, 0, true);
        assertEquals(40, cooldown);
        assertEquals(9.0D, armor.armor(), EPS);
        assertEquals(6.0D, armor.capacitance(), EPS);
        for (int i = 1; i < 40; i++) {
            cooldown = WalkerHealthEquipment.tick(armor, WalkerEquipmentSlot.MEDIUM_ARMOR_REPAIRER, cooldown, true);
        }
        assertEquals(1, cooldown);
        // Signal is gone when the paid windup ends: armor restores (clipped to
        // 10) and no further cycle starts.
        cooldown = WalkerHealthEquipment.tick(armor, WalkerEquipmentSlot.MEDIUM_ARMOR_REPAIRER, cooldown, false);
        assertEquals(0, cooldown);
        assertEquals(10.0D, armor.armor(), EPS);
        assertEquals(6.0D, armor.capacitance(), EPS);

        CombatWalkerState destroyed = new CombatWalkerState();
        assertTrue(destroyed.hurt(20.0D));
        assertTrue(destroyed.isDestroyed());
        assertFalse(destroyed.addArmor(2.0D));
        assertFalse(destroyed.addShield(2.0D));
        for (WalkerEquipmentSlot slot : WalkerEquipmentSlot.values()) {
            if (slot.isHealthEquipment()) {
                assertEquals(0, WalkerHealthEquipment.tick(destroyed, slot, 20, true), slot.name());
            }
        }
        assertEquals(0.0D, destroyed.armor(), EPS);
        assertEquals(0.0D, destroyed.shield(), EPS);
        assertEquals(10.0D, destroyed.capacitance(), EPS);
    }

    @Test
    void unpoweredDoesNotResetCooldownAndArmorFinishesCurrentRepair() {
        CombatWalkerState armor = damagedArmor(9.0D);
        int cooldown = WalkerHealthEquipment.tick(armor, WalkerEquipmentSlot.MEDIUM_ARMOR_REPAIRER, 0, true);
        assertEquals(40, cooldown);
        assertEquals(6.0D, armor.capacitance(), EPS);
        for (int i = 0; i < 10; i++) {
            cooldown = WalkerHealthEquipment.tick(armor, WalkerEquipmentSlot.MEDIUM_ARMOR_REPAIRER, cooldown, true);
        }
        assertEquals(30, cooldown);
        for (int i = 0; i < 29; i++) {
            cooldown = WalkerHealthEquipment.tick(armor, WalkerEquipmentSlot.MEDIUM_ARMOR_REPAIRER, cooldown, false);
        }
        assertEquals(1, cooldown);
        assertEquals(1.0D, armor.armor(), EPS);
        assertEquals(6.0D, armor.capacitance(), EPS);

        // The signal is off, but the already-paid repair completes; no new
        // cycle starts (and no second payment is taken).
        cooldown = WalkerHealthEquipment.tick(armor, WalkerEquipmentSlot.MEDIUM_ARMOR_REPAIRER, cooldown, false);
        assertEquals(0, cooldown);
        assertEquals(6.0D, armor.armor(), EPS);
        assertEquals(6.0D, armor.capacitance(), EPS);
        // No new cycle starts without power.
        assertEquals(0, WalkerHealthEquipment.tick(armor, WalkerEquipmentSlot.MEDIUM_ARMOR_REPAIRER, 0, false));
        assertEquals(6.0D, armor.armor(), EPS);
        assertEquals(6.0D, armor.capacitance(), EPS);
        // Re-powering starts a fresh windup: it pays immediately but restores
        // nothing until the windup ends.
        refillEnergy(armor);
        cooldown = WalkerHealthEquipment.tick(armor, WalkerEquipmentSlot.MEDIUM_ARMOR_REPAIRER, 0, true);
        assertEquals(40, cooldown);
        assertEquals(6.0D, armor.armor(), EPS);
        assertEquals(6.0D, armor.capacitance(), EPS);

        CombatWalkerState shield = damagedShield(6.0D);
        WalkerEquipmentSlot shieldSlot = WalkerEquipmentSlot.MEDIUM_SHIELD_RECHARGER;
        cooldown = WalkerHealthEquipment.tick(shield, shieldSlot, 0, true);
        assertEquals(40, cooldown);
        assertEquals(9.0D, shield.shield(), EPS);
        assertEquals(6.0D, shield.capacitance(), EPS);
        double shieldBefore = shield.shield();
        double energyBefore = shield.capacitance();
        for (int i = 1; i < 40; i++) {
            cooldown = WalkerHealthEquipment.tick(shield, shieldSlot, cooldown, false);
        }
        assertEquals(1, cooldown);
        assertEquals(shieldBefore, shield.shield(), EPS);
        assertEquals(energyBefore, shield.capacitance(), EPS);
        // The shield cycle was already applied; losing power only lets its
        // cooldown finish without starting another activation.
        assertEquals(0, WalkerHealthEquipment.tick(shield, shieldSlot, cooldown, false));
        assertEquals(shieldBefore, shield.shield(), EPS);
        assertEquals(energyBefore, shield.capacitance(), EPS);
        // A new activation needs power after the cooldown has finished.
        assertEquals(0, WalkerHealthEquipment.tick(shield, shieldSlot, 0, false));
        assertEquals(40, WalkerHealthEquipment.tick(shield, shieldSlot, 0, true));
        assertEquals(10.0D, shield.shield(), EPS);
        assertEquals(energyBefore - 4.0D, shield.capacitance(), EPS);
    }

    @Test
    void flickeringRedstoneCannotShortenCooldownOrResetArmorWindup() {
        CombatWalkerState shield = damagedShield(6.0D); // shield 4
        WalkerEquipmentSlot shieldSlot = WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER;
        int cooldown = WalkerHealthEquipment.tick(shield, shieldSlot, 0, true);
        assertEquals(40, cooldown);
        assertEquals(6.0D, shield.shield(), EPS);
        assertEquals(8.0D, shield.capacitance(), EPS);
        for (int i = 1; i < 40; i++) {
            cooldown = WalkerHealthEquipment.tick(shield, shieldSlot, cooldown, i % 2 == 0);
            assertEquals(6.0D, shield.shield(), EPS, "shield changed on tick " + i);
            assertEquals(8.0D, shield.capacitance(), EPS, "shield paid twice on tick " + i);
        }
        assertEquals(1, cooldown);
        // Signal happens to be off when the shield cooldown ends: no repeat.
        assertEquals(0, WalkerHealthEquipment.tick(shield, shieldSlot, cooldown, false));
        assertEquals(6.0D, shield.shield(), EPS);
        assertEquals(8.0D, shield.capacitance(), EPS);
        // Next powered tick starts a new paid cycle.
        assertEquals(40, WalkerHealthEquipment.tick(shield, shieldSlot, 0, true));
        assertEquals(8.0D, shield.shield(), EPS);
        assertEquals(6.0D, shield.capacitance(), EPS);

        CombatWalkerState armor = damagedArmor(9.0D); // armor 1
        WalkerEquipmentSlot armorSlot = WalkerEquipmentSlot.SMALL_ARMOR_REPAIRER;
        cooldown = WalkerHealthEquipment.tick(armor, armorSlot, 0, true);
        assertEquals(40, cooldown);
        // Small armor repairer cost 2 is paid at cycle start.
        assertEquals(8.0D, armor.capacitance(), EPS);
        for (int i = 1; i < 40; i++) {
            cooldown = WalkerHealthEquipment.tick(armor, armorSlot, cooldown, i % 2 == 0);
            assertEquals(1.0D, armor.armor(), EPS, "armor changed on tick " + i);
            assertEquals(8.0D, armor.capacitance(), EPS, "armor paid again on tick " + i);
        }
        assertEquals(1, cooldown);
        // The already-paid windup still completes while the signal is off,
        // and starts no further cycle until power returns.
        assertEquals(0, WalkerHealthEquipment.tick(armor, armorSlot, cooldown, false));
        assertEquals(3.0D, armor.armor(), EPS);
        assertEquals(8.0D, armor.capacitance(), EPS);
        // Re-powering pays upfront for the next cycle (8 - 2 = 6) without
        // restoring armor before that cycle's windup ends.
        assertEquals(0, WalkerHealthEquipment.tick(armor, armorSlot, 0, false));
        assertEquals(40, WalkerHealthEquipment.tick(armor, armorSlot, 0, true));
        assertEquals(3.0D, armor.armor(), EPS);
        assertEquals(6.0D, armor.capacitance(), EPS);
    }

    @Test
    void equipmentStatePersistsEverySlotAndCooldownAndClearsOnRemoval() {
        WalkerEquipmentState state = new WalkerEquipmentState();
        BlockPos radarPos = new BlockPos(10, 20, 30);
        assertTrue(state.setPosition(WalkerEquipmentSlot.RADAR_CONTROLLER, radarPos));
        for (WalkerEquipmentSlot slot : WalkerEquipmentSlot.values()) {
            if (!slot.isCyclicEquipment()) {
                assertFalse(state.setCooldownTicks(slot, 10));
                continue;
            }
            BlockPos pos = new BlockPos(slot.ordinal(), 64, -slot.ordinal());
            assertTrue(state.setPosition(slot, pos), slot.name());
            assertFalse(state.setPosition(slot, pos), slot.name());
        }
        assertTrue(state.setCooldownTicks(WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER, 17));
        assertTrue(state.setCooldownTicks(WalkerEquipmentSlot.LARGE_ARMOR_REPAIRER, 99));
        assertEquals(WalkerHealthEquipment.COOLDOWN_TICKS,
                state.cooldownTicks(WalkerEquipmentSlot.LARGE_ARMOR_REPAIRER));

        CompoundTag saved = state.save(null);
        assertEquals(radarPos.asLong(), saved.getLong("RadarControllerPos"));
        WalkerEquipmentState loaded = WalkerEquipmentState.load(saved, null);
        for (WalkerEquipmentSlot slot : WalkerEquipmentSlot.values()) {
            if (slot.isCyclicEquipment()) {
                assertEquals(state.position(slot), loaded.position(slot), slot.name());
            }
        }
        assertEquals(17, loaded.cooldownTicks(WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER));
        assertEquals(40, loaded.cooldownTicks(WalkerEquipmentSlot.LARGE_ARMOR_REPAIRER));
        assertEquals(radarPos, loaded.position(WalkerEquipmentSlot.RADAR_CONTROLLER));
        assertEquals(0, loaded.cooldownTicks(WalkerEquipmentSlot.RADAR_CONTROLLER));

        // Removal and replacement clear only that slot's cooldown.
        assertTrue(loaded.setPosition(WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER, null));
        assertEquals(0, loaded.cooldownTicks(WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER));
        assertEquals(40, loaded.cooldownTicks(WalkerEquipmentSlot.LARGE_ARMOR_REPAIRER));
        assertTrue(loaded.setPosition(WalkerEquipmentSlot.LARGE_ARMOR_REPAIRER, new BlockPos(1, 2, 3)));
        assertEquals(0, loaded.cooldownTicks(WalkerEquipmentSlot.LARGE_ARMOR_REPAIRER));
    }

    private static void assertEquipment(WalkerEquipmentSlot slot, double cpu, double powerGrid,
                                        double energy, double restore, boolean shield) {
        assertEquals(cpu, slot.loadRequirement().cpu(), EPS, slot.name());
        assertEquals(powerGrid, slot.loadRequirement().powerGrid(), EPS, slot.name());
        assertEquals(cpu, slot.cpuLoad(), EPS, slot.name());
        assertEquals(powerGrid, slot.powerGridLoad(), EPS, slot.name());
        assertEquals(energy, slot.energyCost(), EPS, slot.name());
        assertEquals(restore, slot.restoreAmount(), EPS, slot.name());
        assertTrue(slot.isHealthEquipment(), slot.name());
        assertEquals(shield, slot.isShieldRecharger(), slot.name());
        assertEquals(!shield, slot.isArmorRepairer(), slot.name());
        assertEquals(slot, WalkerEquipmentSlot.byName(slot.serializedName()), slot.name());
    }

    private static CombatWalkerState damagedShield(double damage) {
        CombatWalkerState state = new CombatWalkerState();
        assertTrue(state.hurt(damage));
        return state;
    }

    private static CombatWalkerState damagedArmor(double missingArmor) {
        CombatWalkerState state = new CombatWalkerState();
        assertTrue(state.hurt(10.0D + missingArmor)); // shield absorbs 10, armor loses the rest
        return state;
    }

    private static void refillEnergy(CombatWalkerState state) {
        state.addCapacitance(state.maxCapacitance());
        assertEquals(state.maxCapacitance(), state.capacitance(), EPS);
    }

    private static void reduceShieldTo(CombatWalkerState state, double target) {
        if (state.shield() > target) {
            assertTrue(state.hurt(state.shield() - target));
        }
        assertEquals(target, state.shield(), EPS);
    }

    private static void reduceArmorTo(CombatWalkerState state, double target) {
        if (state.shield() > 0.0D) {
            assertTrue(state.hurt(state.shield()));
        }
        if (state.armor() > target) {
            assertTrue(state.hurt(state.armor() - target));
        }
        assertEquals(target, state.armor(), EPS);
    }
}
