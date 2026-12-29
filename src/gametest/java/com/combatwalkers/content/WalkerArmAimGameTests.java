package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import dev.letitwalk.walker.BuiltLeg;
import dev.letitwalk.walker.LegRuntime;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WalkerArmAimGameTests {
    private static final Vec3 SWING = new Vec3(0, 0, 1);
    private static final Vec3 PITCH = new Vec3(1, 0, 0);

    private WalkerArmAimGameTests() {
    }

    @GameTest(template = "chair_test", batch = "walker_arm_aim")
    public static void parallelAxisMovesHandToEitherSide(GameTestHelper h) {
        // A Z hinge leaves the +Z bore direction unchanged. Only the origin moves.
        for (int sign : new int[]{-1, 1}) {
            Vec3 target = new Vec3(sign * 2, -Math.sqrt(12), 6);
            double[] angles = solve(h, target, SWING);
            double error = errorDegrees(target, angles[0], 0);
            if (!(Math.abs(Math.toDegrees(angles[0]) - sign * 30) < 2 && error < 1)) {
                h.fail("Expected " + sign * 30 + " degrees of side swing, got "
                        + Math.toDegrees(angles[0]) + ", aim error " + error);
                return;
            }
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "walker_arm_aim")
    public static void sideSwingAndPitchWorkTogetherFromRest(GameTestHelper h) {
        double swing = Math.toRadians(35);
        double pitch = Math.toRadians(20);
        Vec3 target = origin(swing, pitch).add(direction(swing, pitch).scale(8));
        double[] angles = solve(h, target, SWING, PITCH);
        double error = errorDegrees(target, angles[0], angles[1]);
        if (!(error < 1 && angles[0] > Math.toRadians(10) && angles[1] > Math.toRadians(10))) {
            h.fail("Expected both hinges to aim from rest, got " + Arrays.toString(angles)
                    + ", aim error " + error);
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "walker_arm_aim")
    public static void pitchAloneCannotReachSideTarget(GameTestHelper h) {
        Vec3 target = new Vec3(8, -4, 6);
        double[] angles = solve(h, target, PITCH);
        double error = errorDegrees(target, 0, angles[0]);
        if (!(error > 15)) {
            h.fail("Pitch-only arm should exceed the dead-zone threshold, aim error " + error);
            return;
        }
        h.succeed();
    }

    private static double[] solve(GameTestHelper h, Vec3 target, Vec3... axes) {
        List<BuiltLeg.Joint> joints = new ArrayList<>();
        List<UUID> segments = new ArrayList<>();
        double[][] pivots = new double[axes.length][];
        double[][] restAxes = new double[axes.length][];
        UUID parent = new UUID(0, 0);
        for (int i = 0; i < axes.length; i++) {
            UUID child = new UUID(0, i + 1);
            Vec3 pivot = axes[i].equals(PITCH) ? new Vec3(0, -2, 0) : Vec3.ZERO;
            joints.add(new BuiltLeg.Joint(parent, child, pivot, pivot, axes[i], false));
            segments.add(child);
            pivots[i] = xyz(pivot);
            restAxes[i] = xyz(axes[i]);
            parent = child;
        }
        BuiltLeg built = new BuiltLeg(joints, segments, pivots, restAxes,
                new double[]{0, -4, 0}, false, PITCH, new double[axes.length]);
        LegRuntime leg = new LegRuntime(built, 0, 0, 1, true);
        leg.elbow = -1;
        leg.shoulder = Arrays.asList(axes).indexOf(PITCH);
        leg.armForwardSign = leg.shoulder < 0 ? 0 : -1;
        WalkerArmAim.AimSolution solution = WalkerArmAim.solve(built, leg, built.restFoot, xyz(SWING),
                xyz(target), built.restOffsets, new double[axes.length]);
        if (solution == null || solution.angles().length != axes.length || !Double.isFinite(solution.error())
                || !Arrays.stream(solution.angles()).allMatch(Double::isFinite)) {
            h.fail("Invalid arm solution " + solution);
            return new double[axes.length];
        }
        return solution.angles();
    }

    // Closed-form geometry for two downward links of length 2, with either hinge optional.
    private static Vec3 origin(double swing, double pitch) {
        double drop = 2 + 2 * Math.cos(pitch);
        return new Vec3(drop * Math.sin(swing), -drop * Math.cos(swing), -2 * Math.sin(pitch));
    }

    private static Vec3 direction(double swing, double pitch) {
        return new Vec3(Math.sin(pitch) * Math.sin(swing), -Math.sin(pitch) * Math.cos(swing), Math.cos(pitch));
    }

    private static double errorDegrees(Vec3 target, double swing, double pitch) {
        Vec3 ray = target.subtract(origin(swing, pitch)).normalize();
        return Math.toDegrees(Math.acos(Math.clamp(ray.dot(direction(swing, pitch)), -1.0, 1.0)));
    }

    private static double[] xyz(Vec3 point) {
        return new double[]{point.x, point.y, point.z};
    }
}
