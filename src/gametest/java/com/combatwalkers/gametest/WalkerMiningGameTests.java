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
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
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
        check(h, "two-wheel spin up", WalkerMiningRules.spinUp(0.0F, 2), 3.2D / 1.5D);
        check(h, "three-wheel spin up", WalkerMiningRules.spinUp(0.0F, 3), 1.6D);
        check(h, "extra wheels are not counted", WalkerMiningRules.spinUp(0.0F, 4), 1.6D);
        if (WalkerMiningRules.MAX_WHEELS != 3) {
            h.fail("cutter wheel cap must be 3, was " + WalkerMiningRules.MAX_WHEELS);
            return;
        }
        check(h, "spin up clamps at max", WalkerMiningRules.spinUp(63.0F, 1), 64.0D);
        check(h, "spin down floors at zero", WalkerMiningRules.spinDown(1.0F, 1), 0.0D);

        Vec3 centre = new Vec3(8.5D, 5.5D, 8.5D);
        if (!WalkerMiningRules.inSamplingRegion(centre, new BlockPos(8, 5, 8), 1.5D)
                || !WalkerMiningRules.inSamplingRegion(centre, new BlockPos(9, 6, 9), 1.5D)
                || WalkerMiningRules.inSamplingRegion(centre, new BlockPos(10, 5, 8), 1.5D)) {
            h.fail("sampling region is not the expected rounded 3x3x3 around a wheel front");
            return;
        }
        // The cut region is always around an actual wheel's front centre, never
        // projected onto a remote crosshair point. A block two cells from that
        // front centre is outside the default sampling zone.
        Vec3 wheelFront = new Vec3(4.5D, 5.5D, 6.5D);
        if (!WalkerMiningRules.inSamplingRegion(wheelFront, new BlockPos(4, 5, 6), 1.5D)
                || !WalkerMiningRules.inSamplingRegion(wheelFront, new BlockPos(5, 6, 7), 1.5D)
                || WalkerMiningRules.inSamplingRegion(wheelFront, new BlockPos(6, 5, 6), 1.5D)) {
            h.fail("sampling region must stay anchored at the wheel front");
            return;
        }
        if (!WalkerMiningRules.toolReach(1.5D * 1.5D, false)
                || WalkerMiningRules.toolReach(2.0D * 2.0D, false)
                || !WalkerMiningRules.toolReach(2.0D * 2.0D, true)
                || WalkerMiningRules.toolReach(3.0D * 3.0D, true)) {
            h.fail("tool reach hysteresis must acquire tightly and release with tolerance");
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
            final LegRuntime chosenArm = arm;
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
            // The wheel is one block ahead of the bearing; its cutting front is
            // one further block along FACING. The stone sits directly against
            // that front: cutting must happen at the wheel, not remotely at the
            // crosshair point.
            Vec3 wheelFront = handWorld.add(dirWorld.scale(1.5D));
            BlockPos targetPos = BlockPos.containing(wheelFront);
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
            boolean[] engagedSeen = new boolean[1];
            h.startSequence().thenExecuteFor(80, () -> {
                long time = level.getGameTime();
                access.setFireControlArmed(true);
                access.setAimTarget(Vec3.atCenterOf(targetPos), time);
                access.setFireHeld(left, right, time);
                if (WalkerArmAim.isToolEngaged(chosenArm)) {
                    engagedSeen[0] = true;
                }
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
                if (!engagedSeen[0]) {
                    h.fail("reachable wheel-front mining never engaged the tool hand");
                    return;
                }
                // Phase 2: fill every chest slot, then mine two more stones.
                // Mining must continue (no stall), and leftovers must drop as
                // item entities at the cutter wheel / broken block instead of
                // disappearing.
                BlockPos secondTarget = targetPos.below();
                level.setBlock(targetPos, Blocks.STONE.defaultBlockState(), 3);
                level.setBlock(secondTarget, Blocks.STONE.defaultBlockState(), 3);
                if (level.getBlockEntity(chestPos) instanceof net.minecraft.world.Container fullChest) {
                    for (int slot = 0; slot < fullChest.getContainerSize(); slot++) {
                        fullChest.setItem(slot, new ItemStack(Blocks.DIRT.asItem(), 64));
                    }
                    fullChest.setChanged();
                } else {
                    h.fail("output chest disappeared before full-container phase");
                    return;
                }
                combat.addCapacitance(10.0D);
                h.startSequence().thenExecuteFor(100, () -> {
                    long time = level.getGameTime();
                    access.setFireControlArmed(true);
                    access.setAimTarget(Vec3.atCenterOf(targetPos), time);
                    access.setFireHeld(left, right, time);
                }).thenExecute(() -> {
                    access.clearFireHeld();
                    if (!level.getBlockState(targetPos).isAir() || !level.getBlockState(secondTarget).isAir()) {
                        h.fail("full output container stopped excavation: first=" + level.getBlockState(targetPos)
                                + " second=" + level.getBlockState(secondTarget)
                                + " cap=" + combat.capacitance());
                        return;
                    }
                    if (level.getBlockEntity(chestPos) instanceof net.minecraft.world.Container checkChest) {
                        for (int slot = 0; slot < checkChest.getContainerSize(); slot++) {
                            if (checkChest.getItem(slot).is(Blocks.COBBLESTONE.asItem())) {
                                h.fail("cobblestone appeared in a full chest");
                                return;
                            }
                        }
                    }
                    int dropped = 0;
                    for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class,
                            new AABB(targetPos).inflate(12.0D, 30.0D, 12.0D),
                            entity -> entity.getItem().is(Blocks.COBBLESTONE.asItem()))) {
                        dropped += item.getItem().getCount();
                    }
                    if (dropped < 2) {
                        h.fail("full-container leftovers did not drop at the wheel/block: " + dropped);
                        return;
                    }
                    // Unreachable off-plane target: the tool hand must let go and
                    // return to the stock hanging/swing motion instead of staying
                    // stretched straight toward the distant point.
                    Vec3[] unreachable = new Vec3[1];
                    h.startSequence().thenExecute(() -> {
                        WalkerArmAim.HandPose later = WalkerArmAim.currentHandPose(core, chosenArm);
                        Vec3 laterHand = later == null ? handWorld : hull.logicalPose().transformPosition(
                                Vec3.atLowerCornerOf(core.getBlockPos()).add(later.position()));
                        unreachable[0] = laterHand.add(new Vec3(0.92D, 0.12D, -0.37D).normalize().scale(1000.0D));
                    }).thenExecuteFor(30, () -> {
                        long time = level.getGameTime();
                        access.setFireControlArmed(true);
                        access.setAimTarget(unreachable[0], time);
                    }).thenExecute(() -> {
                        access.setFireControlArmed(false);
                        if (WalkerArmAim.isActivelyAiming(chosenArm) || WalkerArmAim.isToolEngaged(chosenArm)) {
                            h.fail("borehead mining hand stayed rigidly aimed at an unreachable target");
                            return;
                        }
                        h.succeed();
                    });
                });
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
