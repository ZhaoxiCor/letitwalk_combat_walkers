package com.combatwalkers.armament.compat.createbigcannons;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.contraption.AbstractMountedCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedAutocannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.MountedBigCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;
import rbasamoyai.createbigcannons.cannons.autocannon.IAutocannonBlockEntity;
import rbasamoyai.createbigcannons.cannons.big_cannons.IBigCannonBlockEntity;

/**
 * Samples the muzzle reference/axis of a live mounted CBC cannon using the
 * exact cursor walks of CBC 5.11.7's mounted autocannon and big-cannon
 * {@code fireShot} implementations.
 */
public final class CbcMuzzleSampler {
    private CbcMuzzleSampler() {
    }

    @Nullable
    public static CbcMuzzlePose sample(@Nullable PitchOrientedContraptionEntity entity,
                                       @Nullable AbstractMountedCannonContraption cannon) {
        if (entity == null || cannon == null || !entity.isAlive()) {
            return null;
        }
        BlockPos startPos = cannon.getStartPos();
        if (startPos == null) {
            return null;
        }
        var orientation = cannon.initialOrientation();
        BlockPos referenceCell;
        double backoff;
        if (cannon instanceof MountedAutocannonContraption) {
            BlockPos cursor = startPos.relative(orientation);
            while (cannon.presentBlockEntities.get(cursor) instanceof IAutocannonBlockEntity) {
                cursor = cursor.relative(orientation);
            }
            referenceCell = cursor.relative(orientation);
            backoff = CbcMuzzlePose.AUTOCANNON_SPAWN_BACKOFF;
        } else if (cannon instanceof MountedBigCannonContraption) {
            BlockPos cursor = startPos;
            while (cannon.presentBlockEntities.get(cursor) instanceof IBigCannonBlockEntity) {
                cursor = cursor.relative(orientation);
            }
            referenceCell = cursor.relative(orientation);
            backoff = CbcMuzzlePose.BIG_CANNON_SPAWN_BACKOFF;
        } else {
            return null;
        }
        Vec3 reference = entity.toGlobalVector(Vec3.atCenterOf(referenceCell), 0.0F);
        Vec3 origin = entity.toGlobalVector(Vec3.atCenterOf(BlockPos.ZERO), 0.0F);
        // toGlobalVector works in the contraption's Sable plot frame; station,
        // tracks and projectiles all live in logical world space.
        SubLevel sub = Sable.HELPER.getContaining(entity);
        if (sub != null && !sub.isRemoved()) {
            reference = sub.logicalPose().transformPosition(reference);
            origin = sub.logicalPose().transformPosition(origin);
        }
        Vec3 delta = reference.subtract(origin);
        if (!(delta.lengthSqr() > 1.0E-8D)) {
            return null;
        }
        return new CbcMuzzlePose(reference, delta.normalize(), backoff);
    }
}
