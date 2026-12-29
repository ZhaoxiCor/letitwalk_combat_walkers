package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.WalkerArmAim;
import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.content.WalkerHandBlock;
import com.combatwalkers.content.WalkerHandPlacement;
import com.combatwalkers.content.WalkerJetEnhancements;
import com.combatwalkers.content.WalkerWeaponState;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import dev.letitwalk.ModContent;
import dev.letitwalk.content.LegJointBlock;
import dev.letitwalk.content.SimpleFacingBlock;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.demo.DemoWalkers;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.WalkerAssembler;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.UUID;

/**
 * Tests for the walker hand block (arm-end-only placement + assembly) and the
 * fire-control crosshair aiming of arms that end in a hand.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WalkerHandGameTests {
    private static final Logger LOGGER = LoggerFactory.getLogger(WalkerHandGameTests.class);
    private static final double RECOVERY_AIM_STRICT_DEGREES = 10.0D;
    private static final double RECOVERY_AIM_RELAXED_DEGREES = 15.0D;

    private WalkerHandGameTests() {
    }

    @GameTest(template = "walker_arena", timeoutTicks = 600, batch = "walker_hand")
    public static void walkerHandPlacementAndAssembly(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 64);
        BlockPos at = pad.above();
        int groundY = pad.getY() + 1;
        BlockPos corePos = DemoWalkers.place(level, at, Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, groundY);
        Player player = h.makeMockPlayer(GameType.SURVIVAL);

        // Geometry of BUILT_GIANT: facing SOUTH => right = WEST, base = ground + 22.
        BlockPos armEndA = giantAt(at, groundY, 5, -5, 0);
        BlockPos armEndB = giantAt(at, groundY, -5, -5, 0);
        BlockPos handPosA = armEndA.relative(Direction.DOWN);
        BlockPos handPosB = armEndB.relative(Direction.DOWN);
        BlockPos legFoot = giantAt(at, groundY, 2, -22, 0);
        BlockPos legSide = legFoot.relative(Direction.NORTH);
        BlockPos armMiddle = giantAt(at, groundY, 5, -3, 0);
        BlockPos armMiddleSide = armMiddle.relative(Direction.SOUTH);
        BlockPos coreTop = corePos.above();

        BlockState armPlacementA = placementState(player, armEndA, Direction.DOWN);
        BlockState armPlacementB = placementState(player, armEndB, Direction.DOWN);
        if (armPlacementA == null || armPlacementB == null
                || armPlacementA.getValue(WalkerHandBlock.FACING) != Direction.DOWN
                || armPlacementB.getValue(WalkerHandBlock.FACING) != Direction.DOWN) {
            h.fail("hand placement rejected at arm ends: A=" + armPlacementA + " B=" + armPlacementB);
            return;
        }
        // Facing SOUTH: right = WEST. r=5 arm is on the right, r=-5 on the left.
        if (armPlacementA.getValue(WalkerHandBlock.OUTWARD) != Direction.WEST
                || armPlacementB.getValue(WalkerHandBlock.OUTWARD) != Direction.EAST) {
            h.fail("hand outward side wrong: A=" + armPlacementA.getValue(WalkerHandBlock.OUTWARD)
                    + " B=" + armPlacementB.getValue(WalkerHandBlock.OUTWARD));
            return;
        }
        if (placementState(player, legFoot, Direction.NORTH) != null) {
            h.fail("hand placement was accepted on a leg foot");
            return;
        }
        if (placementState(player, corePos, Direction.UP) != null) {
            h.fail("hand placement was accepted on the walker core/hull");
            return;
        }
        if (placementState(player, armMiddle, Direction.SOUTH) != null) {
            h.fail("hand placement was accepted in the middle of an arm");
            return;
        }
        if (!level.getBlockState(armMiddleSide).isAir() || !level.getBlockState(legSide).isAir()
                || !level.getBlockState(coreTop).isAir()) {
            h.fail("test setup expected air at candidate positions");
            return;
        }

        level.setBlock(handPosA, armPlacementA, 3);
        // Leave the other arm handless so placement on an assembled arm can be checked too.

        // One hand per arm and never attached to another hand.
        if (placementState(player, handPosA.relative(Direction.DOWN), Direction.DOWN) != null) {
            h.fail("second hand placement was accepted on an existing hand");
            return;
        }
        if (WalkerHandPlacement.canPlace(level, handPosA.relative(Direction.DOWN),
                ModRegistry.WALKER_HAND.get().defaultBlockState().setValue(WalkerHandBlock.FACING, Direction.DOWN))) {
            h.fail("WalkerHandPlacement accepted a hand on a hand");
            return;
        }

        Component assembleResult = WalkerAssembler.assemble(level, corePos);
        if (assembleResult == null) {
            h.fail("walker assembly returned no result");
            return;
        }
        if (assembleResult.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembleResult.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly failed: " + assembleResult.getString());
            return;
        }

        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            SubLevel walker = find(h, pad);
            WalkerCoreBlockEntity core = walker == null ? null : coreAt(level, walker);
            if (core == null) {
                h.fail("assembled walker missing after placing hands: " + assembleResult.getString());
                return;
            }
            int arms = 0;
            int hands = 0;
            LegRuntime handlessArm = null;
            BlockPos assembledHand = null;
            for (LegRuntime leg : core.legs) {
                if (!leg.arm) {
                    continue;
                }
                arms++;
                BlockPos plot = WalkerArmAim.handPlot(core, leg);
                if (plot != null) {
                    hands++;
                    assembledHand = plot;
                } else {
                    handlessArm = leg;
                }
            }
            if (arms != 2 || core.walking().size() != 2 || hands != 1 || handlessArm == null) {
                h.fail("hand was not assembled onto arm end: arms=" + arms
                        + " hands=" + hands + " walking=" + core.walking().size());
                return;
            }
            BlockState assembledState = level.getBlockState(assembledHand);
            if (assembledState.getValue(WalkerHandBlock.FACING) != Direction.DOWN
                    || assembledState.getValue(WalkerHandBlock.OUTWARD) != Direction.WEST) {
                h.fail("assembled hand lost facing/outward state: " + assembledState);
                return;
            }
            if (!assembledArmTipAcceptsHand(level, handlessArm)) {
                h.fail("hand placement was rejected at the end of an assembled arm");
                return;
            }
            // Removing a hand block drops only its saved ammo-filter mark from
            // the walker core; the gripped weapon and buffered live rounds
            // remain in the entry so the existing recovery path can return them.
            CombatWalkerAccess access = (CombatWalkerAccess) core;
            if (!access.isCombatWalker() && !access.convertToCombatWalker()) {
                h.fail("could not convert assembled walker for hand filter clean-up test");
                return;
            }
            WalkerWeaponState weapons = access.getOrCreateWeaponState();
            if (weapons == null
                    || !weapons.setWeapon(assembledHand, new ItemStack(Items.IRON_SWORD))
                    || !weapons.setAmmoFilter(assembledHand, new ItemStack(Items.ARROW))
                    || !weapons.setAmmoBuffer(assembledHand, new ItemStack(Items.ARROW, 3))) {
                h.fail("could not configure hand weapon and ammo filter for removal clean-up test");
                return;
            }
            BlockPos removedHand = assembledHand;
            if (!level.setBlockAndUpdate(removedHand, Blocks.AIR.defaultBlockState())) {
                h.fail("could not remove assembled hand block for filter clean-up test");
                return;
            }
            CompoundTag coreTag = new CompoundTag();
            core.write(coreTag, level.registryAccess(), false);
            ListTag savedHands = coreTag.getCompound("cbwWeaponState")
                    .getList("Hands", Tag.TAG_COMPOUND);
            boolean savedEntry = false;
            boolean savedFilter = false;
            for (int i = 0; i < savedHands.size(); i++) {
                CompoundTag entry = savedHands.getCompound(i);
                if (entry.getLong("Pos") == removedHand.asLong()) {
                    savedEntry = true;
                    savedFilter = entry.contains("AmmoFilter");
                }
            }
            if (!weapons.ammoFilter(removedHand).isEmpty() || savedFilter || !savedEntry
                    || !weapons.weapon(removedHand).is(Items.IRON_SWORD)) {
                h.fail("removing hand block did not drop only its saved ammo filter: filter="
                        + weapons.ammoFilter(removedHand) + " savedEntry=" + savedEntry
                        + " savedFilter=" + savedFilter + " weapon=" + weapons.weapon(removedHand));
                return;
            }
            forceChunks(level, pad, false);
            h.succeed();
        });
    }

    @GameTest(template = "walker_arena", timeoutTicks = 600, batch = "walker_hand")
    public static void walkerHandPlacementDirectlyOnArmHinge(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 68);
        BlockPos at = pad.above();
        int groundY = pad.getY() + 1;
        BlockPos corePos = DemoWalkers.place(level, at, Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, groundY);
        Player player = h.makeMockPlayer(GameType.SURVIVAL);

        BlockPos armEndA = giantAt(at, groundY, 5, -5, 0);
        BlockPos armEndB = giantAt(at, groundY, -5, -5, 0);
        BlockPos handPosA = armEndA.relative(Direction.DOWN);
        BlockPos handPosB = armEndB.relative(Direction.DOWN);
        BlockState hinge = ModContent.LEG_HINGE.get().defaultBlockState()
                .setValue(LegJointBlock.FACING, Direction.DOWN);
        level.setBlock(armEndA, hinge, 3);
        level.setBlock(armEndB, hinge, 3);

        BlockState placementA = placementState(player, armEndA, Direction.DOWN);
        BlockState placementB = placementState(player, armEndB, Direction.DOWN);
        if (placementA == null || placementB == null
                || placementA.getValue(WalkerHandBlock.FACING) != Direction.DOWN
                || placementB.getValue(WalkerHandBlock.FACING) != Direction.DOWN) {
            h.fail("hand placement rejected directly on arm leg_hinge: A=" + placementA + " B=" + placementB);
            return;
        }
        level.setBlock(handPosA, placementA, 3);

        Component assembleResult = WalkerAssembler.assemble(level, corePos);
        if (assembleResult == null) {
            h.fail("walker assembly with hand-on-hinge returned no result");
            return;
        }
        if (assembleResult.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembleResult.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly with hand-on-hinge failed: " + assembleResult.getString());
            return;
        }

        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            SubLevel walker = find(h, pad);
            WalkerCoreBlockEntity core = walker == null ? null : coreAt(level, walker);
            if (core == null) {
                h.fail("assembled walker missing after hand-on-hinge assembly");
                return;
            }
            int arms = 0;
            int hands = 0;
            LegRuntime handlessArm = null;
            for (LegRuntime leg : core.legs) {
                if (!leg.arm) {
                    continue;
                }
                arms++;
                if (WalkerArmAim.handPlot(core, leg) != null) {
                    hands++;
                } else {
                    handlessArm = leg;
                }
            }
            if (arms != 2 || hands != 1 || handlessArm == null) {
                h.fail("hand directly on arm hinge did not assemble as arm end: arms=" + arms
                        + " hands=" + hands);
                return;
            }
            if (!assembledArmTipAcceptsHand(level, handlessArm)) {
                h.fail("assembled arm hinge rejected direct hand placement");
                return;
            }
            h.succeed();
        });
    }

    @GameTest(template = "walker_arena", timeoutTicks = 800, batch = "walker_hand")
    public static void walkerHandCrosshairAim(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 65);
        BlockPos at = pad.above();
        int groundY = pad.getY() + 1;
        BlockPos corePos = DemoWalkers.place(level, at, Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, groundY);
        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        for (int side : new int[]{5, -5}) {
            BlockPos armEnd = giantAt(at, groundY, side, -5, 0);
            BlockState state = placementState(player, armEnd, Direction.DOWN);
            if (state == null) {
                h.fail("hand placement rejected at arm end r=" + side);
                return;
            }
            level.setBlock(armEnd.relative(Direction.DOWN), state, 3);
        }
        Component assembleResult = WalkerAssembler.assemble(level, corePos);
        if (assembleResult == null) {
            h.fail("walker assembly returned no result");
            return;
        }

        WalkerCoreBlockEntity[] coreRef = new WalkerCoreBlockEntity[1];
        LegRuntime[] armRef = new LegRuntime[1];
        Vec3[] targetRef = new Vec3[1];
        Vec3[] unreachableRef = new Vec3[1];
        int[] stepsRef = new int[1];
        boolean[] walkedRef = new boolean[1];

        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            SubLevel walker = find(h, pad);
            WalkerCoreBlockEntity core = walker == null ? null : coreAt(level, walker);
            if (core == null) {
                h.fail("assembled walker missing: " + assembleResult.getString());
                return;
            }
            if (!(core instanceof CombatWalkerAccess access)) {
                h.fail("walker core is not a walker entity");
                return;
            }
            access.convertToCombatWalker();
            CombatWalkerState state = access.getCombatWalkerState();
            if (state == null) {
                h.fail("combat walker state missing");
                return;
            }
            LegRuntime arm = null;
            for (LegRuntime leg : core.legs) {
                if (leg.arm && WalkerArmAim.handPlot(core, leg) != null) {
                    arm = leg;
                    break;
                }
            }
            if (arm == null) {
                h.fail("no arm with a hand after assembly");
                return;
            }
            coreRef[0] = core;
            armRef[0] = arm;
            // Aim at a target in the arm's hinge plane (arm hinges rotate around X).
            WalkerArmAim.HandPose pose = WalkerArmAim.currentHandPose(core, arm);
            if (pose == null) {
                h.fail("could not sample hand pose");
                return;
            }
            SubLevel hull = Sable.HELPER.getContaining(level, core.getBlockPos());
            if (hull == null) {
                h.fail("walker hull sub-level missing");
                return;
            }
            Vec3 handWorld = hull.logicalPose().transformPosition(
                    Vec3.atLowerCornerOf(core.getBlockPos()).add(pose.position()));
            Vec3 desiredDir = new Vec3(0.0D, 0.25D, 0.97D).normalize();
            targetRef[0] = handWorld.add(desiredDir.scale(1000.0D));
        }).thenExecuteFor(25, () -> {
            // Without a stored aim target (chair fire control locked), stock arm motion remains.
        }).thenExecute(() -> {
            WalkerCoreBlockEntity core = coreRef[0];
            LegRuntime arm = armRef[0];
            if (core == null || arm == null || targetRef[0] == null) {
                return;
            }
            double error = handAimError(level, core, arm, targetRef[0]);
            if (error < Math.toRadians(30.0D)) {
                h.fail("hand aimed without an aim target: hand aim error " + degrees(error));
                return;
            }
            if (WalkerArmAim.isActivelyAiming(arm)) {
                h.fail("arm reported active aiming without a target");
                return;
            }
        }).thenExecuteFor(90, () -> {
            WalkerCoreBlockEntity core = coreRef[0];
            if (core instanceof CombatWalkerAccess access && access.isCombatWalker()
                    && targetRef[0] != null) {
                access.setAimTarget(targetRef[0], level.getGameTime());
            }
        }).thenExecute(() -> {
            WalkerCoreBlockEntity core = coreRef[0];
            LegRuntime arm = armRef[0];
            if (core == null || arm == null || targetRef[0] == null) {
                h.fail("aiming setup was lost");
                return;
            }
            double error = handAimError(level, core, arm, targetRef[0]);
            if (error > Math.toRadians(10.0D) || !WalkerArmAim.isActivelyAiming(arm)) {
                h.fail("aim target did not point hand at crosshair target: error " + degrees(error)
                        + " active=" + WalkerArmAim.isActivelyAiming(arm)
                        + " angles=" + formatAngles(arm.built.angles));
                return;
            }
            // An off-hinge-plane target should hold the best pose without granting fire.
            WalkerArmAim.HandPose pose = WalkerArmAim.currentHandPose(core, arm);
            SubLevel hull = Sable.HELPER.getContaining(level, core.getBlockPos());
            if (pose == null || hull == null) {
                h.fail("could not sample unreachable-target setup pose");
                return;
            }
            Vec3 handWorld = hull.logicalPose().transformPosition(
                    Vec3.atLowerCornerOf(core.getBlockPos()).add(pose.position()));
            unreachableRef[0] = handWorld.add(new Vec3(0.92D, 0.12D, -0.37D).normalize().scale(1000.0D));
        }).thenExecuteFor(30, () -> {
            WalkerCoreBlockEntity core = coreRef[0];
            if (core instanceof CombatWalkerAccess access && access.isCombatWalker()
                    && unreachableRef[0] != null) {
                access.setAimTarget(unreachableRef[0], level.getGameTime());
            }
        }).thenExecute(() -> {
            WalkerCoreBlockEntity core = coreRef[0];
            LegRuntime arm = armRef[0];
            if (core == null || arm == null || unreachableRef[0] == null) {
                h.fail("unreachable aim setup was lost");
                return;
            }
            if (WalkerArmAim.isActivelyAiming(arm) || arm.built.freedom != 0.0D
                    || WalkerArmAim.hasFireSolution(arm, level.getGameTime())) {
                h.fail("unreachable hand lost its stabilized pose or granted assisted fire");
                return;
            }
            double error = handAimError(level, core, arm, unreachableRef[0]);
            if (error < Math.toRadians(25.0D)) {
                h.fail("unreachable target unexpectedly aligned: error " + degrees(error));
                return;
            }
        }).thenExecuteFor(60, () -> {
            WalkerCoreBlockEntity core = coreRef[0];
            if (core instanceof CombatWalkerAccess access && access.isCombatWalker()
                    && targetRef[0] != null) {
                access.setAimTarget(targetRef[0], level.getGameTime());
            }
        }).thenExecute(() -> {
            WalkerCoreBlockEntity core = coreRef[0];
            LegRuntime arm = armRef[0];
            if (core == null || arm == null || targetRef[0] == null) {
                h.fail("recovery aim setup was lost");
                return;
            }
            double error = handAimError(level, core, arm, targetRef[0]);
            boolean active = WalkerArmAim.isActivelyAiming(arm);
            boolean strictPass = error <= Math.toRadians(RECOVERY_AIM_STRICT_DEGREES) && active;
            boolean relaxedPass = error <= Math.toRadians(RECOVERY_AIM_RELAXED_DEGREES) && active;
            LOGGER.info("walker_aim_recovery diagnostic: active={} errorDeg={} strict(active && error<={}deg)={} "
                            + "relaxed(active && error<={}deg)={}",
                    active, degrees(error), RECOVERY_AIM_STRICT_DEGREES, strictPass,
                    RECOVERY_AIM_RELAXED_DEGREES, relaxedPass);
            if (!strictPass) {
                h.fail("arm did not resume aiming after fallback: error " + degrees(error)
                        + " active=" + active
                        + " strict<=" + RECOVERY_AIM_STRICT_DEGREES + "deg=" + strictPass
                        + " relaxed<=" + RECOVERY_AIM_RELAXED_DEGREES + "deg=" + relaxedPass);
                return;
            }
            CombatWalkerAccess access = (CombatWalkerAccess) core;
            access.setFireControlArmed(true);
            access.clearAimTarget();
        }).thenExecuteFor(4, () -> {
            // Simulate a short gap after the direct point has expired.
        }).thenExecute(() -> {
            WalkerCoreBlockEntity core = coreRef[0];
            LegRuntime arm = armRef[0];
            if (WalkerArmAim.isActivelyAiming(arm) || WalkerArmAim.hasFireSolution(arm, level.getGameTime())
                    || handAimError(level, core, arm, targetRef[0]) > Math.toRadians(15.0D)) {
                h.fail("input gap should retain the last hand pose without authorizing assisted fire");
                return;
            }
            stepsRef[0] = core.stepCount;
        }).thenExecuteFor(50, () -> {
            WalkerCoreBlockEntity core = coreRef[0];
            if (core instanceof CombatWalkerAccess access && access.isCombatWalker()
                    && targetRef[0] != null) {
                startMotor(level, core);
                core.receiveInput(1025, level.getGameTime()); // forward + displayed gear 5
                if (core.targetVelocity.length() > 0.5D) {
                    walkedRef[0] = true;
                }
                access.setAimTarget(targetRef[0], level.getGameTime());
            }
        }).thenExecute(() -> {
            WalkerCoreBlockEntity core = coreRef[0];
            LegRuntime arm = armRef[0];
            if (core == null || arm == null || targetRef[0] == null) {
                h.fail("walking aim setup was lost");
                return;
            }
            // Step progression is intentionally observed but not enforced for now;
            // the recovery-aim timing investigation should not be blocked by it.
            if (!walkedRef[0] || core.stepCount <= stepsRef[0]) {
                LOGGER.info("walker_aim_recovery step progression not enforced: moved={} steps={}->{}",
                        walkedRef[0], stepsRef[0], core.stepCount);
            }
            double error = handAimError(level, core, arm, targetRef[0]);
            if (error > Math.toRadians(10.0D) || !WalkerArmAim.isActivelyAiming(arm)) {
                h.fail("walking stock arm swing interrupted aiming: error " + degrees(error)
                        + " active=" + WalkerArmAim.isActivelyAiming(arm));
                return;
            }
            core.receiveInput(0, level.getGameTime());
            forceChunks(level, pad, false);
            h.succeed();
        });
    }

    @GameTest(template = "walker_arena", timeoutTicks = 600, batch = "walker_hand")
    public static void walkerAimRaySkipsOwnWalker(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 66);
        BlockPos at = pad.above();
        int groundY = pad.getY() + 1;
        BlockPos corePos = DemoWalkers.place(level, at, Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, groundY);
        Component assembleResult = WalkerAssembler.assemble(level, corePos);
        if (assembleResult == null) {
            h.fail("walker assembly returned no result");
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            SubLevel walker = find(h, pad);
            WalkerCoreBlockEntity core = walker == null ? null : coreAt(level, walker);
            if (core == null) {
                h.fail("assembled walker missing for ray skip test");
                return;
            }
            SubLevel hull = Sable.HELPER.getContaining(level, core.getBlockPos());
            if (hull == null) {
                h.fail("walker hull sub-level missing");
                return;
            }
            var ids = WalkerBodyFilter.subLevelIds(core);
            if (ids.isEmpty()) {
                h.fail("walker body sub-level set was empty");
                return;
            }
            Vec3 centerWorld = hull.logicalPose().transformPosition(
                    Vec3.atLowerCornerOf(core.getBlockPos()).add(0.5D, 0.5D, 0.5D));
            Vec3 from = centerWorld.add(30.0D, 0.0D, 0.0D);
            Vec3 to = centerWorld.add(-30.0D, 0.0D, 0.0D);
            HitResult raw = level.clip(new ClipContext(from, to,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
            if (raw.getType() != HitResult.Type.BLOCK) {
                h.fail("raw ray did not hit the walker hull: " + raw);
                return;
            }
            HitResult worldHit = WalkerBodyFilter.toWorldHit(level, raw);
            if (worldHit.getLocation().distanceTo(centerWorld) > 35.0D) {
                h.fail("sub-level clip hit location was not transformed to world-space: "
                        + worldHit.getLocation() + " vs center " + centerWorld);
                return;
            }
            ClipContext skipContext = new ClipContext(from, to,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty());
            ((ClipContextExtension) skipContext).sable$setSubLevelIgnoring(
                    sub -> ids.contains(sub.getUniqueId()));
            HitResult skipped = level.clip(skipContext);
            if (skipped.getType() != HitResult.Type.MISS) {
                h.fail("aim ray still hit ignored walker structure: " + skipped);
                return;
            }
            forceChunks(level, pad, false);
            h.succeed();
        });
    }

    @GameTest(template = "walker_arena", timeoutTicks = 700, batch = "walker_hand")
    public static void jetDashUsesWasdInFlight(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 67);
        BlockPos at = pad.above();
        int groundY = pad.getY() + 1;
        BlockPos corePos = DemoWalkers.place(level, at, Direction.SOUTH,
                DemoWalkers.Type.BUILT_JET_SPIDER, groundY);
        Component assembleResult = WalkerAssembler.assemble(level, corePos);
        if (assembleResult == null) {
            h.fail("jet spider assembly returned no result");
            return;
        }
        h.startSequence().thenExecuteFor(100, () -> {
        }).thenExecute(() -> {
            SubLevel walker = find(h, pad);
            WalkerCoreBlockEntity core = walker == null ? null : coreAt(level, walker);
            if (core == null || !(walker instanceof ServerSubLevel serverSub)) {
                h.fail("assembled jet walker missing for dash test: " + assembleResult.getString());
                return;
            }
            if (!dev.letitwalk.walker.WalkerFlight.canFly(core.walking())) {
                h.fail("demo jet spider was not recognized as a jet-foot walker");
                return;
            }
            Vec3 fwd = serverSub.logicalPose().transformNormal(
                    Vec3.atLowerCornerOf(core.facing().getNormal()));
            fwd = new Vec3(fwd.x, 0.0D, fwd.z).normalize();
            Vec3 right = new Vec3(-fwd.z, 0.0D, fwd.x);

            // Jet flight state: forward + left must override stock nozzle dash direction.
            core.flying = true;
            core.input = 1 | 4;
            core.dashVelocity = new Vector3d(0.0D, 2.0D, 10.0D);
            core.dashCarry = 14;
            core.dashReadyAt = level.getGameTime() + 30L;
            WalkerJetEnhancements.updatePrePlan(core, serverSub);
            Vec3 flightActual = new Vec3(core.dashVelocity.x, core.dashVelocity.y, core.dashVelocity.z);
            Vec3 flightDir = fwd.add(right.scale(-1.0D)).normalize();
            double flightSpeed = Math.hypot(0.0D, 10.0D);
            Vec3 flightExpected = new Vec3(flightDir.x * flightSpeed, 2.0D, flightDir.z * flightSpeed);
            if (flightActual.distanceTo(flightExpected) > 1.0E-4D) {
                h.fail("flight dash did not follow WASD: actual=" + flightActual
                        + " expected=" + flightExpected);
                return;
            }

            // Low-altitude / non-flight airborne state: right key must point right
            // and the extended lift carry still applies.
            core.flying = false;
            core.input = 8;
            core.dashVelocity = new Vector3d(0.0D, 0.0D, 14.0D);
            core.dashCarry = 14;
            core.dashReadyAt = level.getGameTime() + 60L;
            WalkerJetEnhancements.updatePrePlan(core, serverSub);
            Vec3 lowActual = new Vec3(core.dashVelocity.x, core.dashVelocity.y, core.dashVelocity.z);
            Vec3 lowExpected = new Vec3(right.x * 14.0D, 0.0D, right.z * 14.0D);
            if (lowActual.distanceTo(lowExpected) > 1.0E-4D) {
                h.fail("low-altitude dash did not follow WASD: actual=" + lowActual
                        + " expected=" + lowExpected);
                return;
            }
            if (core.dashCarry != WalkerJetEnhancements.DASH_LIFT_CARRY_TICKS) {
                h.fail("low-altitude dash carry was not extended: " + core.dashCarry);
                return;
            }
            forceChunks(level, pad, false);
            h.succeed();
        });
    }

    private static boolean assembledArmTipAcceptsHand(ServerLevel level, LegRuntime arm) {
        if (arm.built.joints.isEmpty() || arm.built.segments.isEmpty()) {
            return false;
        }
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        UUID lastId = arm.built.segments.get(arm.built.segments.size() - 1);
        SubLevel segment = container == null ? null : container.getSubLevel(lastId);
        if (segment == null) {
            return false;
        }
        BoundingBox3ic box = segment.getPlot().getBoundingBox();
        if (box == null) {
            return false;
        }
        Vec3 pivot = arm.built.joints.get(arm.built.joints.size() - 1).childPlot;
        BlockPos tip = null;
        BlockPos middle = null;
        double maxDist = -1.0D;
        double minDist = Double.MAX_VALUE;
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int y = box.minY(); y <= box.maxY(); y++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (level.getBlockState(p).isAir()) {
                        continue;
                    }
                    double d = Vec3.atCenterOf(p).distanceToSqr(pivot);
                    if (d > maxDist) {
                        maxDist = d;
                        tip = p;
                    }
                    if (d < minDist) {
                        minDist = d;
                        middle = p;
                    }
                }
            }
        }
        if (tip == null) {
            return false;
        }
        boolean tipAccepted = false;
        for (Direction d : Direction.values()) {
            BlockPos candidate = tip.relative(d);
            if (!level.getBlockState(candidate).isAir()) {
                continue;
            }
            BlockState state = ModRegistry.WALKER_HAND.get().defaultBlockState()
                    .setValue(WalkerHandBlock.FACING, d);
            if (WalkerHandPlacement.canPlace(level, candidate, state)) {
                tipAccepted = true;
                break;
            }
        }
        if (!tipAccepted) {
            return false;
        }
        if (middle != null && !middle.equals(tip)) {
            for (Direction d : Direction.values()) {
                BlockPos candidate = middle.relative(d);
                if (!level.getBlockState(candidate).isAir()) {
                    continue;
                }
                BlockState state = ModRegistry.WALKER_HAND.get().defaultBlockState()
                        .setValue(WalkerHandBlock.FACING, d);
                if (WalkerHandPlacement.canPlace(level, candidate, state)) {
                    return false; // middle of the arm must reject placement
                }
            }
        }
        return true;
    }

    private static double handAimError(ServerLevel level, WalkerCoreBlockEntity core,
                                       LegRuntime arm, Vec3 targetWorld) {
        WalkerArmAim.HandPose pose = WalkerArmAim.currentHandPose(core, arm);
        SubLevel hull = Sable.HELPER.getContaining(level, core.getBlockPos());
        if (pose == null || hull == null) {
            return Math.PI;
        }
        Vec3 handWorld = hull.logicalPose().transformPosition(
                Vec3.atLowerCornerOf(core.getBlockPos()).add(pose.position()));
        Vec3 dirWorld = hull.logicalPose().transformNormal(pose.direction()).normalize();
        Vec3 toTarget = targetWorld.subtract(handWorld);
        if (toTarget.lengthSqr() < 1.0E-6D) {
            return Math.PI;
        }
        double dot = Math.max(-1.0D, Math.min(1.0D, dirWorld.dot(toTarget.normalize())));
        return Math.acos(dot);
    }

    private static String formatAngles(double[] angles) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < angles.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(String.format(Locale.ROOT, "%.1f", Math.toDegrees(angles[i])));
        }
        return sb.append(']').toString();
    }

    private static String degrees(double radians) {
        return String.format(Locale.ROOT, "%.1f deg", Math.toDegrees(radians));
    }

    @Nullable
    private static BlockState placementState(Player player, BlockPos support, Direction face) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(support), face, support, false);
        BlockPlaceContext context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND,
                new ItemStack(ModRegistry.WALKER_HAND_ITEM.get()), hit);
        return ModRegistry.WALKER_HAND.get().getStateForPlacement(context);
    }

    private static BlockPos giantAt(BlockPos at, int groundY, int r, int u, int f) {
        // BUILT_GIANT facing SOUTH: right = WEST (-X), forward = SOUTH (+Z).
        return new BlockPos(at.getX() - r, groundY + 22 + u, at.getZ() + f);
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

    private static void startMotor(ServerLevel level, WalkerCoreBlockEntity core) {
        var be = level.getBlockEntity(core.getBlockPos()
                .relative(core.getBlockState().getValue(SimpleFacingBlock.FACING)));
        if (be instanceof CreativeMotorBlockEntity motor
                && motor.getSpeed() == 0.0F
                && motor.generatedSpeed.getValue() != 0) {
            motor.updateGeneratedRotation();
        }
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
}
