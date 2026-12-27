package com.combatwalkers.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-authoritative gameplay configuration, stored in
 * {@code config/letitwalk_combat_walkers-common.toml}.
 *
 * <p>The three switches apply to crosshair aim assist and autonomous turret
 * engagement, and also form the friendly-fire gate for hand-fired training
 * weapons. Hostile mobs, neutral mobs and other combat walkers may be acquired
 * out of the box; players and friendly/passive mobs require an explicit
 * switch. Unknown/modded living entities default to the hostile side unless
 * they identify themselves through a vanilla marker.</p>
 */
public final class CombatWalkersConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue LOCK_PLAYERS;
    public static final ModConfigSpec.BooleanValue LOCK_NEUTRAL_MOBS;
    public static final ModConfigSpec.BooleanValue LOCK_FRIENDLY_MOBS;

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
        builder.pop();
        SPEC = builder.build();
    }

    private CombatWalkersConfig() {
    }
}
