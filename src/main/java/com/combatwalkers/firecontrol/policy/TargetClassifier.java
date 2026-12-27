package com.combatwalkers.firecontrol.policy;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.SnowGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;

import java.util.Set;

/**
 * Mobs with an explicit vanilla alignment keep it: neutral markers are
 * neutral, enemy markers hostile, owned/tamed animals friendly. Known benign
 * vanilla species are explicitly friendly. Anything else — including new or
 * unknown modded living entities — defaults to hostile rather than silently
 * becoming an auto-target or silently becoming immune to fire control.
 */
public final class TargetClassifier {
    /**
     * Registry ids of vanilla creatures which carry neither {@code Enemy} nor
     * {@code NeutralMob}, but are benign by design. Registry ids (not broad
     * base classes such as {@code Animal}) are deliberate: a new modded
     * subclass cannot inherit friendly status merely by extending a vanilla
     * animal base class.
     */
    private static final Set<String> FRIENDLY_VANILLA_TYPES = Set.of(
            "minecraft:allay", "minecraft:armadillo", "minecraft:axolotl", "minecraft:bat",
            "minecraft:camel", "minecraft:cat", "minecraft:chicken", "minecraft:cod",
            "minecraft:cow", "minecraft:dolphin", "minecraft:donkey", "minecraft:frog",
            "minecraft:glow_squid", "minecraft:goat", "minecraft:horse", "minecraft:mooshroom",
            "minecraft:mule", "minecraft:ocelot", "minecraft:panda", "minecraft:parrot",
            "minecraft:pig", "minecraft:polar_bear", "minecraft:pufferfish", "minecraft:rabbit",
            "minecraft:salmon", "minecraft:sheep", "minecraft:sniffer", "minecraft:squid",
            "minecraft:strider", "minecraft:tadpole", "minecraft:tropical_fish",
            "minecraft:turtle", "minecraft:wandering_trader", "minecraft:zombie_horse");

    private TargetClassifier() {
    }

    public static TargetAffinity classify(LivingEntity living) {
        if (living instanceof Player) {
            return TargetAffinity.PLAYER;
        }
        // Tamed pets and owned horses/camels/llamas are friendly even when
        // their base class implements NeutralMob (wolves being the obvious case).
        if (living instanceof OwnableEntity ownable) {
            return ownable.getOwnerUUID() != null ? TargetAffinity.FRIENDLY : TargetAffinity.NEUTRAL;
        }
        // Iron golems implement NeutralMob in vanilla but defend villages and
        // players by default, so they belong on the friendly side.
        if (living instanceof IronGolem || living instanceof SnowGolem
                || living instanceof AbstractVillager) {
            return TargetAffinity.FRIENDLY;
        }
        // Some neutral mobs extend Monster/Enemy (endermen, zombified piglins).
        // Check neutrality first; Piglin is also neutral outside a bastion even
        // though it does not implement NeutralMob in this Minecraft version.
        if (living instanceof NeutralMob || living instanceof Piglin) {
            return TargetAffinity.NEUTRAL;
        }
        if (living instanceof Enemy) {
            return TargetAffinity.HOSTILE;
        }
        String typeId = living.getType().builtInRegistryHolder().key().location().toString();
        return FRIENDLY_VANILLA_TYPES.contains(typeId)
                ? TargetAffinity.FRIENDLY : TargetAffinity.HOSTILE;
    }
}
