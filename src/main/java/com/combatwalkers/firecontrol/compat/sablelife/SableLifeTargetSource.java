package com.combatwalkers.firecontrol.compat.sablelife;

import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.sensor.TargetObservation;
import dev.sablelife.combat.EntityHitbox;
import dev.sablelife.heart.HeartBlockEntity;
import dev.sablelife.heart.HeartState;
import dev.sablelife.ownership.LoadedCoreIndex;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.List;

/**
 * Optional SableLife bridge. SableLife life forms are physical bodies driven
 * by a loaded heart/life core rather than vanilla LivingEntity instances, so
 * they are enumerated through SableLife's public loaded-core index and exposed
 * as ordinary assist target observations with a world-space bounding box.
 */
public final class SableLifeTargetSource {
    private SableLifeTargetSource() {
    }

    public static boolean isAvailable() {
        return ModList.get().isLoaded("sablelife");
    }

    /**
     * SableLife's module hitbox entities are internal damage proxies, not
     * creatures. The real life form is reported through its heart core.
     */
    public static boolean isInternalEntity(Entity entity) {
        return entity instanceof EntityHitbox;
    }

    public static List<TargetObservation> collect(ServerLevel level, Vec3 origin, double range) {
        return collect(level, AABB.ofSize(origin, range * 2.0D, range * 2.0D, range * 2.0D));
    }

    public static List<TargetObservation> collect(ServerLevel level, AABB search) {
        List<HeartBlockEntity> cores = LoadedCoreIndex.query(level, search);
        if (cores.isEmpty()) {
            return List.of();
        }
        List<TargetObservation> result = new ArrayList<>();
        for (HeartBlockEntity heart : cores) {
            if (heart == null || heart.isRemoved() || !heart.operational()
                    || heart.health().state() != HeartState.ALIVE) {
                continue;
            }
            AABB bounds = LoadedCoreIndex.bounds(heart);
            if (bounds == null || !finite(bounds)) {
                continue;
            }
            if (!search.intersects(bounds)) {
                continue;
            }
            result.add(TargetObservation.of(
                    new AssistTargetKey(AssistTargetKind.SABLELIFE, heart.creatureId()), bounds,
                    "hud.letitwalk_combat_walkers.target.sablelife"));
        }
        return result;
    }

    private static boolean finite(AABB bounds) {
        return Double.isFinite(bounds.minX) && Double.isFinite(bounds.minY) && Double.isFinite(bounds.minZ)
                && Double.isFinite(bounds.maxX) && Double.isFinite(bounds.maxY) && Double.isFinite(bounds.maxZ)
                && bounds.maxX >= bounds.minX && bounds.maxY >= bounds.minY && bounds.maxZ >= bounds.minZ;
    }
}
