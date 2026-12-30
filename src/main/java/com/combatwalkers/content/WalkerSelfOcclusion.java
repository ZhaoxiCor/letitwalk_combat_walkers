package com.combatwalkers.content;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.UUID;

/**
 * Own-body Sable ray queries shared by miners and weapon stations.
 *
 * <p>All positions entering this class are logical world positions. Sable's
 * clip returns block hits in the hit sub-level's local plot coordinates, so
 * callers receive the hit projected back through {@link WalkerBodyFilter}.
 * Main-level blocks and sub-levels not owned by the walker are ignored: these
 * queries answer only "does my own hull/limb/joint structure intersect this
 * ray?".</p>
 */
public final class WalkerSelfOcclusion {
    /** Distance kept beyond a miner's mounting block before testing its own body. */
    private static final double MINER_CELL_CLEARANCE = 1.0E-4D;

    private WalkerSelfOcclusion() {
    }

    /**
     * Clips a world-space segment against only the supplied own Sable sub-levels.
     *
     * @return the own-body hit in logical world coordinates, or {@code null}
     *         when the segment does not hit the walker's own structure
     */
    @Nullable
    public static BlockHitResult clipOwnBody(ServerLevel level, Set<UUID> ownSubLevelIds, Vec3 from, Vec3 to) {
        if (level == null || ownSubLevelIds == null || ownSubLevelIds.isEmpty()
                || from == null || to == null || from.distanceToSqr(to) < 1.0E-10D) {
            return null;
        }
        ClipContext clip = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                CollisionContext.empty());
        if (!(clip instanceof ClipContextExtension extension)) {
            return null;
        }
        extension.sable$setIgnoreMainLevel(true);
        extension.sable$setSubLevelIgnoring(sub -> sub == null || !ownSubLevelIds.contains(sub.getUniqueId()));
        HitResult raw = level.clip(clip);
        if (raw.getType() != HitResult.Type.BLOCK || !(raw instanceof BlockHitResult blockHit)) {
            return null;
        }
        HitResult world = WalkerBodyFilter.toWorldHit(level, blockHit);
        return world instanceof BlockHitResult worldHit ? worldHit : blockHit;
    }

    /**
     * Whether this walker's own Sable structure blocks a miner's line to a
     * main-level target block.
     *
     * <p>A miner is mounted inside its own structure, so its centre lies in its
     * mounting block. The query starts immediately outside that one block (in
     * the mounting sub-level's local frame); every later own-body hit along the
     * segment is an occluder. This avoids treating the miner block itself as
     * opaque while still rejecting targets behind the hull, arms, legs or
     * joints.</p>
     */
    public static boolean miningTargetOccluded(ServerLevel level, Set<UUID> ownSubLevelIds, BlockPos minerPos,
                                               Vec3 minerOrigin, BlockPos target) {
        if (level == null || ownSubLevelIds == null || ownSubLevelIds.isEmpty()
                || minerPos == null || minerOrigin == null || target == null) {
            return false;
        }
        Vec3 targetCenter = Vec3.atCenterOf(target);
        Vec3 start = minerOrigin;
        SubLevel owner = Sable.HELPER.getContaining(level, minerPos);
        if (owner != null && !owner.isRemoved() && ownSubLevelIds.contains(owner.getUniqueId())) {
            Vec3 localStart = Vec3.atCenterOf(minerPos);
            Vec3 localTarget = owner.logicalPose().transformPositionInverse(targetCenter);
            Vec3 localDelta = localTarget.subtract(localStart);
            double length = localDelta.length();
            if (length < 1.0E-8D) {
                return false;
            }
            Vec3 localDirection = localDelta.scale(1.0D / length);
            double largestAxis = Math.max(Math.abs(localDirection.x),
                    Math.max(Math.abs(localDirection.y), Math.abs(localDirection.z)));
            if (!(largestAxis > 1.0E-9D)) {
                return false;
            }
            // The ray starts at the centre of a unit block, so the first cell
            // boundary is 0.5 / max(|dx|, |dy|, |dz|) blocks away. Step just
            // past it to exclude only the mounting block itself.
            double exitDistance = 0.5D / largestAxis + MINER_CELL_CLEARANCE;
            start = owner.logicalPose().transformPosition(localStart.add(localDirection.scale(exitDistance)));
        }
        if (start.distanceToSqr(targetCenter) < 1.0E-10D) {
            return false;
        }
        return clipOwnBody(level, ownSubLevelIds, start, targetCenter) != null;
    }
}
