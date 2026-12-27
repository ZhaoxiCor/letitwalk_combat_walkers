package com.combatwalkers.content;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.ProjectileContext;
import rbasamoyai.createbigcannons.munitions.autocannon.ap_round.APAutocannonProjectile;
import rbasamoyai.createbigcannons.munitions.config.components.BallisticPropertiesComponent;
import rbasamoyai.createbigcannons.munitions.config.components.EntityDamagePropertiesComponent;

/**
 * Training autocannon projectile built on CBC's autocannon AP projectile.
 * Direct damage is customised to 3; on impact it triggers a radius-1
 * explosion dealing 2 damage to nearby entities. It is rendered with CBC's
 * AutocannonProjectileRenderer (projectile model).
 */
public class TrainingAutocannonProjectile extends APAutocannonProjectile {
    private static final EntityDamagePropertiesComponent DAMAGE =
            new EntityDamagePropertiesComponent(3.0F, false, true, false, 0.0F);
    private static final BallisticPropertiesComponent BALLISTICS =
            new BallisticPropertiesComponent(0.0D, 0.0D, false, 1.0F, 0.0F, 1.0F, 0.99F);
    private boolean trainingExploded;
    /**
     * Live pilot reference while this projectile is in the current server
     * session. Projectile.setOwner also persists the pilot UUID, which is used
     * to re-resolve the owner after a chunk reload.
     */
    @Nullable
    private Player trainingPilot;

    public TrainingAutocannonProjectile(EntityType<? extends TrainingAutocannonProjectile> type, Level level) {
        super(type, level);
    }

    @Override
    public EntityDamagePropertiesComponent getDamageProperties() {
        return DAMAGE;
    }

    /** Binds the server-authenticated pilot who fired this training round. */
    public void setTrainingPilot(@Nullable Player pilot) {
        trainingPilot = pilot;
        if (pilot != null) {
            setOwner(pilot);
        }
    }

    @Nullable
    private Player resolveTrainingPilot() {
        if (trainingPilot != null && !trainingPilot.isRemoved()) {
            return trainingPilot;
        }
        Entity owner = getOwner();
        return owner instanceof Player player && !player.isRemoved() ? player : null;
    }

    @Override
    public boolean canHitEntity(Entity target) {
        if (!super.canHitEntity(target)) {
            return false;
        }
        return target instanceof LivingEntity
                && level() instanceof ServerLevel server
                && WalkerWeaponDamage.canHarm(server, resolveTrainingPilot(), target);
    }

    @Override
    protected BallisticPropertiesComponent getBallisticProperties() {
        return BALLISTICS;
    }

    @Override
    protected AbstractCannonProjectile.ImpactResult calculateBlockPenetration(
            ProjectileContext context, BlockState state, BlockHitResult hit) {
        triggerExplosion(hit.getLocation(), null);
        return new AbstractCannonProjectile.ImpactResult(
                AbstractCannonProjectile.ImpactResult.KinematicOutcome.STOP, true);
    }

    @Override
    protected boolean onImpact(HitResult hit, AbstractCannonProjectile.ImpactResult result,
                               ProjectileContext context) {
        Entity direct = hit instanceof EntityHitResult entityHit ? entityHit.getEntity() : null;
        triggerExplosion(hit.getLocation(), direct);
        return super.onImpact(hit, result, context);
    }

    private void triggerExplosion(Vec3 location, @Nullable Entity directTarget) {
        if (trainingExploded || !(level() instanceof ServerLevel server)) {
            return;
        }
        trainingExploded = true;
        WalkerWeaponEffects.explode(server, location, 1.0F, 2.0F, directTarget, this,
                resolveTrainingPilot());
    }

    @Override
    protected DamageSource getEntityDamage(Entity entity) {
        return entity.level() instanceof ServerLevel server
                ? server.damageSources().mobProjectile(this, resolveTrainingPilot())
                : entity.level().damageSources().generic();
    }
}
