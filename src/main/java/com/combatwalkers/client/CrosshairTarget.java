package com.combatwalkers.client;

import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.missile.MissileTargets;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Finds the world position under the player's mouse crosshair.
 *
 * The ray ignores the piloted walker's own Sable sub-levels (hull, limbs,
 * joints) so a pilot sitting on or inside the walker aims through their own
 * structure. Entities are searched in short ray segments with small broadphase
 * boxes so long-distance aiming (e.g. a phantom 30 blocks away) stays cheap.
 */
public final class CrosshairTarget {
    public static final double RANGE = 256.0D;
    private static final double ENTITY_SEGMENT = 24.0D;
    private static final double ENTITY_MARGIN = 4.0D;

    private CrosshairTarget() {
    }

    @Nullable
    public static Vec3 pick(Minecraft mc, @Nullable BlockPos pilotedChair) {
        if (mc.player == null || mc.level == null) {
            return null;
        }
        Vec3 eye = mc.player.getEyePosition(1.0F);
        Vec3 look = mc.player.getViewVector(1.0F);
        if (look.lengthSqr() < 1.0E-8D) {
            return null;
        }
        look = look.normalize();
        Vec3 end = eye.add(look.scale(RANGE));

        Vec3 best = end;
        double bestDistSq = RANGE * RANGE;
        ClipContext context = new ClipContext(eye, end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player);
        Predicate<SubLevel> ignoreWalker = ignorePilotedWalker(mc, pilotedChair);
        if (ignoreWalker != null && context instanceof ClipContextExtension extension) {
            extension.sable$setSubLevelIgnoring(ignoreWalker);
        }
        HitResult blockHit = WalkerBodyFilter.toWorldHit(mc.level, mc.level.clip(context));
        if (blockHit.getType() == HitResult.Type.BLOCK) {
            best = blockHit.getLocation();
            bestDistSq = eye.distanceToSqr(best);
        }

        Entity vehicle = mc.player.getVehicle();
        Predicate<Entity> filter = entity -> !entity.isSpectator() && entity.isPickable()
                && entity != mc.player && entity != vehicle && !MissileTargets.isCbcProjectile(entity);
        double limit = Math.min(RANGE, Math.sqrt(bestDistSq));
        EntityHitResult entityHit = null;
        double from = 0.0D;
        while (from < limit) {
            double to = Math.min(limit, from + ENTITY_SEGMENT);
            Vec3 p0 = eye.add(look.scale(from));
            Vec3 p1 = eye.add(look.scale(to));
            AABB box = new AABB(p0, p1).inflate(ENTITY_MARGIN);
            EntityHitResult hit = ProjectileUtil.getEntityHitResult(mc.player, eye, end, box, filter, bestDistSq);
            if (hit != null) {
                entityHit = hit;
                bestDistSq = eye.distanceToSqr(hit.getLocation());
                limit = Math.min(limit, Math.sqrt(bestDistSq));
            }
            from = to;
        }
        return entityHit != null ? entityHit.getLocation() : best;
    }

    @Nullable
    static Predicate<SubLevel> ignorePilotedWalker(Minecraft mc, @Nullable BlockPos chairPos) {
        if (mc.level == null || chairPos == null
                || !(mc.level.getBlockEntity(chairPos) instanceof ControlChairBlockEntity chair)) {
            return null;
        }
        WalkerCoreBlockEntity core = WalkerBodyFilter.findPilotedWalker(mc.level, chair);
        if (core == null) {
            return null;
        }
        Set<UUID> ignored = WalkerBodyFilter.subLevelIds(core);
        return ignored.isEmpty() ? null : sub -> ignored.contains(sub.getUniqueId());
    }
}
