package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;

/**
 * Server-side damage-reduction rules for the amplifier equipment blocks.
 *
 * <p>Each installed amplifier contributes one multiplier to its own pool:
 * redstone-triggered amplifiers only while their paid benefit window is
 * running, passive amplifiers for as long as the block is physically present.
 * Multiple reductions on the same pool are multiplicative, so 25% + 10%
 * reduces incoming damage to {@code 0.75 * 0.90 = 0.675} rather than 35% off
 * by addition.</p>
 */
public final class WalkerDamageReduction {
    private WalkerDamageReduction() {
    }

    /** Incoming-damage multipliers for both pools; 1.0 means no reduction. */
    public record Multipliers(double shield, double armor) {
        public static final Multipliers NONE = new Multipliers(1.0D, 1.0D);

        public Multipliers {
            shield = sanitizeMultiplier(shield);
            armor = sanitizeMultiplier(armor);
        }
    }

    /**
     * Clamps a multiplier into [0, 1]. Non-finite, negative and above-1 values
     * all mean "no reduction" (1.0); a deliberate 0.0 is kept as immunity.
     */
    public static double sanitizeMultiplier(double multiplier) {
        if (!Double.isFinite(multiplier) || multiplier < 0.0D || multiplier > 1.0D) {
            return 1.0D;
        }
        return multiplier;
    }

    /**
     * Multiplies an existing multiplier by one equipment's reduction fraction.
     * Invalid or out-of-range reductions are clamped so equipment can never
     * amplify incoming damage or invert the reduction.
     */
    public static double stack(double currentMultiplier, double reduction) {
        double safeReduction = Double.isFinite(reduction)
                ? Math.max(0.0D, Math.min(0.95D, reduction)) : 0.0D;
        return sanitizeMultiplier(currentMultiplier) * (1.0D - safeReduction);
    }

    public static double shieldMultiplier(WalkerEquipmentRules.Snapshot snapshot,
                                          WalkerEquipmentState equipment) {
        if (snapshot == null) {
            return 1.0D;
        }
        double multiplier = 1.0D;
        multiplier = stack(multiplier, contribution(snapshot, equipment,
                WalkerEquipmentSlot.ADAPTIVE_SHIELD_AMPLIFIER));
        multiplier = stack(multiplier, contribution(snapshot, equipment,
                WalkerEquipmentSlot.SELF_TUNING_SHIELD_MASK));
        return sanitizeMultiplier(multiplier);
    }

    public static double armorMultiplier(WalkerEquipmentRules.Snapshot snapshot,
                                         WalkerEquipmentState equipment) {
        if (snapshot == null) {
            return 1.0D;
        }
        double multiplier = 1.0D;
        multiplier = stack(multiplier, contribution(snapshot, equipment,
                WalkerEquipmentSlot.REACTIVE_ARMOR_AMPLIFIER));
        multiplier = stack(multiplier, contribution(snapshot, equipment,
                WalkerEquipmentSlot.VOLTAGE_NANOFILM));
        return sanitizeMultiplier(multiplier);
    }

    /** Resolves the live equipment of one walker into its damage multipliers. */
    public static Multipliers multipliers(WalkerCoreBlockEntity core) {
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            return Multipliers.NONE;
        }
        WalkerEquipmentRules.Snapshot snapshot = WalkerEquipmentRules.resolve(core);
        if (snapshot.isEmpty()) {
            return Multipliers.NONE;
        }
        WalkerEquipmentState equipment = access.getEquipmentState();
        return new Multipliers(
                shieldMultiplier(snapshot, equipment),
                armorMultiplier(snapshot, equipment));
    }

    /**
     * Effective reduction fraction contributed by one slot: passive slots
     * always contribute while present; redstone slots only while their
     * benefit timer is positive (the cycle's own duration).
     */
    private static double contribution(WalkerEquipmentRules.Snapshot snapshot,
                                       WalkerEquipmentState equipment,
                                       WalkerEquipmentSlot slot) {
        if (!snapshot.has(slot) || !slot.isAmplifier()) {
            return 0.0D;
        }
        if (slot.isPassiveAmplifier()) {
            return slot.damageReduction();
        }
        return equipment != null && equipment.cooldownTicks(slot) > 0
                ? slot.damageReduction() : 0.0D;
    }
}
