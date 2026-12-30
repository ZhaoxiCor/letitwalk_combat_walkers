package com.combatwalkers.mixin;

import dev.ryanhcode.sable.Sable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.function.Predicate;

/**
 * Sable's {@code BlockGetter.clip} override returns a block hit whose location
 * still uses the struck sub-level's plot coordinates. CBC's cannon projectiles
 * convert that location back (via {@code CBCCompatTransformers}), but Ritchie's
 * ProjectileBurst (shrapnel / grapeshot / flak bursts) feeds it straight into
 * {@code ProjectileUtil.getEntityHitResult} as the ray end point, so the entity
 * query runs from the sub-projectile's world position to a plot coordinate tens
 * of millions of blocks away and misses entities on the walker.
 *
 * <p>This redirect only changes the ray end for the entity query: a block hit
 * location inside the Sable plot grid is projected out to world space. The
 * original block hit result (plot-space BlockPos) is returned unchanged to the
 * caller, so CBC's block damage, partial block damage and the block-change
 * guard keep working as before.</p>
 *
 * <p>Targets the Ritchie's ProjectileBurst class by name so no compile-time
 * dependency on Ritchies or CBC is needed; Ritchies is a required transitive
 * dependency of CBC, which this mod already depends on.</p>
 */
@Mixin(targets = "rbasamoyai.ritchiesprojectilelib.projectile_burst.ProjectileBurst")
public abstract class ProjectileBurstSableEntityQueryMixin {
    @Redirect(method = "clipAndDamage(Lrbasamoyai/ritchiesprojectilelib/projectile_burst/ProjectileBurst$SubProjectile;)Lnet/minecraft/world/phys/HitResult;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/projectile/ProjectileUtil;getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;"))
    private static EntityHitResult cbw$projectSableHitBeforeEntityQuery(Level level, Entity projectile,
                                                                       Vec3 start, Vec3 end, AABB searchBox,
                                                                       Predicate<Entity> predicate, float margin) {
        Vec3 worldEnd = end;
        if (level != null && end != null && !level.isClientSide) {
            try {
                Vec3 projected = Sable.HELPER.projectOutOfSubLevel(level, end);
                if (projected != null) {
                    worldEnd = projected;
                }
            } catch (RuntimeException ignored) {
                // Keep the original end point when Sable cannot resolve the pose.
            }
        }
        return ProjectileUtil.getEntityHitResult(level, projectile, start, worldEnd, searchBox, predicate, margin);
    }
}
