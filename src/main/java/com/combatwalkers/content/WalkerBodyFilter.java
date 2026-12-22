package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Collects the Sable sub-levels that make up a walker (hull plus every limb
 * segment/joint body) so aim raycasts can skip the piloted walker's own
 * structure.
 */
public final class WalkerBodyFilter {
    private WalkerBodyFilter() {
    }

    public static Set<UUID> subLevelIds(WalkerCoreBlockEntity core) {
        Set<UUID> ids = new HashSet<>();
        if (core == null) {
            return ids;
        }
        Level level = core.getLevel();
        if (level != null) {
            SubLevel hull = Sable.HELPER.getContaining(level, core.getBlockPos());
            if (hull != null) {
                ids.add(hull.getUniqueId());
            }
        }
        for (LegRuntime leg : core.legs) {
            if (leg == null || leg.built == null) {
                continue;
            }
            ids.addAll(leg.built.segments);
            for (var joint : leg.built.joints) {
                if (joint == null) {
                    continue;
                }
                if (joint.parent != null) {
                    ids.add(joint.parent);
                }
                if (joint.child != null) {
                    ids.add(joint.child);
                }
            }
        }
        return ids;
    }

    /**
     * Sable's level clip returns block hits in the sub-level's local plot
     * coordinates. Convert them back to world space so aim targets are valid
     * world positions.
     */
    public static HitResult toWorldHit(Level level, HitResult hit) {
        if (level == null || !(hit instanceof BlockHitResult blockHit)
                || hit.getType() != HitResult.Type.BLOCK) {
            return hit;
        }
        SubLevel sub = Sable.HELPER.getContaining(level, blockHit.getBlockPos());
        if (sub == null) {
            return hit;
        }
        Vec3 world = sub.logicalPose().transformPosition(blockHit.getLocation());
        return new BlockHitResult(world, blockHit.getDirection(), blockHit.getBlockPos(), blockHit.isInside());
    }

    /**
     * Client-side helper: resolves the walker currently controlled by a chair
     * from the client-loaded core block entities.
     */
    @Nullable
    public static WalkerCoreBlockEntity findPilotedWalker(Level level, ControlChairBlockEntity chair) {
        if (level == null || chair == null) {
            return null;
        }
        UUID linked = chair.linkedWalker;
        SubLevel chairSub = Sable.HELPER.getContaining(level, chair.getBlockPos());
        UUID chairSubId = chairSub == null ? null : chairSub.getUniqueId();
        WalkerCoreBlockEntity areaMatch = null;
        for (WalkerCoreBlockEntity core : WalkerCoreBlockEntity.CLIENT_LOADED) {
            if (core == null || core.isRemoved() || core.getLevel() != level) {
                continue;
            }
            if (linked != null && linked.equals(core.walkerId())) {
                return core;
            }
            if (chairSubId != null && areaMatch == null && subLevelIds(core).contains(chairSubId)) {
                areaMatch = core;
            }
        }
        return areaMatch;
    }
}
