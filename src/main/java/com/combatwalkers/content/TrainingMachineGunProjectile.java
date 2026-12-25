package com.combatwalkers.content;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.ProjectileContext;
import rbasamoyai.createbigcannons.munitions.autocannon.bullet.MachineGunProjectile;
import rbasamoyai.createbigcannons.munitions.config.components.BallisticPropertiesComponent;
import rbasamoyai.createbigcannons.munitions.config.components.EntityDamagePropertiesComponent;

/**
 * Training SMG tracer projectile built on CBC's machine-gun projectile.
 * Uses CBC's machine-gun tracer rendering (1/32 block thick) with custom
 * 1 damage, zero gravity/drag and non-griefing block stops.
 */
public class TrainingMachineGunProjectile extends MachineGunProjectile {
    private static final EntityDamagePropertiesComponent DAMAGE =
            new EntityDamagePropertiesComponent(1.0F, false, true, false, 0.0F);
    private static final BallisticPropertiesComponent BALLISTICS =
            new BallisticPropertiesComponent(0.0D, 0.0D, false, 0.5F, 0.0F, 1.0F, 0.99F);
    private boolean visualOnly;
    private boolean visualDone;
    private float visualSpeed;
    private double visualRemaining;

    public TrainingMachineGunProjectile(EntityType<? extends TrainingMachineGunProjectile> type, Level level) {
        super(type, level);
    }

    /**
     * Configures this entity as a client-only visual tracer segment source.
     * It never exists on the server and performs no collision or damage; it
     * merely feeds CBC's machine-gun tracer renderer along the hitscan path.
     */
    public void configureVisualTracer(Vec3 start, Vec3 direction, float speed, float distance) {
        visualOnly = true;
        visualDone = false;
        visualSpeed = Math.max(0.05F, speed);
        visualRemaining = Math.max(0.05D, distance);
        setPos(start.x, start.y, start.z);
        xOld = start.x;
        yOld = start.y;
        zOld = start.z;
        setDeltaMovement(direction.scale(visualSpeed));
        setOrientation(direction);
        setTracer(true);
        setChargePower(1.0F);
        // CBC's tracer renderer draws a segment of
        // min(distanceMovedThisTick, totalDisplacement - distanceMovedThisTick * (1 - partial))
        // behind the projectile. That formula expects totalDisplacement to be the
        // cumulative distance flown since spawn. A large constant made the first
        // frame draw a full segment BEHIND the muzzle (through the gun); keeping
        // the real cumulative distance pins the tail at the muzzle and lets the
        // tracer extend only forward.
        setTotalDisplacement(0.0D);
        setLifetime(200);
        setXRot((float) -Math.toDegrees(Math.asin(Math.max(-1.0D, Math.min(1.0D, direction.y)))));
        setYRot((float) Math.toDegrees(Math.atan2(-direction.x, direction.z)));
        // Seed BOTH interpolation field sets (xo/yo/zo used by EntityRenderer and
        // CBC's xOld/yOld/zOld) at the muzzle before the first client tick.
        setOldPosAndRot();
    }

    @Override
    public void tick() {
        if (!visualOnly) {
            super.tick();
            return;
        }
        // Keep vanilla render interpolation (xo/yo/zo) and CBC's xOld fields on
        // the previous position, otherwise the first rendered frame interpolates
        // from a stale origin and the tracer appears to come from behind the gun.
        setOldPosAndRot();
        if (visualDone) {
            discard();
            return;
        }
        double step = Math.min(visualSpeed, visualRemaining);
        Vec3 movement = getDeltaMovement();
        if (movement.lengthSqr() > 1.0E-8D) {
            Vec3 delta = movement.normalize().scale(step);
            setPos(getX() + delta.x, getY() + delta.y, getZ() + delta.z);
            setDeltaMovement(delta);
        }
        setTotalDisplacement(getTotalDisplacement() + step);
        visualRemaining -= step;
        if (visualRemaining <= 1.0E-4D) {
            visualDone = true;
        }
    }

    @Override
    public EntityDamagePropertiesComponent getDamageProperties() {
        return DAMAGE;
    }

    @Override
    protected BallisticPropertiesComponent getBallisticProperties() {
        return BALLISTICS;
    }

    @Override
    protected AbstractCannonProjectile.ImpactResult calculateBlockPenetration(
            ProjectileContext context, BlockState state, BlockHitResult hit) {
        return new AbstractCannonProjectile.ImpactResult(
                AbstractCannonProjectile.ImpactResult.KinematicOutcome.STOP, true);
    }

    @Override
    protected DamageSource getEntityDamage(Entity entity) {
        return entity.level().damageSources().generic();
    }
}
