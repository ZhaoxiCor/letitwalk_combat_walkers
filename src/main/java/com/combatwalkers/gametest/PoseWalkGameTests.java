package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.WalkerPoseAccess;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import dev.letitwalk.content.SimpleFacingBlock;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.demo.DemoWalkers;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Builds two fresh walkers side by side and drives them with the same input:
 * one keeps stock torso height stabilization (on), the other has it turned off.
 * At displayed gear 5 off mode should keep the same travel speed while taking longer,
 * steadier strides at a lower cadence, with a wider arm swing on armed walkers.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PoseWalkGameTests {
    private static final int WALK_KEYS = 1025; // forward + displayed gear 5
    private static final int DRIVE_TICKS = 70;

    private PoseWalkGameTests() {
    }

    @GameTest(template = "walker_arena", timeoutTicks = 600)
    public static void bipedTorsoHeightStabilizationToggle(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos onPad = flatPad(level, 55);
        BlockPos offPad = flatPad(level, 56);
        String onBuild = DemoWalkers.build(level, onPad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_BIPED, onPad.getY() + 1).getString();
        String offBuild = DemoWalkers.build(level, offPad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_BIPED, offPad.getY() + 1).getString();
        WalkerRun on = new WalkerRun(onPad);
        WalkerRun off = new WalkerRun(offPad);
        int[] driveTick = new int[1];

        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            on.bind(level, h);
            off.bind(level, h);
            if (on.core == null || off.core == null) {
                return;
            }
            WalkerPoseAccess.applyTorsoHeightStabilization(off.core, false);
            startMotor(level, on.core);
            startMotor(level, off.core);
            on.begin(level);
            off.begin(level);
        }).thenExecuteFor(DRIVE_TICKS, () -> {
            driveTick[0]++;
            on.drive(level, WALK_KEYS, driveTick[0]);
            off.drive(level, WALK_KEYS, driveTick[0]);
        }).thenIdle(20).thenExecute(() -> {
            forceChunks(level, onPad, false);
            forceChunks(level, offPad, false);
            if (on.core == null || off.core == null || on.walker == null || off.walker == null) {
                h.fail("biped walker missing: on=" + onBuild + " off=" + offBuild);
                return;
            }
            on.end(level);
            off.end(level);
            double onMoved = on.horizontalMoved();
            double offMoved = off.horizontalMoved();
            double onBob = on.heightRange();
            double offBob = off.heightRange();
            double onStride = on.movedPerStep();
            double offStride = off.movedPerStep();
            double onLean = on.avgLean();
            double offLean = off.avgLean();
            h.getLevel().getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal(String.format(Locale.ROOT,
                            "[pose-walk] on: moved=%.2f bob=%.2f min=%.2f max=%.2f lagAvg=%.2f speedAvg=%.2f steps=%d stride=%.2f leanAvg=%+.1f leanMax=%+.1f lost=%d blocked=%d; off: moved=%.2f bob=%.2f min=%.2f max=%.2f lagAvg=%.2f speedAvg=%.2f steps=%d stride=%.2f leanAvg=%+.1f leanMax=%+.1f lost=%d blocked=%d",
                            onMoved, onBob, on.minHeight, on.maxHeight, on.avgLag(), on.avgSpeed(),
                            on.steps(), on.movedPerStep(), on.avgLean() * 57.2958, on.maxLean * 57.2958, on.lost(), on.blocked(),
                            offMoved, offBob, off.minHeight, off.maxHeight, off.avgLag(), off.avgSpeed(),
                            off.steps(), off.movedPerStep(), off.avgLean() * 57.2958, off.maxLean * 57.2958, off.lost(), off.blocked())), false);
            if (onMoved < 4.0 || offMoved < 4.0) {
                h.fail("biped walking failed: on moved " + onMoved + ", off moved " + offMoved);
                return;
            }
            if (!on.healthy || !off.healthy) {
                h.fail("biped fell/tipped: on=" + on.healthy + " off=" + off.healthy);
                return;
            }
            if (!WalkerPoseAccess.torsoHeightStabilized(on.core)
                    || WalkerPoseAccess.torsoHeightStabilized(off.core)) {
                h.fail("walker pose flags not applied as expected");
                return;
            }
            if (offBob <= onBob) {
                h.fail("torso did not move vertically more with stabilization off: on=" + onBob + " off=" + offBob);
                return;
            }
            if (offMoved + 0.5 < onMoved) {
                h.fail("stabilization off walked slower than stock: on=" + onMoved + " off=" + offMoved);
                return;
            }
            double movedRatio = offMoved / Math.max(0.001, onMoved);
            if (movedRatio < 0.98 || movedRatio > 1.05) {
                h.fail("gear 5 travel speed changed too much: on=" + onMoved + " off=" + offMoved);
                return;
            }
            if (off.steps() >= on.steps()) {
                h.fail("biped cadence did not drop with stabilization off: on=" + on.steps()
                        + " off=" + off.steps());
                return;
            }
            if (off.steps() > on.steps() / 2) {
                h.fail("gear 5 cadence was not reduced enough: on=" + on.steps()
                        + " off=" + off.steps());
                return;
            }
            if (offStride < onStride * 1.5) {
                h.fail("biped stride did not grow enough with stabilization off: on=" + onStride
                        + " off=" + offStride);
                return;
            }
            if (offLean < 0.08 || offLean < onLean + 0.05) {
                h.fail("high-speed forward torso lean missing with stabilization off: on=" + onLean
                        + " off=" + offLean);
                return;
            }
            h.succeed();
        });
    }

    @GameTest(template = "walker_arena", timeoutTicks = 600)
    public static void giantGear5ArmSwingBoost(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos onPad = giantPad(level, 59);
        BlockPos offPad = giantPad(level, 60);
        String onBuild = DemoWalkers.build(level, onPad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, onPad.getY() + 1).getString();
        String offBuild = DemoWalkers.build(level, offPad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, offPad.getY() + 1).getString();
        WalkerRun on = new WalkerRun(onPad);
        WalkerRun off = new WalkerRun(offPad);
        int[] driveTick = new int[1];

        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            on.bind(level, h);
            off.bind(level, h);
            if (on.core == null || off.core == null) {
                return;
            }
            WalkerPoseAccess.applyTorsoHeightStabilization(off.core, false);
            startMotor(level, on.core);
            startMotor(level, off.core);
            on.begin(level);
            off.begin(level);
        }).thenExecuteFor(70, () -> {
            driveTick[0]++;
            on.drive(level, 1025, driveTick[0]); // displayed gear 5
            off.drive(level, 1025, driveTick[0]);
        }).thenIdle(15).thenExecute(() -> {
            forceChunks(level, onPad, false);
            forceChunks(level, offPad, false);
            if (on.core == null || off.core == null || on.walker == null || off.walker == null) {
                h.fail("giant walker missing: on=" + onBuild + " off=" + offBuild);
                return;
            }
            on.end(level);
            off.end(level);
            h.getLevel().getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal(String.format(Locale.ROOT,
                            "[pose-arm] on: moved=%.2f armAvg=%.1f armMax=%.1f elbowMax=%.1f velMax=%.1f corr=%+.2f same=%+.2f healthy=%s; off: moved=%.2f armAvg=%.1f armMax=%.1f elbowMax=%.1f velMax=%.1f corr=%+.2f same=%+.2f healthy=%s",
                            on.horizontalMoved(), on.avgArmSwing() * 57.2958, on.maxArmSwing * 57.2958,
                            on.maxElbowBend * 57.2958, on.maxArmVel, on.armLegCorr(), on.armSameCorr(), on.healthy,
                            off.horizontalMoved(), off.avgArmSwing() * 57.2958,
                            off.maxArmSwing * 57.2958, off.maxElbowBend * 57.2958, off.maxArmVel,
                            off.armLegCorr(), off.armSameCorr(), off.healthy)), false);
            if (!on.healthy || !off.healthy) {
                h.fail("giant fell/tipped: on=" + on.healthy + " off=" + off.healthy);
                return;
            }
            if (on.armSamples == 0 || off.armSamples == 0) {
                h.fail("giant arms missing: on=" + on.armSamples + " off=" + off.armSamples);
                return;
            }
            double giantMovedRatio = off.horizontalMoved() / Math.max(0.001, on.horizontalMoved());
            if (giantMovedRatio < 0.97 || giantMovedRatio > 1.05) {
                h.fail("gear 5 giant travel speed changed too much: on=" + on.horizontalMoved()
                        + " off=" + off.horizontalMoved());
                return;
            }
            if (off.maxArmSwing < on.maxArmSwing * 1.25) {
                h.fail("gear 5 arm swing did not increase enough with stabilization off: on="
                        + on.maxArmSwing + " off=" + off.maxArmSwing);
                return;
            }
            if (off.maxArmSwing > on.maxArmSwing * 1.75) {
                h.fail("gear 5 arm swing amplitude is excessive: on=" + on.maxArmSwing
                        + " off=" + off.maxArmSwing);
                return;
            }
            if (off.maxArmVel > on.maxArmVel * 1.3) {
                h.fail("gear 5 arm motion is too fast/harsh: onVel=" + on.maxArmVel
                        + " offVel=" + off.maxArmVel);
                return;
            }
            if (off.maxElbowBend > on.maxElbowBend * 0.85) {
                h.fail("gear 5 forearm lift was not reduced: onElbow=" + on.maxElbowBend
                        + " offElbow=" + off.maxElbowBend);
                return;
            }
            if (off.armSameCorr() > -0.7 || off.armSameCorr() > on.armSameCorr() - 0.1) {
                h.fail("high-gear arm swing lost opposite-leg phase lock: on=" + on.armSameCorr()
                        + " off=" + off.armSameCorr());
                return;
            }
            h.succeed();
        });
    }

    @GameTest(template = "walker_arena", timeoutTicks = 600)
    public static void giantGear3TurnArmSwayDamp(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos onPad = giantPad(level, 61);
        BlockPos offPad = giantPad(level, 62);
        String onBuild = DemoWalkers.build(level, onPad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, onPad.getY() + 1).getString();
        String offBuild = DemoWalkers.build(level, offPad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, offPad.getY() + 1).getString();
        WalkerRun on = new WalkerRun(onPad);
        WalkerRun off = new WalkerRun(offPad);
        int[] driveTick = new int[1];

        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            on.bind(level, h);
            off.bind(level, h);
            if (on.core == null || off.core == null) {
                return;
            }
            WalkerPoseAccess.applyTorsoHeightStabilization(off.core, false);
            startMotor(level, on.core);
            startMotor(level, off.core);
            on.begin(level);
            off.begin(level);
        }).thenExecuteFor(60, () -> {
            driveTick[0]++;
            on.drive(level, 517, driveTick[0]); // displayed gear 3 + forward + left
            off.drive(level, 517, driveTick[0]);
        }).thenIdle(15).thenExecute(() -> {
            forceChunks(level, onPad, false);
            forceChunks(level, offPad, false);
            if (on.core == null || off.core == null || on.walker == null || off.walker == null) {
                h.fail("turning giant missing: on=" + onBuild + " off=" + offBuild);
                return;
            }
            on.end(level);
            off.end(level);
            h.getLevel().getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal(String.format(Locale.ROOT,
                            "[pose-turn-sway] on: moved=%.2f yawMax=%.1f rollMax=%.1f steps=%d armMax=%.1f elbowMax=%.1f rev=%d healthy=%s; off: moved=%.2f yawMax=%.1f rollMax=%.1f steps=%d armMax=%.1f elbowMax=%.1f rev=%d healthy=%s",
                            on.horizontalMoved(), on.maxMotionYaw * 57.2958, on.maxMotionRoll * 57.2958,
                            on.steps(), on.maxArmSwing * 57.2958, on.maxElbowBend * 57.2958,
                            on.armReversals, on.healthy, off.horizontalMoved(), off.maxMotionYaw * 57.2958,
                            off.maxMotionRoll * 57.2958, off.steps(), off.maxArmSwing * 57.2958,
                            off.maxElbowBend * 57.2958, off.armReversals, off.healthy)), false);
            if (!on.healthy || !off.healthy) {
                h.fail("turning giant fell/tipped: on=" + on.healthy + " off=" + off.healthy);
                return;
            }
            if (on.horizontalMoved() < 4.0 || off.horizontalMoved() < 4.0) {
                h.fail("turning giant did not walk: on=" + on.horizontalMoved()
                        + " off=" + off.horizontalMoved());
                return;
            }
            if (off.maxMotionYaw > on.maxMotionYaw * 0.9) {
                h.fail("turn arm sway yaw not reduced: on=" + on.maxMotionYaw + " off=" + off.maxMotionYaw);
                return;
            }
            if (off.maxMotionRoll > on.maxMotionRoll * 0.9) {
                h.fail("turn arm sway roll not reduced: on=" + on.maxMotionRoll + " off=" + off.maxMotionRoll);
                return;
            }
            if (off.armReversals >= off.steps() * 2) {
                h.fail("turning arm cadence stayed locked to stepping: steps=" + off.steps()
                        + " armReversals=" + off.armReversals);
                return;
            }
            if (off.maxElbowBend > on.maxElbowBend * 0.9) {
                h.fail("gear 3 forearm lift was not reduced while turning: onElbow=" + on.maxElbowBend
                        + " offElbow=" + off.maxElbowBend);
                return;
            }
            h.succeed();
        });
    }

    private static final class WalkerRun {
        private final BlockPos pad;
        @Nullable
        private SubLevel walker;
        @Nullable
        private WalkerCoreBlockEntity core;
        private double startX;
        private double startZ;
        private double endX;
        private double endZ;
        private double minHeight = Double.MAX_VALUE;
        private double maxHeight = -Double.MAX_VALUE;
        private boolean healthy = true;
        private int ticks;
        private int sampleTicks;
        private double lagSum;
        private double speedSum;
        private double leanSum;
        private double maxLean = -Double.MAX_VALUE;
        private double armSwingAbsSum;
        private double maxArmSwing;
        private double maxArmVel;
        private double maxElbowBend;
        private double maxMotionYaw;
        private double maxMotionRoll;
        private double armLegDot;
        private double armSqSum;
        private double legSqSum;
        private double armSameDot;
        private double sameLegSqSum;
        private int armLegSamples;
        private int armSamples;
        private int armReversals;
        private final Map<LegRuntime, double[]> armTrack = new HashMap<>();
        private int stepsAtStart;
        private int lostAtStart;
        private int blockedAtStart;

        private WalkerRun(BlockPos pad) {
            this.pad = pad;
        }

        private void bind(ServerLevel level, GameTestHelper h) {
            SubLevel sub = find(h, pad);
            WalkerCoreBlockEntity found = sub == null ? null : coreAt(level, sub);
            if (sub != null && found != null && !found.legs.isEmpty()) {
                walker = sub;
                core = found;
            }
        }

        private void begin(ServerLevel level) {
            Vec3 pos = position(walker);
            startX = pos.x;
            startZ = pos.z;
            minHeight = Double.MAX_VALUE;
            maxHeight = -Double.MAX_VALUE;
            healthy = true;
            ticks = 0;
            sampleTicks = 0;
            lagSum = 0.0;
            speedSum = 0.0;
            leanSum = 0.0;
            maxLean = -Double.MAX_VALUE;
            armSwingAbsSum = 0.0;
            maxArmSwing = 0.0;
            maxArmVel = 0.0;
            maxElbowBend = 0.0;
            maxMotionYaw = 0.0;
            maxMotionRoll = 0.0;
            armLegDot = 0.0;
            armSqSum = 0.0;
            legSqSum = 0.0;
            armSameDot = 0.0;
            sameLegSqSum = 0.0;
            armLegSamples = 0;
            armSamples = 0;
            armReversals = 0;
            armTrack.clear();
            stepsAtStart = core.stepCount;
            lostAtStart = core.lostFooting;
            blockedAtStart = core.blockedTotal;
        }

        private void drive(ServerLevel level, int keys, int tick) {
            if (walker == null || core == null) {
                return;
            }
            ticks++;
            startMotor(level, core);
            core.receiveInput(keys, level.getGameTime());
            Vec3 pos = position(walker);
            Vector3d up = walker.logicalPose().orientation().transform(new Vector3d(0.0, 1.0, 0.0));
            Direction facing = core.getBlockState().getValue(SimpleFacingBlock.FACING);
            double fwdDot = up.x * facing.getStepX() + up.z * facing.getStepZ();
            if (ticks >= 20) {
                minHeight = Math.min(minHeight, pos.y);
                maxHeight = Math.max(maxHeight, pos.y);
                lagSum += core.gaitLag;
                speedSum += core.targetVelocity.length();
                leanSum += fwdDot;
                maxLean = Math.max(maxLean, fwdDot);
                maxMotionYaw = Math.max(maxMotionYaw, Math.abs(core.motionYaw));
                maxMotionRoll = Math.max(maxMotionRoll, Math.abs(core.motionRoll));
                sampleTicks++;
                for (LegRuntime leg : core.legs) {
                    if (!leg.arm) {
                        continue;
                    }
                    double swing = Math.abs(leg.armSwing);
                    armSwingAbsSum += swing;
                    maxArmSwing = Math.max(maxArmSwing, swing);
                    maxArmVel = Math.max(maxArmVel, Math.abs(leg.armSwingVel));
                    maxElbowBend = Math.max(maxElbowBend, Math.abs(leg.elbowBend));
                    armSamples++;
                    double[] track = armTrack.computeIfAbsent(leg, k -> new double[2]);
                    double armForwardRaw = leg.armSwing * leg.armForwardSign;
                    if (track[0] != 0.0) {
                        double slope = armForwardRaw - track[0];
                        if (Math.abs(slope) > 1.0E-4) {
                            double sign = Math.signum(slope);
                            if (track[1] != 0.0 && sign != track[1]) {
                                armReversals++;
                            }
                            track[1] = sign;
                        }
                    }
                    track[0] = armForwardRaw == 0.0 ? 1.0E-9 : armForwardRaw;
                    LegRuntime opposite = null;
                    LegRuntime sameSideLeg = null;
                    for (LegRuntime other : core.walking()) {
                        if (other.side == -leg.side) {
                            opposite = other;
                        }
                        if (other.side == leg.side) {
                            sameSideLeg = other;
                        }
                    }
                    if (opposite != null && leg.armForwardSign != 0.0) {
                        long now = level.getGameTime();
                        Vec3 fwdWorld = walker.logicalPose().transformNormal(
                                Vec3.atLowerCornerOf(facing.getNormal()));
                        Vec3 flatFwd = new Vec3(fwdWorld.x, 0.0, fwdWorld.z);
                        flatFwd = flatFwd.lengthSqr() > 1.0E-6 ? flatFwd.normalize() : Vec3.ZERO;
                        Vec3 neutral = walker.logicalPose().transformPosition(opposite.neutralLocal(core.getBlockPos()));
                        Vec3 foot = opposite.footWorld(now);
                        double along = (foot.x - neutral.x) * flatFwd.x
                                + (foot.z - neutral.z) * flatFwd.z;
                        double armForward = leg.armSwing * leg.armForwardSign;
                        armLegDot += armForward * along;
                        armSqSum += armForward * armForward;
                        legSqSum += along * along;
                        if (sameSideLeg != null) {
                            Vec3 sameNeutral = walker.logicalPose().transformPosition(
                                    sameSideLeg.neutralLocal(core.getBlockPos()));
                            Vec3 sameFoot = sameSideLeg.footWorld(now);
                            double sameAlong = (sameFoot.x - sameNeutral.x) * flatFwd.x
                                    + (sameFoot.z - sameNeutral.z) * flatFwd.z;
                            armSameDot += armForward * sameAlong;
                            sameLegSqSum += sameAlong * sameAlong;
                        }
                        armLegSamples++;
                    }
                }
            }
            if (pos.y < pad.getY() + 1.5) {
                healthy = false;
            }
            if (up.y < 0.75) {
                healthy = false;
            }
        }

        private void end(ServerLevel level) {
            if (walker == null) {
                return;
            }
            Vec3 pos = position(walker);
            endX = pos.x;
            endZ = pos.z;
        }

        private double horizontalMoved() {
            return Math.hypot(endX - startX, endZ - startZ);
        }

        private double heightRange() {
            return maxHeight > minHeight ? maxHeight - minHeight : 0.0;
        }

        private double avgLag() {
            return sampleTicks > 0 ? lagSum / sampleTicks : 0.0;
        }

        private double avgSpeed() {
            return sampleTicks > 0 ? speedSum / sampleTicks : 0.0;
        }

        private double avgLean() {
            return sampleTicks > 0 ? leanSum / sampleTicks : 0.0;
        }

        private double movedPerStep() {
            return steps() > 0 ? horizontalMoved() / steps() : 0.0;
        }

        private double avgArmSwing() {
            return armSamples > 0 ? armSwingAbsSum / armSamples : 0.0;
        }

        private double armLegCorr() {
            double denom = Math.sqrt(armSqSum * legSqSum);
            return denom > 1.0E-9 ? armLegDot / denom : 0.0;
        }

        private double armSameCorr() {
            double denom = Math.sqrt(armSqSum * sameLegSqSum);
            return denom > 1.0E-9 ? armSameDot / denom : 0.0;
        }

        private int steps() {
            return core == null ? 0 : core.stepCount - stepsAtStart;
        }

        private int lost() {
            return core == null ? 0 : core.lostFooting - lostAtStart;
        }

        private int blocked() {
            return core == null ? 0 : core.blockedTotal - blockedAtStart;
        }
    }

    private static BlockPos flatPad(ServerLevel level, int slot) {
        BlockPos pad = new BlockPos(slot * 96, 100, 0);
        forceChunks(level, pad, true);
        for (int x = -24; x < 24; x++) {
            for (int z = -24; z < 120; z++) {
                level.setBlock(pad.offset(x, 0, z), Blocks.STONE.defaultBlockState(), 3);
                for (int y = 1; y < 24; y++) {
                    level.setBlock(pad.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        return pad;
    }

    private static BlockPos giantPad(ServerLevel level, int slot) {
        BlockPos pad = new BlockPos(slot * 96, 100, 0);
        forceChunks(level, pad, true);
        for (int x = -20; x < 20; x++) {
            for (int z = -20; z < 160; z++) {
                level.setBlock(pad.offset(x, 0, z), Blocks.STONE.defaultBlockState(), 3);
                for (int y = 1; y < 42; y++) {
                    level.setBlock(pad.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        return pad;
    }

    private static void forceChunks(ServerLevel level, BlockPos pad, boolean force) {
        for (int cx = pad.getX() - 40 >> 4; cx <= pad.getX() + 40 >> 4; cx++) {
            for (int cz = pad.getZ() - 40 >> 4; cz <= pad.getZ() + 130 >> 4; cz++) {
                level.setChunkForced(cx, cz, force);
            }
        }
    }

    @Nullable
    private static SubLevel find(GameTestHelper h, BlockPos pad) {
        BoundingBox3d box = new BoundingBox3d(pad.getX() - 30, pad.getY() - 4, pad.getZ() - 30,
                pad.getX() + 30, pad.getY() + 40, pad.getZ() + 140);
        for (SubLevel sub : Sable.HELPER.getAllIntersecting(h.getLevel(), box)) {
            if (WalkerTracker.coreOf(sub) != null) {
                return sub;
            }
        }
        return null;
    }

    @Nullable
    private static WalkerCoreBlockEntity coreAt(ServerLevel level, SubLevel sub) {
        BlockPos pos = WalkerTracker.coreOf(sub);
        return pos != null ? WalkerCoreBlockEntity.at(level, pos) : null;
    }

    private static void startMotor(ServerLevel level, WalkerCoreBlockEntity core) {
        BlockEntity be = level.getBlockEntity(core.getBlockPos()
                .relative(core.getBlockState().getValue(SimpleFacingBlock.FACING)));
        if (be instanceof CreativeMotorBlockEntity motor
                && motor.getSpeed() == 0.0F
                && motor.generatedSpeed.getValue() != 0) {
            motor.updateGeneratedRotation();
        }
    }

    private static Vec3 position(SubLevel sub) {
        Vector3d p = sub.logicalPose().position();
        return new Vec3(p.x(), p.y(), p.z());
    }
}
