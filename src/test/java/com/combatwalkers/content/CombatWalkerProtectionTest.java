package com.combatwalkers.content;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatWalkerProtectionTest {
    @Test
    void environmentalBlacklistMatchesFullVanillaIds() {
        assertTrue(CombatWalkerProtection.isBlacklistedDamageId("minecraft:fall"));
        assertTrue(CombatWalkerProtection.isBlacklistedDamageId("minecraft:in_fire"));
        assertTrue(CombatWalkerProtection.isBlacklistedDamageId("minecraft:on_fire"));
        assertTrue(CombatWalkerProtection.isBlacklistedDamageId("minecraft:lava"));
        assertTrue(CombatWalkerProtection.isBlacklistedDamageId("minecraft:hot_floor"));
        assertTrue(CombatWalkerProtection.isBlacklistedDamageId("minecraft:fly_into_wall"));
        assertTrue(CombatWalkerProtection.isBlacklistedDamageId("minecraft:in_wall"));
        assertTrue(CombatWalkerProtection.isBlacklistedDamageId("minecraft:cramming"));
        assertTrue(CombatWalkerProtection.isBlacklistedDamageId("minecraft:drown"));
    }

    @Test
    void arbitraryVanillaAndModdedDamageTypesAreAllowedByDefault() {
        assertFalse(CombatWalkerProtection.isBlacklistedDamageId("minecraft:magic"));
        assertFalse(CombatWalkerProtection.isBlacklistedDamageId("minecraft:indirect_magic"));
        assertFalse(CombatWalkerProtection.isBlacklistedDamageId("minecraft:wither"));
        assertFalse(CombatWalkerProtection.isBlacklistedDamageId("minecraft:freeze"));
        assertFalse(CombatWalkerProtection.isBlacklistedDamageId("minecraft:sonic_boom"));
        assertFalse(CombatWalkerProtection.isBlacklistedDamageId("minecraft:lightning_bolt"));
        assertFalse(CombatWalkerProtection.isBlacklistedDamageId("someaddon:arcane_beam"));
        assertFalse(CombatWalkerProtection.isBlacklistedDamageId("someaddon:fall"),
                "a modded damage type with the same path but another namespace is not blacklisted");
        assertFalse(CombatWalkerProtection.isBlacklistedDamageId(null));
    }
}
