package com.combatwalkers.mixin;

import com.combatwalkers.content.CombatWalkerHitboxManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Predicate;

/**
 * Makes the server-only walker hitbox proxy discoverable by every projectile
 * entity query that goes through {@code ProjectileUtil.getEntityHitResult}.
 *
 * <p>Vanilla stores an entity in the entity section of its position and only
 * visits sections overlapping the query AABB. The walker proxy spans the whole
 * machine (torso, legs, arms), so queries near a part far from the proxy's
 * position section — fragments flying at hull height, shells crossing the
 * upper body — never receive it from {@code level.getEntities} even though its
 * bounding box intersects the query. This mixin explicitly checks the active
 * walker proxies of the queried server level against the same swept ray and
 * predicate and keeps the nearest hit, alongside whatever vanilla found.</p>
 */
@Mixin(ProjectileUtil.class)
public abstract class ProjectileUtilHitMixin {
    @Inject(method = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;",
            at = @At("RETURN"), cancellable = true)
    private static void cbw$includeWalkerProxies(Level level, Entity projectile, Vec3 start, Vec3 end,
                                                 AABB searchBox, Predicate<Entity> predicate, float margin,
                                                 CallbackInfoReturnable<EntityHitResult> cir) {
        if (!(level instanceof ServerLevel server)) {
            return;
        }
        EntityHitResult vanilla = cir.getReturnValue();
        EntityHitResult result = CombatWalkerHitboxManager.includeProxiesInProjectileQuery(
                server, projectile, start, end, searchBox, predicate, margin, vanilla);
        if (result != vanilla) {
            cir.setReturnValue(result);
        }
    }
}
