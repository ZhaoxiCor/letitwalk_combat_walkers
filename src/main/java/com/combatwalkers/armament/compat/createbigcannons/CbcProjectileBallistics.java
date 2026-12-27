package com.combatwalkers.armament.compat.createbigcannons;

import rbasamoyai.createbigcannons.munitions.config.components.BallisticPropertiesComponent;

/**
 * Implemented on CBC's {@code AbstractCannonProjectile} by our mixin: exposes
 * the projectile's data-driven ballistic properties and its resolved gravity
 * force read-only. Used only to probe a freshly constructed (never spawned)
 * projectile for the round held by the breech; nothing is mutated or added to
 * the world.
 */
public interface CbcProjectileBallistics {
    BallisticPropertiesComponent cbw$ballisticProperties();

    /** Resolved downward/upward gravity force including the dimension multiplier (CBC sign: negative = down). */
    double cbw$defaultGravity();
}
