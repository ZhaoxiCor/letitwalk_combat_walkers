package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

/**
 * Events posted on the NeoForge game bus by {@link CombatWalkerDamage} for
 * every hit that is actually settled on a live combat walker. The low-level
 * {@link CombatWalkerAccess#damageCombatWalker} applier does not post them;
 * exclusive use of {@link CombatWalkerDamage} keeps these events complete.
 */
public final class CombatWalkerDamageEvent {
    private CombatWalkerDamageEvent() {
    }

    /** Common data of a settled walker hit. */
    public abstract static class Base extends Event {
        private final WalkerCoreBlockEntity core;
        private final CombatWalkerHit hit;
        private final DamageSource source;

        protected Base(WalkerCoreBlockEntity core, CombatWalkerHit hit, DamageSource source) {
            this.core = core;
            this.hit = hit;
            this.source = source;
        }

        /** The combat walker core that is hit. */
        public WalkerCoreBlockEntity getCore() {
            return core;
        }

        /** Attack context: category, entities, contact point and attack token. */
        public CombatWalkerHit getHit() {
            return hit;
        }

        /** The original damage source; never altered by listeners. */
        public DamageSource getSource() {
            return source;
        }
    }

    /**
     * Fired before the walker applies equipment reduction and shield/armor
     * absorption. Cancel to reject the hit; set a new finite positive damage
     * value to change the incoming amount. Setting zero or a non-finite value
     * also rejects the hit.
     */
    public static final class Pre extends Base implements ICancellableEvent {
        private float damage;

        public Pre(WalkerCoreBlockEntity core, CombatWalkerHit hit, DamageSource source, float damage) {
            super(core, hit, source);
            this.damage = damage;
        }

        /** Incoming damage before equipment reduction. */
        public float getDamage() {
            return damage;
        }

        /** Replaces the incoming damage before equipment reduction. */
        public void setDamage(float damage) {
            this.damage = damage;
        }
    }

    /**
     * Fired after the hit was applied to the walker (or destroyed it). Amounts
     * are the actual pool losses after equipment reduction, so they can be
     * zero when equipment absorbed everything.
     */
    public static final class Post extends Base {
        private final float requestedDamage;
        private final float shieldDamage;
        private final float armorDamage;
        private final boolean destroyed;

        public Post(WalkerCoreBlockEntity core, CombatWalkerHit hit, DamageSource source,
                    float requestedDamage, float shieldDamage, float armorDamage, boolean destroyed) {
            super(core, hit, source);
            this.requestedDamage = requestedDamage;
            this.shieldDamage = shieldDamage;
            this.armorDamage = armorDamage;
            this.destroyed = destroyed;
        }

        /** Damage accepted after the pre event, before equipment reduction. */
        public float getRequestedDamage() {
            return requestedDamage;
        }

        /** Actual shield pool loss. */
        public float getShieldDamage() {
            return shieldDamage;
        }

        /** Actual armor pool loss. */
        public float getArmorDamage() {
            return armorDamage;
        }

        /** Total actual pool loss: shield plus armor. */
        public float getActualDamage() {
            return shieldDamage + armorDamage;
        }

        /** Whether this hit left the walker destroyed. */
        public boolean isDestroyed() {
            return destroyed;
        }
    }
}
