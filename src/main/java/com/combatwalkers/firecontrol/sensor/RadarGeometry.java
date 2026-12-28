package com.combatwalkers.firecontrol.sensor;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/**
 * Shared logical-world radar frame for one walker. The origin follows the
 * hull's Sable pose and the forward vector is the horizontal projection of the
 * hull's facing, so the scanner, HUD heading and station coordinates agree.
 */
public final class RadarGeometry {
    private static final double HORIZONTAL_EPSILON = 1.0E-9D;

    public record Frame(Vec3 origin, Vec3 forward, float frameYaw) {
        public Frame {
            Objects.requireNonNull(origin, "origin");
            Objects.requireNonNull(forward, "forward");
            if (!finite(origin) || !finite(forward)) {
                throw new IllegalArgumentException("radar frame must be finite");
            }
            if (!Float.isFinite(frameYaw)) {
                throw new IllegalArgumentException("frameYaw must be finite: " + frameYaw);
            }
        }
    }

    private RadarGeometry() {
    }

    public static Frame frame(ServerLevel level, WalkerCoreBlockEntity core) {
        SubLevel hull = Sable.HELPER.getContaining(level, core.getBlockPos());
        Vec3 localCenter = Vec3.atCenterOf(core.getBlockPos());
        Vec3 origin = hull == null || hull.isRemoved()
                ? localCenter
                : hull.logicalPose().transformPosition(localCenter);
        Direction facing = core.facing();
        Vec3 localForward = Vec3.atLowerCornerOf(facing.getNormal());
        Vec3 worldForward = hull == null || hull.isRemoved()
                ? localForward
                : hull.logicalPose().transformNormal(localForward);
        Vec3 horizontal = new Vec3(worldForward.x, 0.0D, worldForward.z);
        if (!finite(horizontal) || horizontal.lengthSqr() <= HORIZONTAL_EPSILON) {
            horizontal = new Vec3(localForward.x, 0.0D, localForward.z);
        }
        if (!finite(horizontal) || horizontal.lengthSqr() <= HORIZONTAL_EPSILON) {
            horizontal = new Vec3(0.0D, 0.0D, 1.0D);
        }
        horizontal = horizontal.normalize();
        float yaw = (float) Math.toDegrees(Math.atan2(-horizontal.x, horizontal.z));
        return new Frame(origin, horizontal, yaw);
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
}
