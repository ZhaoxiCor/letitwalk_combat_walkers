package com.combatwalkers.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-authoritative gameplay configuration, stored in
 * {@code config/letitwalk_combat_walkers-common.toml}.
 *
 * The IFF section controls target acquisition. Legacy targeting values remain
 * available to existing saves and to the hand-weapon damage policy.
 */
public final class CombatWalkersConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue LOCK_PLAYERS;
    public static final ModConfigSpec.BooleanValue LOCK_NEUTRAL_MOBS;
    public static final ModConfigSpec.BooleanValue LOCK_FRIENDLY_MOBS;
    public static final ModConfigSpec.BooleanValue LOCK_COMBAT_WALKERS;
    public static final ModConfigSpec.BooleanValue IFF_LOCK_PLAYERS;
    public static final ModConfigSpec.BooleanValue IFF_LOCK_COMBAT_WALKERS;
    public static final ModConfigSpec.BooleanValue IFF_LOCK_UNIDENTIFIED_STRUCTURES;
    public static final ModConfigSpec.BooleanValue IFF_LOCK_MOBS;
    public static final ModConfigSpec.IntValue IFF_PLAYER_CHANNEL;
    public static final ModConfigSpec.IntValue IFF_FRIENDLY_MOB_CHANNEL;
    public static final ModConfigSpec.IntValue IFF_NEUTRAL_MOB_CHANNEL;
    public static final ModConfigSpec.IntValue IFF_HOSTILE_MOB_CHANNEL;
    public static final ModConfigSpec.IntValue IFF_ALLY_SHARE_RANGE;
    public static final ModConfigSpec.BooleanValue HOSTILE_MOBS_TARGET_WALKERS;
    public static final ModConfigSpec.DoubleValue BLOCK_CHANGE_FALLBACK_DAMAGE;
    public static final ModConfigSpec.DoubleValue PROJECTILE_SWEEP_FALLBACK_DAMAGE;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment("Server-side identification and lock permissions. Friendly channels cannot be locked.")
                .push("iff");
        IFF_LOCK_PLAYERS = builder.comment("Give players outside control chairs their own shared virtual channel.")
                .define("lockPlayers", true);
        IFF_LOCK_COMBAT_WALKERS = builder.comment("Allow combat walkers to be targeted. Unmarked walkers are neutral.")
                .define("lockCombatWalkers", true);
        IFF_LOCK_UNIDENTIFIED_STRUCTURES = builder
                .comment("Include ordinary Sable structures and SableLife bodies without an IFF controller as neutral.")
                .define("lockUnidentifiedStructures", false);
        IFF_LOCK_MOBS = builder.comment("Give ordinary living mobs virtual channels based on their disposition.")
                .define("lockMobs", false);
        IFF_PLAYER_CHANNEL = builder.defineInRange("playerChannel", 65535, 1, 65535);
        IFF_FRIENDLY_MOB_CHANNEL = builder.defineInRange("friendlyMobChannel", 65534, 1, 65535);
        IFF_NEUTRAL_MOB_CHANNEL = builder.defineInRange("neutralMobChannel", 65533, 1, 65535);
        IFF_HOSTILE_MOB_CHANNEL = builder.defineInRange("hostileMobChannel", 65532, 1, 65535);
        IFF_ALLY_SHARE_RANGE = builder.comment("Share newly learned enemy channels directly with allied IFF blocks within this many blocks. Zero disables sharing.")
                .defineInRange("allyShareRange", 96, 0, 4096);
        builder.pop();
        builder.comment("Legacy targeting settings. Use [iff] above to configure target acquisition.").push("targeting");
        LOCK_PLAYERS = builder
                .comment("Allow training weapons to damage players when server PvP is enabled.")
                .define("lockPlayers", false);
        LOCK_NEUTRAL_MOBS = builder
                .comment("Allow training weapons to damage neutral mobs.")
                .define("lockNeutralMobs", true);
        LOCK_FRIENDLY_MOBS = builder
                .comment("Allow training weapons to damage friendly mobs.")
                .define("lockFriendlyMobs", false);
        LOCK_COMBAT_WALKERS = builder
                .comment("Retained for old saves. The active switch is [iff].lockCombatWalkers.")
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
