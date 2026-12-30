package com.combatwalkers.content;

import com.combatwalkers.config.CombatWalkersConfig;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.monster.Enemy;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;

/**
 * Lowest-priority target goal that lets an idle hostile mob pick a nearby
 * walker hitbox as its target. It never overrides a living target the mob
 * already has, and clears the target when the proxy goes away.
 */
final class CombatWalkerHitboxTargetGoal extends Goal {
    static final double MAX_RANGE = 32.0D;
    private static final long OFFER_TTL_TICKS = 40L;

    private final Mob mob;
    @Nullable
    private CombatWalkerHitbox offered;
    private long offeredAt;
    @Nullable
    private CombatWalkerHitbox engaged;

    CombatWalkerHitboxTargetGoal(Mob mob) {
        this.mob = mob;
        this.setFlags(EnumSet.of(Goal.Flag.TARGET));
    }

    void offer(CombatWalkerHitbox box, long gameTime) {
        if (engaged != null) {
            return;
        }
        offered = box;
        offeredAt = gameTime;
    }

    @Override
    public boolean canUse() {
        if (!CombatWalkersConfig.HOSTILE_MOBS_TARGET_WALKERS.get()) {
            offered = null;
            return false;
        }
        CombatWalkerHitbox box = offered;
        if (box == null || box.isRemoved() || mob.level().getGameTime() - offeredAt > OFFER_TTL_TICKS) {
            offered = null;
            return false;
        }
        return idle(mob) && canTarget(mob, box) && inRange(mob, box);
    }

    @Override
    public void start() {
        CombatWalkerHitbox box = offered;
        offered = null;
        if (box == null) {
            return;
        }
        engaged = box;
        mob.setTarget(box);
    }

    @Override
    public boolean canContinueToUse() {
        if (!CombatWalkersConfig.HOSTILE_MOBS_TARGET_WALKERS.get()) {
            return false;
        }
        CombatWalkerHitbox box = engaged;
        return box != null && mob.getTarget() == box && !box.isRemoved()
                && inRange(mob, box) && canTarget(mob, box);
    }

    @Override
    public void stop() {
        if (engaged != null && mob.getTarget() == engaged) {
            mob.setTarget(null);
        }
        engaged = null;
        offered = null;
    }

    static boolean idle(Mob mob) {
        if (mob instanceof CombatWalkerHitbox || !mob.isAlive() || mob.isNoAi()) {
            return false;
        }
        var target = mob.getTarget();
        return target == null || !target.isAlive();
    }

    static boolean eligible(Mob mob) {
        if (mob instanceof Enemy) {
            return true;
        }
        for (var wrapped : mob.targetSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof HurtByTargetGoal) {
                return true;
            }
        }
        return false;
    }

    static boolean canTarget(Mob mob, CombatWalkerHitbox box) {
        return mob.canAttack(box) && mob.canAttackType(box.getType())
                && !mob.isAlliedTo(box) && mob.isWithinRestriction(box.blockPosition());
    }

    static boolean inRange(Mob mob, CombatWalkerHitbox box) {
        double follow = mob.getAttributeValue(Attributes.FOLLOW_RANGE);
        double range = Math.max(4.0D, Math.min(MAX_RANGE, follow));
        return box.getBoundingBox().distanceToSqr(mob.getEyePosition()) <= range * range;
    }
}
