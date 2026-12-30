package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Describes one attack that reached a combat walker: what kind of hit it is,
 * who caused it, which entity carried it, and where it landed.
 *
 * <p>Instances are immutable snapshots created by the damage entry points.
 * {@code attackToken} is an optional identity token for non-explosion attacks
 * that have no entity of their own; the cross-channel deduplication compares
 * tokens by identity, not by {@code equals}. Explosions are coalesced per
 * walker per tick regardless of token, because the entity channel and the
 * block channel see them through different damage sources.</p>
 *
 * @param type         broad hit category
 * @param sourceEntity causing entity (player, mob, owner of a projectile), or null
 * @param directEntity entity that carried the hit (projectile, explosion source), or null
 * @param hitPosition  world or plot position of the contact point, or null when unknown
 * @param hitBlock     structure block that was struck, or null when unknown
 * @param hitFace      struck face of {@code hitBlock}, or null when unknown
 * @param attackToken  optional identity token of a non-entity attack (e.g. an Explosion)
 */
public record CombatWalkerHit(
        CombatWalkerHitType type,
        @Nullable Entity sourceEntity,
        @Nullable Entity directEntity,
        @Nullable Vec3 hitPosition,
        @Nullable BlockPos hitBlock,
        @Nullable Direction hitFace,
        @Nullable Object attackToken) {

    public CombatWalkerHit {
        if (type == null) {
            type = CombatWalkerHitType.OTHER;
        }
    }

    /** A melee swing by {@code attacker} hitting {@code hitBlock}. */
    public static CombatWalkerHit melee(@Nullable Entity attacker, @Nullable Vec3 hitPosition,
                                        @Nullable BlockPos hitBlock, @Nullable Direction hitFace) {
        return new CombatWalkerHit(CombatWalkerHitType.MELEE, attacker, attacker, hitPosition, hitBlock, hitFace, null);
    }

    /** A projectile hit; {@code owner} is the shooter when known. */
    public static CombatWalkerHit projectile(@Nullable Entity projectile, @Nullable Entity owner,
                                             @Nullable Vec3 hitPosition, @Nullable BlockPos hitBlock,
                                             @Nullable Direction hitFace) {
        return new CombatWalkerHit(CombatWalkerHitType.PROJECTILE, owner, projectile,
                hitPosition, hitBlock, hitFace, null);
    }

    /**
     * An explosion. {@code explosionToken} may be the explosion instance for
     * diagnostics; deduplication coalesces all explosions per walker per tick.
     */
    public static CombatWalkerHit explosion(@Nullable Entity sourceEntity, @Nullable Entity directEntity,
                                            @Nullable Vec3 hitPosition, @Nullable BlockPos hitBlock,
                                            @Nullable Object explosionToken) {
        return new CombatWalkerHit(CombatWalkerHitType.EXPLOSION, sourceEntity, directEntity,
                hitPosition, hitBlock, null, explosionToken);
    }

    /**
     * A mutation of a protected structure block that was denied by the
     * block-change guard. {@code hitPosition} is the world-space contact point
     * when it can be resolved, {@code hitBlock} the denied structure block.
     */
    public static CombatWalkerHit blockChange(@Nullable Vec3 hitPosition, @Nullable BlockPos hitBlock) {
        return new CombatWalkerHit(CombatWalkerHitType.BLOCK, null, null, hitPosition, hitBlock, null, null);
    }

    /**
     * Best-effort description derived from a {@code DamageSource} alone. Used
     * when a caller does not provide a richer hit context.
     */
    public static CombatWalkerHit of(@Nullable DamageSource source) {
        if (source == null) {
            return new CombatWalkerHit(CombatWalkerHitType.OTHER, null, null, null, null, null, null);
        }
        Entity direct = source.getDirectEntity();
        Entity causing = source.getEntity();
        return new CombatWalkerHit(classify(source, direct, causing), causing, direct, null, null, null, null);
    }

    private static CombatWalkerHitType classify(DamageSource source, @Nullable Entity direct,
                                                @Nullable Entity causing) {
        String path = source.typeHolder().unwrapKey()
                .map(key -> key.location().getPath())
                .orElse("");
        if (path.endsWith("explosion")) {
            return CombatWalkerHitType.EXPLOSION;
        }
        if (direct instanceof Projectile) {
            return CombatWalkerHitType.PROJECTILE;
        }
        switch (path) {
            case "arrow", "trident", "thrown", "fireball", "wither_skull", "mob_projectile",
                    "spit", "wind_charge", "fireworks" -> {
                return CombatWalkerHitType.PROJECTILE;
            }
            case "player_attack", "mob_attack", "mob_attack_no_aggro", "sting" -> {
                return CombatWalkerHitType.MELEE;
            }
            default -> {
                return CombatWalkerHitType.OTHER;
            }
        }
    }
}
