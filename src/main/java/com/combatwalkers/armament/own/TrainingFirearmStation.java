package com.combatwalkers.armament.own;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.AimIntent;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.FireReason;
import com.combatwalkers.armament.contract.StationDescriptor;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.StationTickContext;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.CombatWalkerWeaponProxyBlockEntity;
import com.combatwalkers.content.TrainingAutocannonItem;
import com.combatwalkers.content.TrainingAutocannonProjectile;
import com.combatwalkers.content.WalkerArmAim;
import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.content.WalkerFirearm;
import com.combatwalkers.content.WeaponBallistics;
import com.combatwalkers.content.WeaponDispersion;
import com.combatwalkers.content.WeaponDispersionState;
import com.combatwalkers.content.WalkerWeaponEffects;
import com.combatwalkers.content.WalkerWeaponDamage;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import com.combatwalkers.network.CombatWalkerTracerPayload;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.index.CBCSoundEvents;
import rbasamoyai.createbigcannons.munitions.autocannon.AbstractAutocannonProjectile;
import rbasamoyai.createbigcannons.utils.CBCUtils;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Self-made item firearm adapter carried by a walker hand.
 *
 * <p>This owns firearm-specific cycle, magazine, reload, hit/projectile and
 * sound behavior. Trigger authorization and targeting arrive as neutral intent
 * from the armament coordinator. Left mouse fires the mech-left hand weapon,
 * right mouse the mech-right one; empty magazines reload from the weapon proxy
 * on demand when the reload completes.</p>
 */
public final class TrainingFirearmStation implements WeaponStation {
    private static final double SMG_RANGE = 160.0D;
    private static final float SMG_TRACER_SPEED = 16.0F;
    private static final double AUTOCANNON_SPEED = TrainingAutocannonItem.PROJECTILE_SPEED;
    private static final double ASSIST_ALIGN_TOLERANCE_COS = Math.cos(Math.toRadians(4.0D));

    private record Shot(Vec3 muzzle, Vec3 direction) {
    }

    private final BlockPos handPos;
    private final WalkerWeaponState state;
    private final StationDescriptor descriptor;

    public TrainingFirearmStation(int handSide, BlockPos handPos, WalkerWeaponState state) {
        this.handPos = handPos.immutable();
        this.state = state;
        this.descriptor = new StationDescriptor(
                StationId.hand(handSide),
                ModRegistry.id("training_firearm"),
                handSide == WalkerWeaponSystem.HAND_RIGHT ? TriggerGroup.SECONDARY : TriggerGroup.PRIMARY,
                ActivationMode.HOLD,
                true,
                true);
    }

    @Override
    public StationDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public boolean hasSameAdapterIdentity(WeaponStation candidate) {
        return candidate instanceof TrainingFirearmStation other && handPos.equals(other.handPos)
                && state == other.state && WeaponStation.super.hasSameAdapterIdentity(other);
    }

    @Override
    public ExecutionResult tick(StationTickContext context, TriggerIntent trigger) {
        ServerLevel server = context.level();
        WalkerCoreBlockEntity core = context.core();
        CombatWalkerAccess access = context.access();
        ItemStack weapon = state.weapon(handPos);
        if (weapon.isEmpty() || !(weapon.getItem() instanceof WalkerFirearm firearm)) {
            return ExecutionResult.idle(ExecutionReason.NO_WEAPON);
        }
        WalkerWeaponState.HandEntry entry = state.handEntry(handPos);
        if (entry == null) {
            return ExecutionResult.idle(ExecutionReason.NO_WEAPON);
        }
        WeaponDispersion dispersion = firearm.dispersion(weapon);
        WeaponDispersionState dispersionState = entry.dispersionState();
        dispersionState.advance(context.gameTime(), dispersion);
        CombatWalkerState combat = access.getCombatWalkerState();
        if (combat == null || combat.isDestroyed()) {
            return ExecutionResult.blocked(ExecutionReason.DESTROYED, false);
        }
        boolean heavy = firearm.explosionRadius(weapon) > 0.0F;
        boolean dirty = false;
        if (entry.fireCooldown() > 0) {
            entry.setFireCooldown(entry.fireCooldown() - 1);
            dirty = true;
        }
        if (combat.isOverheated()) {
            return ExecutionResult.blocked(ExecutionReason.SAFETY_LOCKED, dirty);
        }
        if (entry.reloadTicks() > 0) {
            int remaining = entry.reloadTicks() - 1;
            entry.setReloadTicks(remaining);
            dirty = true;
            if (remaining == 0) {
                boolean loaded = finishReload(server, core, access, state, handPos, weapon, firearm, entry);
                WalkerWeaponEffects.playReloadSound(server, coreWorldPosition(core), false, heavy);
                return loaded
                        ? ExecutionResult.reloading(true)
                        : ExecutionResult.blocked(ExecutionReason.NO_AMMUNITION, true);
            }
            return ExecutionResult.reloading(true);
        }
        boolean fireHeld = trigger.activeFor(descriptor.activationMode());
        if (!fireHeld) {
            if (trigger.blockedBySafety()) {
                return ExecutionResult.blocked(ExecutionReason.SAFETY_LOCKED, dirty);
            }
            return ExecutionResult.idle(ExecutionReason.TRIGGER_INACTIVE, dirty);
        }
        if (entry.magazine() <= 0) {
            startReload(server, core, weapon, firearm, entry, heavy);
            return ExecutionResult.reloading(true);
        }
        if (entry.fireCooldown() > 0) {
            return ExecutionResult.idle(ExecutionReason.COOLDOWN, dirty);
        }
        LegRuntime leg = legForHand(core, handPos);
        // The assist switch remains on when lock is lost and the station falls back
        // to direct aim. A held or unreachable pose must not fire in either case.
        if (access.isAssistAimEnabled() && (context.aimIntent() instanceof AimIntent.None
                || !WalkerArmAim.hasFireSolution(leg, context.gameTime()))) {
            return ExecutionResult.blocked(ExecutionReason.NOT_ALIGNED, dirty);
        }
        Shot shot = aimShot(server, core, handPos, leg);
        if (shot == null) {
            return ExecutionResult.blocked(ExecutionReason.NO_AIM_TARGET, dirty);
        }
        if (context.aimIntent() instanceof AimIntent.Assisted assisted) {
            Vec3 desired = assisted.aimPointFor(firearm.projectileSpeed(weapon));
            Vec3 toDesired = desired.subtract(shot.muzzle());
            if (toDesired.lengthSqr() > 1.0E-8D
                    && shot.direction().dot(toDesired.normalize()) < ASSIST_ALIGN_TOLERANCE_COS) {
                return ExecutionResult.blocked(ExecutionReason.NOT_ALIGNED, dirty);
            }
        }
        if (wouldHitOwnWalker(server, core, shot)) {
            // Shot would hit our own hull/limbs: suppress this trigger
            // without consuming ammo or starting cooldown.
            return ExecutionResult.blocked(ExecutionReason.OWN_BODY_BLOCKED, dirty);
        }
        double energyCost = firearm.energyPerShot(weapon);
        if (energyCost > 0.0D && !combat.spendCapacitance(energyCost)) {
            // Insufficient walker power: the shot is suppressed without
            // consuming ammo, starting cooldown or producing heat.
            return ExecutionResult.blocked(ExecutionReason.INSUFFICIENT_POWER, dirty);
        }
        Vec3 nominalDirection = shot.direction();
        Vec3 launchDirection = WeaponBallistics.applyDispersion(
                nominalDirection, dispersionState.recoilDegrees(),
                dispersionState.effectiveSpreadDegrees(dispersion), server.random);
        Player pilot = access.getAuthenticatedPilot(context.gameTime());
        boolean discharged = fireShot(server, core, handPos, weapon, firearm,
                new Shot(shot.muzzle(), launchDirection), pilot);
        dispersionState.recordShot(context.gameTime(), dispersion);
        double heatCost = firearm.heatPerShot(weapon);
        if (heatCost > 0.0D) {
            combat.addHeat(heatCost);
        }
        entry.setFireCooldown(Math.max(1, firearm.fireIntervalTicks(weapon)));
        int remaining = entry.magazine() - 1;
        entry.setMagazine(remaining);
        dirty = true;
        if (remaining <= 0) {
            startReload(server, core, weapon, firearm, entry, heavy);
        }
        if (discharged) {
            context.receipts().confirmed(1);
            return ExecutionResult.fired(true);
        }
        // Dispatch happened but the adapter's own projectile was not accepted
        // by the world: never present this as a confirmed shot.
        context.receipts().notDischarged(FireReason.PROJECTILE_NOT_SPAWNED);
        return ExecutionResult.blocked(ExecutionReason.DISPATCH_FAILED, true);
    }

    private static void startReload(ServerLevel server, WalkerCoreBlockEntity core, ItemStack weapon,
                                    WalkerFirearm firearm, WalkerWeaponState.HandEntry entry, boolean heavy) {
        entry.setReloadTicks(Math.max(1, firearm.reloadTicks(weapon)));
        WalkerWeaponEffects.playReloadSound(server, coreWorldPosition(core), true, heavy);
    }

    private static boolean finishReload(ServerLevel server, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                                        WalkerWeaponState state, BlockPos handPos, ItemStack weapon,
                                        WalkerFirearm firearm, WalkerWeaponState.HandEntry entry) {
        int magazineSize = firearm.magazineSize(weapon);
        if (magazineSize <= 0) {
            entry.setMagazine(0);
            return false;
        }
        BlockPos proxyPos = state.proxyPos();
        if (proxyPos == null || !(server.getBlockEntity(proxyPos) instanceof CombatWalkerWeaponProxyBlockEntity)) {
            proxyPos = WalkerWeaponSystem.findProxyPos(core);
            if (proxyPos != null) {
                state.setProxyPos(proxyPos);
            }
        }
        if (proxyPos == null) {
            entry.setMagazine(0);
            return false;
        }
        int available = WalkerWeaponSystem.reloadFromAdjacent(server, proxyPos, core, handPos, magazineSize);
        if (available <= 0) {
            entry.setMagazine(0);
            return false;
        }
        ItemStack loaded = WalkerWeaponSystem.consumeAmmo(core, handPos, Math.min(magazineSize, available));
        int rounds = Math.min(magazineSize, loaded.getCount());
        // Remember the exact rounds consumed into the magazine, not just a
        // count: clearing/swapping the weapon or mark must return the same
        // item stack even after the buffer itself has been drained.
        entry.setMagazine(loaded, rounds);
        return rounds > 0;
    }

    private static boolean fireShot(ServerLevel server, WalkerCoreBlockEntity core, BlockPos handPos, ItemStack weapon,
                                    WalkerFirearm firearm, Shot shot, @Nullable Player pilot) {
        if (weapon.getItem() instanceof TrainingAutocannonItem) {
            TrainingAutocannonProjectile projectile =
                    ModRegistry.TRAINING_AUTOCANNON_PROJECTILE.get().create(server);
            if (projectile == null) {
                return false;
            }
            // The shot origin is already the rendered barrel tip; no extra
            // forward offset may be added or the projectile spawns off-gun.
            configureProjectile(projectile, shot.muzzle(), shot.direction(),
                    (float) AUTOCANNON_SPEED, 100, false);
            projectile.setTrainingPilot(pilot);
            boolean accepted = server.addFreshEntity(projectile);
            CBCUtils.playBlastLikeSoundOnServer(server, shot.muzzle().x, shot.muzzle().y, shot.muzzle().z,
                    CBCSoundEvents.FIRE_AUTOCANNON.getMainEvent(), SoundSource.PLAYERS,
                    12.0F, 1.0F, 5.0F);
            return accepted;
        } else {
            // SMG: instant hitscan damage + CBC-rendered visual-only tracer.
            fireSmgHitscan(server, core, shot, firearm.damage(weapon), pilot);
            // Previous effective gain was clamped to 1.0 by SoundEngine;
            // 0.5 is a true half-volume.
            WalkerWeaponEffects.playAudibleSound(server, shot.muzzle(),
                    CBCSoundEvents.FIRE_MACHINE_GUN.getMainEvent(), SoundSource.PLAYERS,
                    0.3F, 0.75F, 64.0D);
            return true;
        }
    }

    private static void fireSmgHitscan(ServerLevel server, WalkerCoreBlockEntity core, Shot shot,
                                       float damage, @Nullable Player pilot) {
        Vec3 muzzle = shot.muzzle();
        Vec3 direction = shot.direction();
        Vec3 end = muzzle.add(direction.scale(SMG_RANGE));

        ClipContext clipContext = new ClipContext(muzzle, end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty());
        Set<UUID> ownSubLevels = WalkerBodyFilter.subLevelIds(core);
        if (!ownSubLevels.isEmpty() && clipContext instanceof ClipContextExtension extension) {
            extension.sable$setSubLevelIgnoring(sub -> ownSubLevels.contains(sub.getUniqueId()));
        }
        HitResult blockHit = WalkerBodyFilter.toWorldHit(server, server.clip(clipContext));
        Vec3 impact = end;
        double bestDistSq = SMG_RANGE * SMG_RANGE;
        if (blockHit.getType() == HitResult.Type.BLOCK) {
            impact = blockHit.getLocation();
            bestDistSq = muzzle.distanceToSqr(impact);
        }

        // Friendly/protected entities are not candidates at all. The projectile
        // passes through them exactly as it passes through neutral observers;
        // it never stops on an ally without dealing damage.
        Predicate<Entity> filter = entity -> entity instanceof LivingEntity
                && entity.isAlive() && entity.isPickable()
                && !entity.isSpectator() && !(entity instanceof Projectile)
                && WalkerWeaponDamage.canHarm(server, pilot, entity);
        Entity hitEntity = null;
        Vec3 hitPoint = impact;
        double segment = 24.0D;
        double from = 0.0D;
        double limit = Math.sqrt(bestDistSq);
        while (from < limit) {
            double to = Math.min(limit, from + segment);
            AABB box = new AABB(muzzle.add(direction.scale(from)), muzzle.add(direction.scale(to))).inflate(1.0D);
            for (Entity candidate : server.getEntities((Entity) null, box, filter)) {
                AABB hitBox = candidate.getBoundingBox().inflate(0.3D);
                Optional<Vec3> clip = hitBox.clip(muzzle, end);
                if (clip.isEmpty()) {
                    continue;
                }
                double distSq = muzzle.distanceToSqr(clip.get());
                if (distSq <= bestDistSq) {
                    bestDistSq = distSq;
                    hitPoint = clip.get();
                    hitEntity = candidate;
                    limit = Math.sqrt(bestDistSq);
                }
            }
            from = to;
        }
        if (hitEntity instanceof LivingEntity living && pilot != null) {
            hitEntity.invulnerableTime = 0;
            // Attributed player attack: vanilla now handles anger, kill credit,
            // PvP eligibility and knockback away from the actual pilot. Adding
            // a second manual knockback would double the impulse.
            living.hurt(server.damageSources().playerAttack(pilot), damage);
        }

        sendTracer(server, muzzle, hitPoint);
        double rangeSq = WalkerWeaponEffects.PARTICLE_VIEW_RANGE * WalkerWeaponEffects.PARTICLE_VIEW_RANGE;
        for (ServerPlayer player : server.players()) {
            if (player.distanceToSqr(hitPoint.x, hitPoint.y, hitPoint.z) > rangeSq) {
                continue;
            }
            server.sendParticles(player, ParticleTypes.CRIT, true,
                    hitPoint.x, hitPoint.y, hitPoint.z, 3, 0.04D, 0.04D, 0.04D, 0.0D);
            server.sendParticles(player, ParticleTypes.SMOKE, true,
                    hitPoint.x, hitPoint.y, hitPoint.z, 2, 0.03D, 0.03D, 0.03D, 0.01D);
        }
    }

    /**
     * True when the shot ray intersects any block belonging to this walker's
     * own Sable sub-levels (hull, arms, legs, joints). External blocks are
     * ignored for this check: the shot is only blocked when the walker's own
     * body is the first block hit along the trajectory.
     */
    private static boolean wouldHitOwnWalker(ServerLevel server, WalkerCoreBlockEntity core, Shot shot) {
        Set<UUID> ownSubLevels = WalkerBodyFilter.subLevelIds(core);
        if (ownSubLevels.isEmpty()) {
            return false;
        }
        Vec3 end = shot.muzzle().add(shot.direction().scale(SMG_RANGE));
        ClipContext context = new ClipContext(shot.muzzle(), end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                net.minecraft.world.phys.shapes.CollisionContext.empty());
        HitResult hit = server.clip(context);
        if (hit.getType() != HitResult.Type.BLOCK || !(hit instanceof BlockHitResult blockHit)) {
            return false;
        }
        SubLevel subLevel = Sable.HELPER.getContaining(server, blockHit.getBlockPos());
        return subLevel != null && ownSubLevels.contains(subLevel.getUniqueId());
    }

    private static void sendTracer(ServerLevel server, Vec3 start, Vec3 end) {
        Vec3 delta = end.subtract(start);
        double distance = delta.length();
        if (distance < 1.0E-4D) {
            return;
        }
        Vec3 dir = delta.scale(1.0D / distance);
        CombatWalkerTracerPayload payload = new CombatWalkerTracerPayload(
                start.x, start.y, start.z,
                (float) dir.x, (float) dir.y, (float) dir.z,
                SMG_TRACER_SPEED, (float) distance);
        double rangeSq = WalkerWeaponEffects.PARTICLE_VIEW_RANGE * WalkerWeaponEffects.PARTICLE_VIEW_RANGE;
        for (ServerPlayer player : server.players()) {
            if (player.distanceToSqr(start.x, start.y, start.z) <= rangeSq) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    @Nullable
    private static Shot aimShot(ServerLevel server, WalkerCoreBlockEntity core, BlockPos handPos,
                                @Nullable LegRuntime leg) {
        Vec3 localMuzzle = Vec3.atLowerCornerOf(handPos).add(0.5D, 0.5D, 0.5D);
        Vec3 localDirection = new Vec3(0.0D, 0.0D, 1.0D);
        if (leg != null) {
            WalkerArmAim.HandPose pose = WalkerArmAim.currentAimPose(core, leg);
            if (pose == null) {
                return null;
            }
            localMuzzle = Vec3.atLowerCornerOf(core.getBlockPos()).add(pose.position());
            localDirection = pose.direction();
        }
        Vec3 muzzle;
        Vec3 direction;
        SubLevel hull = Sable.HELPER.getContaining(server, core.getBlockPos());
        if (hull != null && !hull.isRemoved()) {
            muzzle = hull.logicalPose().transformPosition(localMuzzle);
            direction = hull.logicalPose().transformNormal(localDirection).normalize();
        } else {
            muzzle = localMuzzle;
            direction = localDirection.normalize();
        }
        // Always fire along the hand/gun's current forward axis. Do NOT redirect
        // toward the pilot's crosshair target, even at the limits of direct aim.
        if (direction.lengthSqr() < 1.0E-8D || !isFinite(direction)) {
            return null;
        }
        return new Shot(muzzle, direction);
    }

    private static void configureProjectile(AbstractAutocannonProjectile projectile,
                                            Vec3 spawn, Vec3 direction, float speed, int lifetime, boolean tracer) {
        projectile.setPos(spawn.x, spawn.y, spawn.z);
        projectile.setChargePower(1.0F);
        projectile.setTracer(tracer);
        projectile.setLifetime(lifetime);
        projectile.setOrientation(direction);
        projectile.shoot(direction.x, direction.y, direction.z, speed, 0.0F);
        projectile.setXRot((float) -Math.toDegrees(Math.asin(Math.max(-1.0D, Math.min(1.0D, direction.y)))));
        projectile.setYRot((float) Math.toDegrees(Math.atan2(-direction.x, direction.z)));
        projectile.xRotO = projectile.getXRot();
        projectile.yRotO = projectile.getYRot();
    }

    @Nullable
    private static LegRuntime legForHand(WalkerCoreBlockEntity core, BlockPos handPos) {
        for (LegRuntime leg : core.legs) {
            if (leg == null || !leg.arm) {
                continue;
            }
            BlockPos plot = WalkerArmAim.handPlot(core, leg);
            if (handPos.equals(plot)) {
                return leg;
            }
        }
        return null;
    }

    private static Vec3 coreWorldPosition(WalkerCoreBlockEntity core) {
        Vec3 local = Vec3.atCenterOf(core.getBlockPos());
        if (core.getLevel() != null) {
            SubLevel hull = Sable.HELPER.getContaining(core.getLevel(), core.getBlockPos());
            if (hull != null && !hull.isRemoved()) {
                return hull.logicalPose().transformPosition(local);
            }
        }
        return local;
    }

    private static boolean isFinite(Vec3 vec) {
        return Double.isFinite(vec.x) && Double.isFinite(vec.y) && Double.isFinite(vec.z);
    }
}
