package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.Fireball;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.entity.projectile.WitherSkull;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Life-like combat damage and block protection for combat walkers, modeled on
 * Sable Life's living-body rules:
 * - Construction mode ON: blocks break normally, armor/shield never decrease.
 * - Construction mode OFF: walker blocks cannot be broken; explosions,
 *   projectiles and melee attacks damage the walker through
 *   {@link CombatWalkerDamage}; other integrations may use the same entry point
 *   with any DamageSource. Only the environmental blacklist is ignored.
 */
public final class CombatWalkerCombatEvents {
    private static final int MELEE_COOLDOWN_TICKS = 4;
    private static final String HIT_WALKERS_TAG = "cbwHitWalkers";
    private static final Map<ServerPlayer, Long> LAST_MELEE_TICK = new WeakHashMap<>();

    private record ExplosionContact(double distance, Vec3 worldPos, BlockPos blockPos) {
    }

    private CombatWalkerCombatEvents() {
    }

    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level
                && CombatWalkerProtection.isProtected(level, event.getPos())) {
            event.setCanceled(true);
        }
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        Player player = event.getEntity();
        Level level = player.level();
        BlockPos pos = event.getPos();
        if (!CombatWalkerProtection.isProtected(level, pos)) {
            return;
        }
        event.setCanceled(true);
        event.setUseBlock(TriState.FALSE);
        event.setUseItem(TriState.FALSE);
        if (level.isClientSide || !(level instanceof ServerLevel server)
                || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        serverPlayer.connection.send(new ClientboundBlockUpdatePacket(pos, level.getBlockState(pos)));
        if (event.getAction() == PlayerInteractEvent.LeftClickBlock.Action.START) {
            applyMeleeDamage(server, serverPlayer, pos);
        }
    }

    private static void applyMeleeDamage(ServerLevel level, ServerPlayer player, BlockPos pos) {
        if (player.isSpectator()) {
            return;
        }
        long now = level.getGameTime();
        Long previous = LAST_MELEE_TICK.get(player);
        if (previous != null && now >= previous && now - previous < MELEE_COOLDOWN_TICKS) {
            return;
        }
        if (Sable.HELPER.distanceSquaredWithSubLevels(level, player.getEyePosition(),
                Vec3.atCenterOf(pos)) > 64.0) {
            return;
        }
        WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(level, pos);
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            return;
        }
        float strength = player.getAttackStrengthScale(0.5F);
        float baseDamage = (float) player.getAttributeValue(Attributes.ATTACK_DAMAGE);
        DamageSource source = level.damageSources().playerAttack(player);
        float enchantedDamage = EnchantmentHelper.modifyDamage(level, player.getWeaponItem(), player, source,
                baseDamage);
        float enchantmentBonus = enchantedDamage - baseDamage;
        float damage = baseDamage * (0.2F + strength * strength * 0.8F);
        boolean critical = isCriticalHit(player, strength);
        if (critical) {
            damage *= 1.5F;
        }
        damage += enchantmentBonus * strength;
        if (!Float.isFinite(damage) || damage <= 0.0F) {
            return;
        }
        CombatWalkerHit hit = CombatWalkerHit.melee(player, Vec3.atCenterOf(pos), pos, null);
        if (CombatWalkerDamage.hurt(core, damage, source, hit)) {
            LAST_MELEE_TICK.put(player, now);
            player.resetAttackStrengthTicker();
            level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    critical ? SoundEvents.PLAYER_ATTACK_CRIT : SoundEvents.PLAYER_ATTACK_STRONG,
                    SoundSource.BLOCKS, 0.7F, critical ? 1.0F : 0.8F);
        }
    }

    private static boolean isCriticalHit(ServerPlayer player, float strength) {
        return strength > 0.9F
                && player.fallDistance > 0.0F
                && !player.onGround()
                && !player.onClimbable()
                && !player.isInWater()
                && !player.hasEffect(MobEffects.BLINDNESS)
                && !player.isPassenger()
                && !player.isSprinting();
    }

    public static void onProjectileImpact(ProjectileImpactEvent event) {
        Projectile projectile = event.getProjectile();
        if (!(projectile.level() instanceof ServerLevel level) || projectile.isRemoved()) {
            return;
        }
        if (!(event.getRayTraceResult() instanceof BlockHitResult hit)) {
            return;
        }
        // Fireballs/wither skulls are handled through their explosion damage.
        if (projectile instanceof AbstractHurtingProjectile) {
            return;
        }
        BlockPos pos = hit.getBlockPos();
        WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(level, pos);
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            return;
        }
        CombatWalkerState state = access.getCombatWalkerState();
        if (state == null || state.isDestroyed() || state.isConstructionMode()) {
            return;
        }
        CompoundTag data = projectile.getPersistentData();
        CompoundTag hitWalkers = data.getCompound(HIT_WALKERS_TAG);
        String walkerKey = core.walkerId().toString();
        if (hitWalkers.getBoolean(walkerKey)) {
            return;
        }
        float damage = projectileDamage(projectile);
        if (!Float.isFinite(damage) || damage <= 0.0F) {
            return;
        }
        DamageSource source = projectileDamageSource(level, projectile);
        CombatWalkerHit walkerHit = CombatWalkerHit.projectile(projectile, projectile.getOwner(),
                hit.getLocation(), pos, hit.getDirection());
        if (CombatWalkerDamage.hurt(core, damage, source, walkerHit)) {
            hitWalkers.putBoolean(walkerKey, true);
            data.put(HIT_WALKERS_TAG, hitWalkers);
        }
    }

    private static float projectileDamage(Projectile projectile) {
        if (projectile instanceof AbstractArrow arrow) {
            double raw = arrow instanceof ThrownTrident ? 8.0
                    : arrow.getDeltaMovement().length() * arrow.getBaseDamage();
            if (!Double.isFinite(raw) || raw <= 0.0) {
                return 0.0F;
            }
            int damage = Mth.ceil(Math.min(raw, 1000000.0));
            if (arrow.isCritArrow()) {
                damage += arrow.getRandom().nextInt(damage / 2 + 2);
            }
            return (float) damage;
        }
        double speed = projectile.getDeltaMovement().length();
        if (!Double.isFinite(speed) || speed <= 0.0) {
            return 0.0F;
        }
        return (float) Math.max(1.0, Math.min(20.0, speed * 2.0));
    }

    private static DamageSource projectileDamageSource(ServerLevel level, Projectile projectile) {
        if (projectile instanceof AbstractArrow arrow) {
            return level.damageSources().arrow(arrow, arrow.getOwner());
        }
        if (projectile instanceof Fireball fireball) {
            return level.damageSources().fireball(fireball, fireball.getOwner());
        }
        if (projectile instanceof WitherSkull skull) {
            return level.damageSources().witherSkull(skull, skull.getOwner());
        }
        return level.damageSources().thrown(projectile, projectile.getOwner());
    }

    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        List<BlockPos> affected = event.getAffectedBlocks();
        if (affected.isEmpty()) {
            return;
        }
        Explosion explosion = event.getExplosion();
        Vec3 center = explosion.center();
        float radius = explosion.radius();
        double range = radius * 2.0D;

        Map<UUID, WalkerCoreBlockEntity> cores = new HashMap<>();
        Map<UUID, ExplosionContact> nearest = new HashMap<>();
        Map<UUID, WalkerCoreBlockEntity> subLevelCores = new HashMap<>();

        Iterator<BlockPos> iterator = affected.iterator();
        while (iterator.hasNext()) {
            BlockPos pos = iterator.next();
            SubLevel sub = Sable.HELPER.getContaining(level, pos);
            if (sub == null) {
                continue;
            }
            WalkerCoreBlockEntity core = subLevelCores.computeIfAbsent(sub.getUniqueId(),
                    ignored -> CombatWalkerControllerBlock.findWalkerCoreInSubLevel(level, sub));
            if (!(core instanceof CombatWalkerAccess access)) {
                continue;
            }
            CombatWalkerState state = access.getCombatWalkerState();
            if (state == null || state.isDestroyed() || state.isConstructionMode()) {
                continue;
            }
            iterator.remove();
            UUID walkerId = core.walkerId();
            cores.putIfAbsent(walkerId, core);
            Vec3 worldPos = sub.logicalPose().transformPosition(Vec3.atCenterOf(pos));
            double distance = worldPos.distanceTo(center);
            ExplosionContact previous = nearest.get(walkerId);
            if (previous == null || distance < previous.distance()) {
                nearest.put(walkerId, new ExplosionContact(distance, worldPos, pos.immutable()));
            }
        }

        if (range <= 0.0D) {
            return;
        }
        DamageSource source = level.damageSources().explosion(explosion);
        for (Map.Entry<UUID, WalkerCoreBlockEntity> entry : cores.entrySet()) {
            ExplosionContact contact = nearest.get(entry.getKey());
            if (contact == null) {
                continue;
            }
            double distance = contact.distance();
            double impact = Math.max(0.0D, 1.0D - distance / range);
            double raw = (impact * impact + impact) * 0.5D * 7.0D * range + 1.0D;
            float damage = (float) Math.min(raw, 1000000.0D);
            CombatWalkerHit hit = CombatWalkerHit.explosion(explosion.getIndirectSourceEntity(),
                    explosion.getDirectSourceEntity(), contact.worldPos(), contact.blockPos(), explosion);
            CombatWalkerDamage.hurt(entry.getValue(), damage, source, hit);
        }
    }
}
