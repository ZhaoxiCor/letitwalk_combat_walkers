package com.combatwalkers.content;

import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * Single friendly-fire entry point for hand-fired training weapons (hitscan,
 * autocannon direct damage and its area explosion). It deliberately delegates
 * to the same {@link EngagementPolicy} used by aim assist and autonomous
 * turrets, so teams, pets/friendly mobs, PvP settings and the target config
 * cannot diverge between manual and automatic fire.
 */
public final class WalkerWeaponDamage {
    private WalkerWeaponDamage() {
    }

    public static boolean canHarm(ServerLevel level, @Nullable Player pilot, Entity target) {
        return target instanceof LivingEntity living
                && EngagementPolicy.fromConfig().canDamage(level, pilot, living);
    }
}
