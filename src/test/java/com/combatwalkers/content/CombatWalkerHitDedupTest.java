package com.combatwalkers.content;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatWalkerHitDedupTest {
    private static final UUID WALKER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER_WALKER = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID PROJECTILE = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID OTHER_PROJECTILE = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final UUID ATTACKER = UUID.fromString("00000000-0000-0000-0000-000000000020");

    @Test
    void projectileReportedTwiceInOneTickSettlesOnce() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, ATTACKER, null));
        assertFalse(dedup.accept(WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, ATTACKER, null));
    }

    @Test
    void sameProjectileInLaterTickSettlesAgain() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, null, null));
        assertTrue(dedup.accept(WALKER, 101L, CombatWalkerHitType.PROJECTILE, PROJECTILE, null, null));
        assertEquals(1, dedup.trackedWalkers());
    }

    @Test
    void differentWalkerOrProjectileSettlesIndependently() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, null, null));
        assertTrue(dedup.accept(OTHER_WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, null, null));
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.PROJECTILE, OTHER_PROJECTILE, null, null));
        assertEquals(2, dedup.trackedWalkers());
    }

    @Test
    void meleeDeduplicatesPerAttackerAndTick() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.MELEE, ATTACKER, ATTACKER, null));
        assertFalse(dedup.accept(WALKER, 100L, CombatWalkerHitType.MELEE, ATTACKER, ATTACKER, null));
        UUID otherAttacker = UUID.fromString("00000000-0000-0000-0000-000000000021");
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.MELEE, otherAttacker, otherAttacker, null));
        assertTrue(dedup.accept(WALKER, 101L, CombatWalkerHitType.MELEE, ATTACKER, ATTACKER, null));
    }

    @Test
    void meleeWithoutSourceUuidFallsBackToDirectEntity() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.MELEE, ATTACKER, null, null));
        assertFalse(dedup.accept(WALKER, 100L, CombatWalkerHitType.MELEE, ATTACKER, null, null));
    }

    @Test
    void otherDamageWithoutTokenIsNeverDeduplicated() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.OTHER, null, ATTACKER, null));
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.OTHER, null, ATTACKER, null));
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.OTHER, PROJECTILE, null, null));
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.OTHER, PROJECTILE, null, null));
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.OTHER, null, null, null));
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.OTHER, null, null, null));
    }

    @Test
    void otherDamageWithTokenIsDeduplicatedByIdentity() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        Object token = new Object();
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.OTHER, null, null, token));
        assertFalse(dedup.accept(WALKER, 100L, CombatWalkerHitType.OTHER, null, null, token));
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.OTHER, null, null, new Object()));
    }

    @Test
    void explosionSettlesAtMostOncePerWalkerPerTick() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        Object blast = new Object();
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.EXPLOSION, null, null, blast));
        // Same blast, second channel (entity hitbox proxy) without the token.
        assertFalse(dedup.accept(WALKER, 100L, CombatWalkerHitType.EXPLOSION, null, null, null));
        // The block channel's tokenized report is also a duplicate.
        assertFalse(dedup.accept(WALKER, 100L, CombatWalkerHitType.EXPLOSION, null, null, blast));
        // Another walker is unaffected.
        assertTrue(dedup.accept(OTHER_WALKER, 100L, CombatWalkerHitType.EXPLOSION, null, null, blast));
        // A later tick accepts a new explosion.
        assertTrue(dedup.accept(WALKER, 101L, CombatWalkerHitType.EXPLOSION, null, null, blast));
    }

    @Test
    void blockChangeFallbackSettlesAtMostOncePerWalkerPerTick() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        Object firstBlock = new Object();
        Object secondBlock = new Object();
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.BLOCK, null, null, firstBlock));
        // Several protected blocks changed in the same tick by one volley settle once.
        assertFalse(dedup.accept(WALKER, 100L, CombatWalkerHitType.BLOCK, null, null, secondBlock));
        assertFalse(dedup.accept(WALKER, 100L, CombatWalkerHitType.BLOCK, null, null, null));
        assertFalse(dedup.accept(WALKER, 100L, CombatWalkerHitType.BLOCK, PROJECTILE, ATTACKER, null));
        // Another walker and a later tick are independent.
        assertTrue(dedup.accept(OTHER_WALKER, 100L, CombatWalkerHitType.BLOCK, null, null, null));
        assertTrue(dedup.accept(WALKER, 101L, CombatWalkerHitType.BLOCK, null, null, null));
    }

    @Test
    void blockChangeFallbackIsSkippedWhenExplosionSettledFirst() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.EXPLOSION, null, null, new Object()));
        // Blast griefing destroys protected blocks right after the explosion's
        // own damage channel: the fallback must not charge the walker twice.
        assertFalse(dedup.accept(WALKER, 100L, CombatWalkerHitType.BLOCK, null, null, null));
        // Other walkers still get their block-change fallback.
        assertTrue(dedup.accept(OTHER_WALKER, 100L, CombatWalkerHitType.BLOCK, null, null, null));
        // A new tick without an explosion accepts the fallback again.
        assertTrue(dedup.accept(WALKER, 101L, CombatWalkerHitType.BLOCK, null, null, null));
    }

    @Test
    void blockChangeFallbackIsSkippedWhenAnyOtherHitSettledFirst() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, ATTACKER, null));
        assertFalse(dedup.accept(WALKER, 100L, CombatWalkerHitType.BLOCK, null, null, null));
        assertTrue(dedup.accept(OTHER_WALKER, 100L, CombatWalkerHitType.BLOCK, null, null, null));
        // A projectile arriving after a block fallback in the same tick still settles.
        CombatWalkerHitDedup second = new CombatWalkerHitDedup();
        assertTrue(second.accept(WALKER, 100L, CombatWalkerHitType.BLOCK, null, null, null));
        assertTrue(second.accept(WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, ATTACKER, null));
    }

    @Test
    void readOnlyQueriesReportRecordedKeysWithoutCreatingWindows() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        assertFalse(dedup.has(WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, null, null));
        assertFalse(dedup.hasCollapsed(WALKER, 100L, CombatWalkerHitType.BLOCK));
        assertEquals(0, dedup.trackedWalkers());
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, ATTACKER, null));
        assertTrue(dedup.has(WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, null, null));
        assertFalse(dedup.has(WALKER, 100L, CombatWalkerHitType.PROJECTILE, OTHER_PROJECTILE, null, null));
        assertFalse(dedup.has(WALKER, 101L, CombatWalkerHitType.PROJECTILE, PROJECTILE, null, null));
        assertFalse(dedup.hasCollapsed(WALKER, 100L, CombatWalkerHitType.BLOCK));
        assertFalse(dedup.accept(WALKER, 100L, CombatWalkerHitType.BLOCK, null, null, null));
        CombatWalkerHitDedup other = new CombatWalkerHitDedup();
        assertFalse(other.hasCollapsed(WALKER, 100L, CombatWalkerHitType.BLOCK));
        assertEquals(0, other.trackedWalkers());
        assertTrue(other.accept(WALKER, 100L, CombatWalkerHitType.BLOCK, null, null, null));
        assertTrue(other.hasCollapsed(WALKER, 100L, CombatWalkerHitType.BLOCK));
        assertFalse(other.hasCollapsed(WALKER, 100L, CombatWalkerHitType.EXPLOSION));
    }

    @Test
    void hitOverloadUsesTokenIdentityWithoutMinecraftEntities() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        Object token = new Object();
        CombatWalkerHit hit = new CombatWalkerHit(CombatWalkerHitType.OTHER, null, null, null, null, null, token);
        assertTrue(dedup.accept(WALKER, 100L, hit));
        assertFalse(dedup.accept(WALKER, 100L, hit));
        assertEquals(CombatWalkerHitType.OTHER, hit.type());
        CombatWalkerHit explosion = CombatWalkerHit.explosion(null, null, null, null, token);
        assertEquals(CombatWalkerHitType.EXPLOSION, explosion.type());
        CombatWalkerHit blockChange = CombatWalkerHit.blockChange(null, null);
        assertEquals(CombatWalkerHitType.BLOCK, blockChange.type());
        assertEquals(CombatWalkerHitType.OTHER, CombatWalkerHit.of(null).type());
    }

    @Test
    void advancingTickPrunesStaleWalkers() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, null, null));
        assertTrue(dedup.accept(OTHER_WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, null, null));
        assertEquals(2, dedup.trackedWalkers());
        assertTrue(dedup.accept(WALKER, 105L, CombatWalkerHitType.PROJECTILE, PROJECTILE, null, null));
        assertEquals(1, dedup.trackedWalkers());
    }

    @Test
    void attackCapFailsOpenInsteadOfGrowing() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        for (int i = 0; i < CombatWalkerHitDedup.MAX_ATTACKS_PER_WALKER_PER_TICK; i++) {
            assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.OTHER, null, null, new Object()));
        }
        // Beyond the cap the tracker stops remembering and lets attacks through.
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.OTHER, null, null, new Object()));
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.OTHER, null, null, new Object()));
    }

    @Test
    void clearForgetsEverything() {
        CombatWalkerHitDedup dedup = new CombatWalkerHitDedup();
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, null, null));
        dedup.clear();
        assertEquals(0, dedup.trackedWalkers());
        assertTrue(dedup.accept(WALKER, 100L, CombatWalkerHitType.PROJECTILE, PROJECTILE, null, null));
    }
}
