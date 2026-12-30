package com.combatwalkers.content;

/**
 * Broad category of an attack that reached a combat walker. Every entry point
 * describes the hit it saw; integrations that only have a {@code DamageSource}
 * get a best-effort classification in {@link CombatWalkerHit#of}.
 */
public enum CombatWalkerHitType {
    /** Melee swings, including modded weapons that report an attacker as the direct entity. */
    MELEE,
    /** Arrows, thrown items, cannon shells and other projectile-style attacks. */
    PROJECTILE,
    /** Vanilla or modded explosions. */
    EXPLOSION,
    /**
     * A blocked attempt to alter a protected walker structure block whose
     * author is unknown at the mutation site (for example fragments or
     * terrain-griefing projectiles). Settled at most once per walker per tick
     * as a configurable fallback hit, and skipped when an explosion already
     * settled for the same walker in that tick.
     */
    BLOCK,
    /** Anything that fits none of the above (spells, beams, area effects, commands). */
    OTHER
}
