package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.StructuralGait;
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
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Regression coverage for the structural gait bounds and the sustained gait
 * they are meant to enable. Kept separate from PoseWalkGameTests, whose other
 * cases also cover tuning knobs, turning, aiming and firing.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class StructuralGaitGameTests {
    private static final int GEAR4_FORWARD = 769;

    private StructuralGaitGameTests() {
    }

    /**
     * The bound must come from each leg's own kinematic chain and active joint
     * limits. These four built legs deliberately have different lengths and
     * topologies, so a fixed multiplier cannot satisfy the same envelope test.
     */
    @GameTest(template = "walker_arena", timeoutTicks = 500)
    public static void structuralEnvelopeFollowsJointChain(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        record Case(DemoWalkers.Type type, int joints, int hinges, int swivels) {
        }
        Case[] cases = {
                new Case(DemoWalkers.Type.BUILT_BIPED, 2, 2, 0),
                new Case(DemoWalkers.Type.BUILT_GIANT, 2, 2, 0),
                new Case(DemoWalkers.Type.BUILT_GIANT_WIDE, 2, 2, 0),
                new Case(DemoWalkers.Type.BUILT_GIANT_SWIVEL, 3, 2, 1)
        };
        BlockPos[] pads = new BlockPos[cases.length];
        for (int i = 0; i < cases.length; i++) {
            BlockPos pad = new BlockPos((260 + i) * 96, 100, 0);
            pads[i] = pad;
            for (int x = -24; x < 24; x++) {
                for (int z = -24; z < 64; z++) {
                    level.setBlock(pad.offset(x, 0, z), Blocks.STONE.defaultBlockState(), 3);
                    for (int y = 1; y < 46; y++) {
                        level.setBlock(pad.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
            for (int cx = pad.getX() - 40 >> 4; cx <= pad.getX() + 40 >> 4; cx++) {
                for (int cz = pad.getZ() - 40 >> 4; cz <= pad.getZ() + 90 >> 4; cz++) {
                    level.setChunkForced(cx, cz, true);
                }
            }
            DemoWalkers.build(level, pad.above(), Direction.SOUTH, cases[i].type(), pad.getY() + 1);
        }
        h.startSequence().thenExecuteFor(100, () -> {
        }).thenExecute(() -> {
            for (int i = 0; i < cases.length; i++) {
                Case test = cases[i];
                WalkerCoreBlockEntity core = findCore(level, pads[i], 60);
                if (core == null) {
                    h.fail("structural walker missing: " + test.type());
                    return;
                }
                List<LegRuntime> walking = core.walking();
                for (LegRuntime leg : walking) {
                    StructuralGait.Envelope env = StructuralGait.measure(core, leg);
                    if (!env.valid()) {
                        h.fail(test.type() + " leg " + leg.side + " has no structural envelope: " + env.reason());
                        return;
                    }
                    if (env.joints() != test.joints() || env.hinges() != test.hinges()
                            || env.swivels() != test.swivels()) {
                        h.fail(test.type() + " joint topology mismatch: joints=" + env.joints()
                                + " hinges=" + env.hinges() + " swivels=" + env.swivels());
                        return;
                    }
                    double radialCapacity = Math.sqrt(Math.max(0.0,
                            env.extensionLimit() * env.extensionLimit()
                                    - env.neutralRadial() * env.neutralRadial()));
                    // All four demo families are radially limited at this reserve. A
                    // constrained chain would return a smaller value from the solver;
                    // it must never return a value larger than the radial capacity.
                    if (env.forward() <= 0.0 || env.rear() <= 0.0
                            || env.forward() > radialCapacity + 0.04
                            || env.rear() > radialCapacity + 0.04
                            || Math.abs(env.forward() - radialCapacity) > 0.08
                            || Math.abs(env.rear() - radialCapacity) > 0.08) {
                        h.fail(test.type() + " reach does not match its structural envelope: forward="
                                + env.forward() + " rear=" + env.rear() + " capacity=" + radialCapacity);
                        return;
                    }
                    if (env.forward() > 0.92 * env.chainLength()) {
                        h.fail(test.type() + " exceeded the extension reserve: " + env.forward());
                        return;
                    }
                }
                h.getLevel().getServer().getPlayerList().broadcastSystemMessage(Component.literal(String.format(
                        Locale.ROOT, "[structure] %s: joints=%d hinges=%d swivels=%d chain=%.3f hop=%.3f limit=%.3f forward=%.3f rear=%.3f",
                        test.type(), walking.get(0).built.chain.size(), test.hinges(), test.swivels(),
                        walking.get(0).built.chain.reach(), walking.get(0).gait().standHeight() * 0.88,
                        walking.get(0).built.chain.reach() * 0.92,
                        StructuralGait.measure(core, walking.get(0)).forward(),
                        StructuralGait.measure(core, walking.get(0)).rear())), false);
            }
            h.succeed();
        });
    }

    /**
     * Sustained straight-line gear-4 gait: after the first step, swing onsets
     * must alternate sides and their periods must stay approximately equal.
     * This is the cadence property that per-tick distance thresholds missed.
     */
    @GameTest(template = "walker_arena", timeoutTicks = 700)
    public static void bipedGear4SteadyAlternatingCadence(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = new BlockPos(270 * 96, 100, 0);
        for (int x = -24; x < 24; x++) {
            for (int z = -24; z < 220; z++) {
                level.setBlock(pad.offset(x, 0, z), Blocks.STONE.defaultBlockState(), 3);
                for (int y = 1; y < 46; y++) {
                    level.setBlock(pad.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        for (int cx = pad.getX() - 40 >> 4; cx <= pad.getX() + 40 >> 4; cx++) {
            for (int cz = pad.getZ() - 40 >> 4; cz <= pad.getZ() + 250 >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
            }
        }
        DemoWalkers.build(level, pad.above(), Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, pad.getY() + 1);
        List<Integer> onsetTicks = new ArrayList<>();
        List<Integer> onsetSides = new ArrayList<>();
        boolean[] previousSwing = {false, false};
        int[] tick = {0};
        boolean[] healthy = {true};
        Vec3[] start = {null};
        Vec3[] end = {null};
        WalkerCoreBlockEntity[] coreRef = {null};
        SubLevel[] subRef = {null};
        int[] lostStart = {0};

        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            SubLevel sub = findSub(level, pad, 240);
            if (sub == null) {
                return;
            }
            BlockPos cp = WalkerTracker.coreOf(sub);
            coreRef[0] = cp == null ? null : WalkerCoreBlockEntity.at(level, cp);
            subRef[0] = sub;
            if (coreRef[0] == null) {
                return;
            }
            WalkerPoseAccess.applyTorsoHeightStabilization(coreRef[0], false);
            startMotor(level, coreRef[0]);
            Vector3d at = sub.logicalPose().position();
            start[0] = new Vec3(at.x(), at.y(), at.z());
            lostStart[0] = coreRef[0].lostFooting;
        }).thenExecuteFor(180, () -> {
            WalkerCoreBlockEntity core = coreRef[0];
            SubLevel sub = subRef[0];
            if (core == null || sub == null) {
                return;
            }
            tick[0]++;
            long now = level.getGameTime();
            List<LegRuntime> walking = core.walking();
            if (walking.size() == 2) {
                for (int i = 0; i < 2; i++) {
                    boolean swing = walking.get(i).state == LegRuntime.State.SWING;
                    if (swing && !previousSwing[i]) {
                        onsetTicks.add(tick[0]);
                        onsetSides.add(walking.get(i).side);
                    }
                    previousSwing[i] = swing;
                }
            }
            Vector3d up = sub.logicalPose().orientation().transform(new Vector3d(0.0, 1.0, 0.0));
            if (up.y < 0.75) {
                healthy[0] = false;
            }
            core.receiveInput(GEAR4_FORWARD, now);
            startMotor(level, core);
        }).thenExecute(() -> {
            WalkerCoreBlockEntity core = coreRef[0];
            SubLevel sub = subRef[0];
            if (core == null || sub == null || start[0] == null) {
                h.fail("sustained structural gait walker missing");
                return;
            }
            Vector3d p = sub.logicalPose().position();
            end[0] = new Vec3(p.x(), p.y(), p.z());
            double moved = Math.hypot(end[0].x - start[0].x, end[0].z - start[0].z);
            int sameSide = 0;
            for (int i = 1; i < onsetSides.size(); i++) {
                if (onsetSides.get(i).equals(onsetSides.get(i - 1))) {
                    sameSide++;
                }
            }
            List<Integer> gaps = new ArrayList<>();
            for (int i = 1; i < onsetTicks.size(); i++) {
                gaps.add(onsetTicks.get(i) - onsetTicks.get(i - 1));
            }
            // The first interval includes launch acceleration. Judge the steady
            // portion only, after at least three swing starts have occurred.
            List<Integer> steady = gaps.size() > 1 ? gaps.subList(1, gaps.size()) : gaps;
            double mean = steady.stream().mapToInt(Integer::intValue).average().orElse(0.0);
            int min = steady.stream().mapToInt(Integer::intValue).min().orElse(0);
            int max = steady.stream().mapToInt(Integer::intValue).max().orElse(0);
            int lost = core.lostFooting - lostStart[0];
            h.getLevel().getServer().getPlayerList().broadcastSystemMessage(Component.literal(String.format(
                    Locale.ROOT, "[structure-walk] gear4 giant: moved=%.2f starts=%d sides=%s ticks=%s gaps=%s mean=%.2f min=%d max=%d sameSide=%d lost=%d healthy=%s",
                    moved, onsetTicks.size(), onsetSides, onsetTicks, gaps, mean, min, max, sameSide, lost, healthy[0])), false);
            if (!healthy[0]) {
                h.fail("structure-bounded gear 4 walker tipped");
                return;
            }
            if (moved < 40.0 || onsetTicks.size() < 8) {
                h.fail("structure-bounded gear 4 walker did not sustain gait: moved=" + moved
                        + " starts=" + onsetTicks.size());
                return;
            }
            if (sameSide != 0) {
                h.fail("consecutive swings occurred on the same side: " + sameSide + " sides=" + onsetSides);
                return;
            }
            if (steady.size() < 5 || mean <= 0.0 || min < mean * 0.70 || max > mean * 1.35) {
                h.fail("steady swing intervals were not approximately equal: gaps=" + gaps
                        + " mean=" + mean);
                return;
            }
            if (lost > 1) {
                h.fail("structure-bounded gear 4 gait lost too many footholds: " + lost);
                return;
            }
            h.succeed();
        });
    }

    private static SubLevel findSub(ServerLevel level, BlockPos pad, int farZ) {
        BoundingBox3d box = new BoundingBox3d(pad.getX() - 30, pad.getY() - 4, pad.getZ() - 30,
                pad.getX() + 30, pad.getY() + 55, pad.getZ() + farZ);
        for (SubLevel sub : Sable.HELPER.getAllIntersecting(level, box)) {
            if (WalkerTracker.coreOf(sub) != null) {
                return sub;
            }
        }
        return null;
    }

    private static WalkerCoreBlockEntity findCore(ServerLevel level, BlockPos pad, int farZ) {
        SubLevel sub = findSub(level, pad, farZ);
        BlockPos cp = sub == null ? null : WalkerTracker.coreOf(sub);
        return cp == null ? null : WalkerCoreBlockEntity.at(level, cp);
    }

    private static void startMotor(ServerLevel level, WalkerCoreBlockEntity core) {
        BlockEntity be = level.getBlockEntity(core.getBlockPos()
                .relative(core.getBlockState().getValue(SimpleFacingBlock.FACING)));
        if (be instanceof CreativeMotorBlockEntity motor
                && motor.getSpeed() == 0.0F && motor.generatedSpeed.getValue() != 0) {
            motor.updateGeneratedRotation();
        }
    }
}
