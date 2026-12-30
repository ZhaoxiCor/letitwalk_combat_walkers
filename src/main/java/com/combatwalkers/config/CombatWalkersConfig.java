package com.combatwalkers.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-authoritative gameplay configuration, stored in
 * {@code config/letitwalk_combat_walkers-common.toml}.
 *
 * <p>All four switches apply to crosshair aim assist and autonomous turret
 * engagement. The player, neutral-mob and friendly-mob switches also form the
 * friendly-fire gate for hand-fired training weapons. Hostile and neutral mobs
 * may be acquired out of the box; players, friendly/passive mobs and other
 * combat walkers require an explicit switch. Unknown/modded living entities
 * default to the hostile side unless they identify themselves through a
 * vanilla marker.</p>
 */
public final class CombatWalkersConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue LOCK_PLAYERS;
    public static final ModConfigSpec.BooleanValue LOCK_NEUTRAL_MOBS;
    public static final ModConfigSpec.BooleanValue LOCK_FRIENDLY_MOBS;
    public static final ModConfigSpec.BooleanValue LOCK_COMBAT_WALKERS;
    public static final ModConfigSpec.BooleanValue HOSTILE_MOBS_TARGET_WALKERS;
    public static final ModConfigSpec.DoubleValue BLOCK_CHANGE_FALLBACK_DAMAGE;
    public static final ModConfigSpec.DoubleValue PROJECTILE_SWEEP_FALLBACK_DAMAGE;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.push("targeting");
        LOCK_PLAYERS = builder
                .comment("Allow crosshair aim assist and autonomous turrets to lock onto players,",
                        "and hand-fired training weapons to damage them.",
                        "Default: false. Server PvP must also be enabled.")
                .define("lockPlayers", false);
        LOCK_NEUTRAL_MOBS = builder
                .comment("Allow crosshair aim assist and autonomous turrets to lock onto neutral mobs,",
                        "such as endermen, zombified piglins, untamed wolves and wild bees.",
                        "Hand-fired training weapons may also damage them.",
                        "Default: true.")
                .define("lockNeutralMobs", true);
        LOCK_FRIENDLY_MOBS = builder
                .comment("Allow crosshair aim assist and autonomous turrets to lock onto friendly/passive mobs,",
                        "such as cows, villagers, golems and tamed pets.",
                        "Hand-fired training weapons may also damage them.",
                        "Default: false.")
                .define("lockFriendlyMobs", false);
        LOCK_COMBAT_WALKERS = builder
                .comment("Allow crosshair aim assist, missiles and autonomous turrets to lock onto other combat walkers.",
                        "When enabled, missiles and autonomous fire still exclude a walker whose seated pilot shares",
                        "the firing pilot's scoreboard team.",
                        "Default: false.")
                .define("lockCombatWalkers", false);
        builder.pop();
        builder.push("hostileMobs");
        HOSTILE_MOBS_TARGET_WALKERS = builder
                .comment("Allow idle hostile mobs (and mobs with a hurt-by-target goal) to pick a nearby",
                        "live combat walker's hitbox as their attack target.",
                        "When false, mobs never acquire a walker target and drop an existing walker target.",
                        "Default: true.")
                .define("targetWalkers", true);
        builder.pop();
        builder.push("blockChanges");
        BLOCK_CHANGE_FALLBACK_DAMAGE = builder
                .comment("Damage applied to a live combat walker (in construction mode OFF) when an external",
                        "feature tries to replace or break one of its structure blocks. The change is denied",
                        "and the walker settles one fallback hit per tick; the deny itself is unaffected by",
                        "this value. Set to 0 to keep protecting structure blocks without dealing damage.",
                        "Default: 8.0.")
                .defineInRange("fallbackDamage", 8.0D, 0.0D, 100000.0D);
        builder.pop();
        builder.push("projectileSweep");
        PROJECTILE_SWEEP_FALLBACK_DAMAGE = builder
                .comment("Damage used by the fast-projectile sweep layer when a projectile's own damage",
                        "value cannot be read (for example a snowball or an unknown modded projectile).",
                        "Projectiles whose damage is readable (arrows, CBC shells, ...) use their own value.",
                        "Set to 0 to only sweep-hit projectiles whose damage value is readable.",
                        "Default: 6.0.")
                .defineInRange("fallbackDamage", 6.0D, 0.0D, 100000.0D);
        builder.pop();
        SPEC = builder.build();
    }

    private CombatWalkersConfig() {
    }
}
