package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.TerrainProbe;
import dev.letitwalk.walker.WalkerFrame;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Server-side flight telemetry sampled for the Control Chair combat walker HUD.
 */
public final class CombatWalkerTelemetry {
    public static final Telemetry IDLE = new Telemetry(0.0F, -1.0F, 0.0F, 0.0F, 0.0F, 0.0F);

    private static final double GROUND_PROBE_DEPTH = 128.0D;

    private CombatWalkerTelemetry() {
    }

    public record Telemetry(float altitudeY, float footClearance,
                            float tiltDeg, float pitchDeg, float rollDeg,
                            float horizontalSpeed) {
    }

    public static Telemetry sample(ServerLevel level, WalkerCoreBlockEntity core) {
        SubLevel hull = Sable.HELPER.getContaining(level, core.getBlockPos());
        Vec3 coreWorld = hull != null
                ? hull.logicalPose().transformPosition(Vec3.atCenterOf(core.getBlockPos()))
                : Vec3.atCenterOf(core.getBlockPos());
        float altitudeY = (float) coreWorld.y;

        float tiltDeg = 0.0F;
        float pitchDeg = 0.0F;
        float rollDeg = 0.0F;
        if (hull != null) {
            Quaterniondc orientation = hull.logicalPose().orientation();
            Vector3d up = orientation.transform(new Vector3d(0.0D, 1.0D, 0.0D));
            tiltDeg = (float) Math.toDegrees(Math.acos(clamp(up.y, -1.0D, 1.0D)));

            Direction facing = core.facing();
            Vec3 worldForward = hull.logicalPose().transformNormal(
                    Vec3.atLowerCornerOf(facing.getNormal()));
            Vec3 worldRight = hull.logicalPose().transformNormal(
                    Vec3.atLowerCornerOf(facing.getClockWise().getNormal()));
            pitchDeg = (float) Math.toDegrees(Math.asin(clamp(worldForward.y, -1.0D, 1.0D)));
            rollDeg = (float) Math.toDegrees(Math.atan2(worldRight.y, up.y));
        }

        float clearance = sampleFootClearance(level, core, hull);
        float horizontalSpeed = sampleHorizontalSpeed(core, hull);
        return new Telemetry(altitudeY, clearance, tiltDeg, pitchDeg, rollDeg, horizontalSpeed);
    }

    private static float sampleHorizontalSpeed(WalkerCoreBlockEntity core, SubLevel hull) {
        double vx = 0.0D;
        double vz = 0.0D;
        if (hull instanceof ServerSubLevel serverHull) {
            RigidBodyHandle handle = RigidBodyHandle.of(serverHull);
            if (handle != null && handle.isValid()) {
                Vector3d velocity = handle.getLinearVelocity(new Vector3d());
                vx = velocity.x;
                vz = velocity.z;
            }
        }
        if (vx == 0.0D && vz == 0.0D && core.hullVelocity != null) {
            vx = core.hullVelocity.x;
            vz = core.hullVelocity.z;
        }
        return (float) Math.hypot(vx, vz);
    }

    private static float sampleFootClearance(ServerLevel level, WalkerCoreBlockEntity core, SubLevel hull) {
        if (core.legs.isEmpty()) {
            return -1.0F;
        }
        Set<UUID> own = new HashSet<>();
        for (LegRuntime leg : core.legs) {
            own.addAll(leg.built.segments);
        }
        own.addAll(core.carried.keySet());

        long time = level.getGameTime();
        final double[] lowest = {Double.POSITIVE_INFINITY};
        TerrainProbe.withIgnored(sub -> own.contains(sub.getUniqueId()), () -> {
            for (LegRuntime leg : core.legs) {
                if (leg.arm) {
                    continue;
                }
                Vec3 foot;
                if (leg.actualFoot != null) {
                    foot = WalkerFrame.outOfFrame(core.toSurface, core.frameScale, leg.actualFoot);
                } else if (leg.flightFoot != null && hull != null) {
                    foot = hull.logicalPose().transformPosition(leg.flightFoot);
                } else {
                    foot = WalkerFrame.outOfFrame(core.toSurface, core.frameScale, leg.footWorld(time));
                }
                TerrainProbe.Ground ground = TerrainProbe.down(
                        level, foot.add(0.0D, 0.2D, 0.0D), GROUND_PROBE_DEPTH, hull);
                if (ground != null) {
                    lowest[0] = Math.min(lowest[0], Math.max(0.0D, foot.y - ground.point().y));
                }
            }
        });
        return Double.isFinite(lowest[0]) ? (float) lowest[0] : -1.0F;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
