package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.WalkerArmAim;
import com.combatwalkers.content.WalkerMiningRules;
import com.combatwalkers.content.WalkerWeaponSystem;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.demo.DemoWalkers;
import dev.letitwalk.walker.LegRuntime;
import dev.letitwalk.walker.WalkerAssembler;
import dev.letitwalk.walker.WalkerTracker;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WalkerMiningGameTests {
    private static final double EPS = 1.0E-6D;

    private WalkerMiningGameTests() {
    }

    @GameTest(template = "chair_test", batch = "miner_rules")
    public static void miningRulesMirrorOffroadFormulas(GameTestHelper h) {
        BlockState stone = Blocks.STONE.defaultBlockState();
        check(h, "stone multiplier", WalkerMiningRules.blockMultiplier(stone), 5.0D);
        check(h, "base breaking speed", WalkerMiningRules.breakingSpeed(64.0F, stone, 0), 3.2D);
        check(h, "loaded breaking speed", WalkerMiningRules.breakingSpeed(64.0F, stone, 100), 1.6D);
        check(h, "energy full load", WalkerMiningRules.energyPerTick(64.0F, 27), 0.07D);
        check(h, "heat full load", WalkerMiningRules.heatPerTick(64.0F, 27), 0.04D);
        check(h, "energy idle", WalkerMiningRules.energyPerTick(0.0F, 27), 0.0D);
        check(h, "one-wheel spin up", WalkerMiningRules.spinUp(0.0F, 1), 3.2D);
        check(h, "four-wheel spin up", WalkerMiningRules.spinUp(0.0F, 4), 1.28D);
        check(h, "spin up clamps at max", WalkerMiningRules.spinUp(63.0F, 1), 64.0D);
        check(h, "spin down floors at zero", WalkerMiningRules.spinDown(1.0F, 1), 0.0D);

        Vec3 centre = new Vec3(8.5D, 5.5D, 8.5D);
        if (!WalkerMiningRules.inSamplingRegion(centre, new BlockPos(8, 5, 8), 1.5D)
                || !WalkerMiningRules.inSamplingRegion(centre, new BlockPos(9, 6, 9), 1.5D)
                || WalkerMiningRules.inSamplingRegion(centre, new BlockPos(10, 5, 8), 1.5D)) {
            h.fail("sampling region is not the expected rounded 3x3x3 around a wheel front");
            return;
        }
        Vec3 hand = new Vec3(0.0D, 0.0D, 0.0D);
        if (!WalkerMiningRules.inReach(hand, new Vec3(0.0D, 0.0D, 8.0D))
                || WalkerMiningRules.inReach(hand, new Vec3(0.0D, 0.0D, 30.0D))) {
            h.fail("mining reach gate is wrong");
            return;
        }
        // The cut pattern is projected onto the crosshair target block. A single
        // wheel is centred on it; several wheels spread around it, but even a
        // dangling hand keeps the anchor block inside every wheel's sampling zone.
        Vec3 anchor = new Vec3(5.5D, 6.5D, 7.5D);
        Vec3 cutDir = new Vec3(0.0D, -1.0D, 0.0D);
        List<Vec3> one = WalkerMiningRules.projectedCutCentres(anchor, cutDir, hand,
                List.of(new Vec3(0.0D, -1.5D, 0.0D)));
        if (one.size() != 1 || one.get(0).distanceToSqr(anchor) > EPS) {
            h.fail("single-wheel cut centre must coincide with the targeted block: " + one);
            return;
        }
        List<Vec3> four = WalkerMiningRules.projectedCutCentres(anchor, cutDir, hand,
                List.of(new Vec3(-1.0D, -1.5D, 0.0D), new Vec3(1.0D, -1.5D, 0.0D),
                        new Vec3(0.0D, -1.5D, -1.0D), new Vec3(0.0D, -1.5D, 1.0D)));
        BlockPos anchorPos = BlockPos.containing(anchor);
        boolean spread = false;
        for (Vec3 cutCentre : four) {
            if (cutCentre.distanceToSqr(one.get(0)) > 0.25D) {
                spread = true;
            }
            if (!WalkerMiningRules.inSamplingRegion(cutCentre, anchorPos, WalkerMiningRules.SEARCH_RADIUS)) {
                h.fail("multi-wheel projected pattern lost the targeted block: " + cutCentre);
                return;
            }
        }
        if (!spread) {
            h.fail("several wheels did not spread their projected cut pattern");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "walker_arena", timeoutTicks = 700, batch = "miner_walker")
    public static void boreheadHandMinesTargetAndOutputsToProxyChest(GameTestHelper h) {
        ResourceLocation boreheadId = ResourceLocation.fromNamespaceAndPath("offroad", "borehead_bearing");
        ResourceLocation wheelId = ResourceLocation.fromNamespaceAndPath("offroad", "rockcutting_wheel");
        if (!BuiltInRegistries.BLOCK.containsKey(boreheadId) || !BuiltInRegistries.BLOCK.containsKey(wheelId)) {
            h.fail("Offroad borehead/wheel blocks are not registered in the test runtime");
            return;
        }
        Block borehead = BuiltInRegistries.BLOCK.get(boreheadId);
        Block wheel = BuiltInRegistries.BLOCK.get(wheelId);
        ServerLevel level = h.getLevel();
        BlockPos pad = giantPad(level, 72);
        BlockPos at = pad.above();
        int groundY = pad.getY() + 1;
        BlockPos corePos = DemoWalkers.place(level, at, Direction.SOUTH,
                DemoWalkers.Type.BUILT_GIANT, groundY);
        BlockPos armEnd = giantAt(at, groundY, 5, -5, 0);
        BlockPos handPos = armEnd.relative(Direction.DOWN);
        BlockPos wheelPos = handPos.relative(Direction.DOWN);
        BlockState bearingState = borehead.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.DOWN);
        BlockState wheelState = wheel.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.DOWN);
        level.setBlock(handPos, bearingState, 3);
        level.setBlock(wheelPos, wheelState, 3);
        Component assembled = WalkerAssembler.assemble(level, corePos);
        if (assembled == null || assembled.getString().toLowerCase(Locale.ROOT).contains("could not")
                || assembled.getString().toLowerCase(Locale.ROOT).contains("need")) {
            h.fail("walker assembly with borehead hand failed: " + assembled);
            return;
        }
        h.startSequence().thenExecuteFor(80, () -> {
        }).thenExecute(() -> {
            SubLevel walker = find(h, pad);
            WalkerCoreBlockEntity core = walker == null ? null : coreAt(level, walker);
            if (core == null) {
                h.fail("assembled walker missing for mining test");
                return;
            }
            LegRuntime arm = null;
            BlockPos handPlot = null;
            for (LegRuntime leg : core.legs) {
                if (!leg.arm) {
                    continue;
                }
                BlockPos plot = WalkerArmAim.handPlot(core, leg);
                if (plot != null && WalkerMiningRules.isBorehead(level.getBlockState(plot))) {
                    arm = leg;
                    handPlot = plot;
                    break;
                }
            }
            if (arm == null || handPlot == null) {
                h.fail("borehead bearing at the arm tip was not recognized as the hand");
                return;
            }
            if (!WalkerWeaponSystem.handSlots(core).present().contains(handPlot)) {
                h.fail("borehead hand was not picked up by the weapon slot resolution");
                return;
            }
            if (!(core instanceof CombatWalkerAccess access)) {
                h.fail("core is not a combat walker access");
                return;
            }
            if (!access.isCombatWalker() && !access.convertToCombatWalker()) {
                h.fail("could not convert test walker");
                return;
            }
            CombatWalkerState combat = access.getCombatWalkerState();
            WalkerArmAim.HandPose pose = WalkerArmAim.currentHandPose(core, arm);
            SubLevel hull = Sable.HELPER.getContaining(level, core.getBlockPos());
            if (combat == null || pose == null || hull == null) {
                h.fail("combat state, hand pose or hull missing");
                return;
            }
            Vec3 handWorld = hull.logicalPose().transformPosition(
                    Vec3.atLowerCornerOf(core.getBlockPos()).add(pose.position()));
            Vec3 dirWorld = hull.logicalPose().transformNormal(pose.direction()).normalize();
            // Deliberately aim well beyond the physical wheel front (8 blocks
            // away). The old gate linked the cut to the wheel's actual front and
            // rejected this; the cut must instead be projected onto the crosshair
            // target even if the arm solver gives up and the arm hangs.
            Vec3 distantTarget = handWorld.add(dirWorld.scale(8.0D));
            BlockPos targetPos = BlockPos.containing(distantTarget);
            level.setBlock(targetPos, Blocks.STONE.defaultBlockState(), 3);
            if (level.getBlockState(targetPos).isAir()) {
                h.fail("could not place stone at computed wheel front " + targetPos);
                return;
            }
            BlockPos proxyPos = BlockPos.containing(hull.logicalPose().transformPosition(
                    Vec3.atCenterOf(core.getBlockPos()))).above(12);
            BlockPos chestPos = proxyPos.east();
            level.setBlock(proxyPos, ModRegistry.COMBAT_WALKER_WEAPON_PROXY.get().defaultBlockState(), 3);
            level.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
            access.getOrCreateWeaponState().setProxyPos(proxyPos);
            combat.addCapacitance(10.0D);
            int armIndex = WalkerWeaponSystem.handSlotIndex(core, handPlot);
            boolean left = armIndex == WalkerWeaponSystem.HAND_LEFT;
            boolean right = armIndex == WalkerWeaponSystem.HAND_RIGHT;
            h.startSequence().thenExecuteFor(80, () -> {
                long time = level.getGameTime();
                access.setFireControlArmed(true);
                access.setAimTarget(Vec3.atCenterOf(targetPos), time);
                access.setFireHeld(left, right, time);
            }).thenExecute(() -> {
                access.clearFireHeld();
                access.setFireControlArmed(false);
                if (!level.getBlockState(targetPos).isAir()) {
                    h.fail("powered borehead hand did not break the aimed stone at " + targetPos
                            + " state=" + level.getBlockState(targetPos)
                            + " cap=" + combat.capacitance() + " heat=" + combat.heat());
                    return;
                }
                int cobble = 0;
                BlockEntity chest = level.getBlockEntity(chestPos);
                if (chest instanceof net.minecraft.world.Container container) {
                    for (int slot = 0; slot < container.getContainerSize(); slot++) {
                        var stack = container.getItem(slot);
                        if (stack.is(Blocks.COBBLESTONE.asItem())) {
                            cobble += stack.getCount();
                        }
                    }
                }
                if (cobble <= 0) {
                    h.fail("mined cobblestone was not inserted into the proxy-adjacent chest");
                    return;
                }
                if (combat.capacitance() >= 10.0D - EPS) {
                    h.fail("powered mining did not consume capacitance: " + combat.capacitance());
                    return;
                }
                if (combat.heat() <= 0.0D) {
                    h.fail("powered mining did not add heat: " + combat.heat());
                    return;
                }
                h.succeed();
            });
        });
    }

    private static void check(GameTestHelper h, String name, double actual, double expected) {
        if (Math.abs(actual - expected) > EPS) {
            h.fail(name + ": expected " + expected + " got " + actual);
        }
    }

    private static BlockPos giantAt(BlockPos at, int groundY, int r, int u, int f) {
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
