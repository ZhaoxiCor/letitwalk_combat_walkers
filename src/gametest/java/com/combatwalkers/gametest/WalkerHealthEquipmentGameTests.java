package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerEquipmentBlock;
import com.combatwalkers.content.CombatWalkerEquipmentBlockItem;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.WalkerEquipmentRules;
import com.combatwalkers.content.WalkerEquipmentSlot;
import com.combatwalkers.content.WalkerEquipmentState;
import com.combatwalkers.content.WalkerHealthEquipmentRuntime;
import dev.letitwalk.content.SimpleFacingBlock;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WalkerHealthEquipmentGameTests {
    private static final double EPS = 1.0E-9D;

    private WalkerHealthEquipmentGameTests() {
    }

    private static final class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState()
                            .setValue(SimpleFacingBlock.FACING, Direction.SOUTH));
        }
    }

    private static TestWalkerCore newCore(ServerLevel level, BlockPos pos) {
        TestWalkerCore core = new TestWalkerCore(pos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        if (!access.convertToCombatWalker()) {
            return null;
        }
        return core;
    }

    @GameTest(template = "chair_test", batch = "walker_health_equipment", timeoutTicks = 100)
    public static void healthEquipmentBlocksBindReservePersistAndRelease(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = newCore(level, corePos);
        if (core == null) {
            h.fail("could not convert health-equipment test core");
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        if (!WalkerEquipmentRules.resolve(core).isEmpty()) {
            h.fail("fresh combat walker must have no health equipment or load");
            return;
        }
        WalkerEquipmentState equipment = access.getOrCreateEquipmentState();
        if (equipment == null) {
            h.fail("could not create health-equipment state on the test core");
            return;
        }

        double expectedCpu = 0.0D;
        double expectedGrid = 0.0D;
        for (WalkerEquipmentSlot slot : WalkerEquipmentSlot.values()) {
            if (!slot.isHealthEquipment()) {
                continue;
            }
            var block = WalkerEquipmentTestSupport.blockFor(slot);
            if (!(block instanceof CombatWalkerEquipmentBlock installedBlock)
                    || installedBlock.slot() != slot
                    || !(block.asItem() instanceof CombatWalkerEquipmentBlockItem item)
                    || item.slot() != slot) {
                h.fail("health-equipment block/item registration mismatch for " + slot);
                return;
            }
            if (!WalkerEquipmentTestSupport.install(level, core, access, slot)) {
                h.fail("could not install health-equipment block for " + slot);
                return;
            }
            expectedCpu += slot.cpuLoad();
            expectedGrid += slot.powerGridLoad();
            BlockPos pos = equipment.position(slot);
            WalkerEquipmentRules.Snapshot snapshot = WalkerEquipmentRules.resolve(core);
            if (pos == null || !level.getBlockState(pos).is(block)
                    || !snapshot.has(slot) || !pos.equals(snapshot.position(slot))
                    || !close(snapshot.load().cpu(), expectedCpu)
                    || !close(snapshot.load().powerGrid(), expectedGrid)) {
                h.fail("health equipment did not bind or reserve its load for " + slot
                        + ": pos=" + pos + " load=" + snapshot.load());
                return;
            }

            // A second block of the same type must never replace the bound
            // position or stack its CPU / power-grid reservation.
            BlockPos duplicatePos = corePos.above();
            level.setBlockAndUpdate(duplicatePos, block.defaultBlockState());
            WalkerEquipmentRules.bindPlaced(core, duplicatePos, slot);
            WalkerEquipmentRules.Snapshot duplicate = WalkerEquipmentRules.resolve(core);
            if (!pos.equals(equipment.position(slot))
                    || !close(duplicate.load().cpu(), expectedCpu)
                    || !close(duplicate.load().powerGrid(), expectedGrid)) {
                h.fail("duplicate health equipment stacked its load for " + slot + ": " + duplicate.load());
                return;
            }
            level.setBlockAndUpdate(duplicatePos, Blocks.AIR.defaultBlockState());
        }
        if (expectedCpu != 42.0D || expectedGrid != 42.0D) {
            h.fail("six health equipment blocks must total 42 CPU / 42 PG: "
                    + expectedCpu + " / " + expectedGrid);
            return;
        }

        // Every health-equipment block item refuses plain ground.
        BlockPos groundPos = h.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(groundPos, Blocks.STONE.defaultBlockState());
        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        for (WalkerEquipmentSlot slot : WalkerEquipmentSlot.values()) {
            if (!slot.isHealthEquipment()) {
                continue;
            }
            ItemStack stack = new ItemStack(WalkerEquipmentTestSupport.blockFor(slot).asItem());
            InteractionResult result = ((CombatWalkerEquipmentBlockItem) stack.getItem()).useOn(
                    new UseOnContext(level, player, InteractionHand.MAIN_HAND, stack,
                            new BlockHitResult(Vec3.atCenterOf(groundPos), Direction.UP, groundPos, false)));
            if (result != InteractionResult.FAIL || !level.getBlockState(groundPos.above()).isAir()) {
                h.fail("health-equipment item was placeable off a combat walker for " + slot
                        + ": result=" + result);
                return;
            }
        }

        // Positions, per-slot cooldown and total load survive core NBT.
        equipment.setCooldownTicks(WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER, 17);
        equipment.setCooldownTicks(WalkerEquipmentSlot.LARGE_ARMOR_REPAIRER, 40);
        CompoundTag tag = new CompoundTag();
        core.write(tag, level.registryAccess(), false);
        TestWalkerCore restored = new TestWalkerCore(corePos);
        restored.setLevel(level);
        restored.read(tag, level.registryAccess(), false);
        CombatWalkerAccess restoredAccess = (CombatWalkerAccess) (Object) restored;
        WalkerEquipmentRules.Snapshot restoredSnapshot = WalkerEquipmentRules.resolve(restored);
        if (restoredAccess.getEquipmentState() == null
                || restoredSnapshot.positions().size() != 6
                || !close(restoredSnapshot.load().cpu(), 42.0D)
                || !close(restoredSnapshot.load().powerGrid(), 42.0D)
                || restoredAccess.getEquipmentState().cooldownTicks(
                WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER) != 17
                || restoredAccess.getEquipmentState().cooldownTicks(
                WalkerEquipmentSlot.LARGE_ARMOR_REPAIRER) != 40) {
            h.fail("health-equipment positions/cooldowns/load were not restored from core NBT: "
                    + restoredSnapshot.positions() + " load=" + restoredSnapshot.load());
            return;
        }

        // Removing blocks releases each slot's own load; removing the last
        // block empties the equipment snapshot.
        for (WalkerEquipmentSlot slot : WalkerEquipmentSlot.values()) {
            if (!slot.isHealthEquipment()) {
                continue;
            }
            double cpuBefore = WalkerEquipmentRules.resolve(core).load().cpu();
            double gridBefore = WalkerEquipmentRules.resolve(core).load().powerGrid();
            WalkerEquipmentTestSupport.remove(level, core, access, slot);
            WalkerEquipmentRules.Snapshot after = WalkerEquipmentRules.resolve(core);
            if (after.has(slot) || equipment.position(slot) != null
                    || !close(after.load().cpu(), cpuBefore - slot.cpuLoad())
                    || !close(after.load().powerGrid(), gridBefore - slot.powerGridLoad())) {
                h.fail("removing " + slot + " did not release its own load: " + after.load());
                return;
            }
        }
        WalkerEquipmentRules.Snapshot empty = WalkerEquipmentRules.resolve(core);
        if (!empty.isEmpty() || !close(empty.load().cpu(), 0.0D)
                || !close(empty.load().powerGrid(), 0.0D)) {
            h.fail("removing all health equipment did not clear the snapshot: " + empty);
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "walker_health_equipment", timeoutTicks = 100)
    public static void redstoneDrivesShieldRechargerAndCooldownSurvivesSignalLoss(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = newCore(level, corePos);
        if (core == null) {
            h.fail("could not convert shield-recharger test core");
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        CombatWalkerState combat = access.getCombatWalkerState();
        WalkerEquipmentSlot slot = WalkerEquipmentSlot.SMALL_SHIELD_RECHARGER;
        if (!WalkerEquipmentTestSupport.install(level, core, access, slot)) {
            h.fail("could not install small shield recharger");
            return;
        }
        WalkerEquipmentState equipment = access.getEquipmentState();
        BlockPos equipmentPos = equipment.position(slot);
        if (equipmentPos == null) {
            h.fail("small shield recharger position missing");
            return;
        }
        BlockPos signalPos = equipmentPos.above();
        combat.hurt(combat.maxShield() - 4.0D); // shield 4, armor full

        // No redstone signal: no new cycle, no energy, no cooldown.
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.shield(), 4.0D) || !close(combat.capacitance(), 10.0D)
                || equipment.cooldownTicks(slot) != 0) {
            h.fail("unpowered shield recharger changed stats or started a cooldown");
            return;
        }

        level.setBlockAndUpdate(signalPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
        ArmamentCoordinator.tick(core);
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.shield(), 6.0D) || !close(combat.capacitance(), 8.0D)
                || equipment.cooldownTicks(slot) != 40
                || !close(combat.cpu(), 5.0D) || !close(combat.powerGrid(), 2.0D)) {
            h.fail("powered small shield recharger expected shield 6, energy 8, cooldown 40, load 5/2; got shield="
                    + combat.shield() + " energy=" + combat.capacitance() + " cooldown="
                    + equipment.cooldownTicks(slot) + " load=" + combat.cpu() + "/" + combat.powerGrid());
            return;
        }

        // One tick later the cooldown is counting, not reset.
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.shield(), 6.0D) || !close(combat.capacitance(), 8.0D)
                || equipment.cooldownTicks(slot) != 39) {
            h.fail("small shield recharger did not enter its cooldown: cooldown="
                    + equipment.cooldownTicks(slot));
            return;
        }

        // Cutting the signal keeps the cooldown advancing.
        level.setBlockAndUpdate(signalPos, Blocks.AIR.defaultBlockState());
        WalkerHealthEquipmentRuntime.tick(core);
        if (equipment.cooldownTicks(slot) != 38) {
            h.fail("cutting redstone reset the shield cooldown instead of finishing it: cooldown="
                    + equipment.cooldownTicks(slot));
            return;
        }

        // Re-powering during that cooldown cannot buy an early second heal.
        combat.hurt(4.0D); // shield 2, armor untouched
        level.setBlockAndUpdate(signalPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.shield(), 2.0D) || !close(combat.capacitance(), 8.0D)
                || equipment.cooldownTicks(slot) != 37) {
            h.fail("re-powering during shield cooldown healed early: shield=" + combat.shield()
                    + " energy=" + combat.capacitance() + " cooldown=" + equipment.cooldownTicks(slot));
            return;
        }
        for (int i = 0; i < 36; i++) {
            WalkerHealthEquipmentRuntime.tick(core);
        }
        if (!close(combat.shield(), 2.0D) || !close(combat.capacitance(), 8.0D)
                || equipment.cooldownTicks(slot) != 1) {
            h.fail("shield recharger did not hold off until the original cooldown ended: shield="
                    + combat.shield() + " energy=" + combat.capacitance()
                    + " cooldown=" + equipment.cooldownTicks(slot));
            return;
        }
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.shield(), 4.0D) || !close(combat.capacitance(), 6.0D)
                || equipment.cooldownTicks(slot) != 40) {
            h.fail("shield recharger did not start the next paid cycle when cooldown ended powered: shield="
                    + combat.shield() + " energy=" + combat.capacitance()
                    + " cooldown=" + equipment.cooldownTicks(slot));
            return;
        }

        // Losing the signal for this whole cooldown lets it finish to zero,
        // but starts no further shield activation while unpowered.
        level.setBlockAndUpdate(signalPos, Blocks.AIR.defaultBlockState());
        for (int i = 0; i < 39; i++) {
            WalkerHealthEquipmentRuntime.tick(core);
        }
        if (equipment.cooldownTicks(slot) != 1) {
            h.fail("unpowered shield cooldown did not reach its final tick: "
                    + equipment.cooldownTicks(slot));
            return;
        }
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.shield(), 4.0D) || !close(combat.capacitance(), 6.0D)
                || equipment.cooldownTicks(slot) != 0) {
            h.fail("shield cooldown completion without redstone changed stats or started a new cycle: shield="
                    + combat.shield() + " energy=" + combat.capacitance()
                    + " cooldown=" + equipment.cooldownTicks(slot));
            return;
        }
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.shield(), 4.0D) || !close(combat.capacitance(), 6.0D)
                || equipment.cooldownTicks(slot) != 0) {
            h.fail("idle unpowered shield recharger should remain idle");
            return;
        }

        // A full shield still pays and starts a fresh cooldown once the old
        // cooldown has finished and power is present.
        combat.addShield(combat.maxShield()); // clamp back to full
        level.setBlockAndUpdate(signalPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.shield(), combat.maxShield()) || !close(combat.capacitance(), 4.0D)
                || equipment.cooldownTicks(slot) != 40) {
            h.fail("full-shield cycle at ready state did not pay and enter cooldown: shield="
                    + combat.shield() + " energy=" + combat.capacitance()
                    + " cooldown=" + equipment.cooldownTicks(slot));
            return;
        }
        ArmamentCoordinator.release(core);
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "walker_health_equipment", timeoutTicks = 100)
    public static void signalLossStillCompletesArmorRepairThenStopsNextCycle(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = newCore(level, corePos);
        if (core == null) {
            h.fail("could not convert armor-repairer test core");
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        CombatWalkerState combat = access.getCombatWalkerState();
        WalkerEquipmentSlot slot = WalkerEquipmentSlot.SMALL_ARMOR_REPAIRER;
        if (!WalkerEquipmentTestSupport.install(level, core, access, slot)) {
            h.fail("could not install small armor repairer");
            return;
        }
        WalkerEquipmentState equipment = access.getEquipmentState();
        BlockPos equipmentPos = equipment.position(slot);
        if (equipmentPos == null) {
            h.fail("small armor repairer position missing");
            return;
        }
        BlockPos signalPos = equipmentPos.above();
        combat.hurt(combat.maxShield() + combat.maxArmor() - 1.0D); // leave one armor point

        // Unpowered at idle: no new cycle.
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.armor(), 1.0D) || !close(combat.capacitance(), 10.0D)
                || equipment.cooldownTicks(slot) != 0) {
            h.fail("unpowered armor repairer changed stats or started a cooldown");
            return;
        }

        level.setBlockAndUpdate(signalPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
        ArmamentCoordinator.tick(core);
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.armor(), 1.0D) || !close(combat.capacitance(), 8.0D)
                || equipment.cooldownTicks(slot) != 40
                || !close(combat.cpu(), 2.0D) || !close(combat.powerGrid(), 5.0D)) {
            h.fail("powered armor repairer must pay 2 energy upfront and start a two-second windup: "
                    + "armor=" + combat.armor() + " energy=" + combat.capacitance()
                    + " cooldown=" + equipment.cooldownTicks(slot)
                    + " load=" + combat.cpu() + "/" + combat.powerGrid());
            return;
        }

        for (int i = 0; i < 10; i++) {
            WalkerHealthEquipmentRuntime.tick(core);
        }
        if (equipment.cooldownTicks(slot) != 30) {
            h.fail("armor windup did not count down to 30 while powered: "
                    + equipment.cooldownTicks(slot));
            return;
        }

        // The signal dies mid-windup; cooldown still advances.
        level.setBlockAndUpdate(signalPos, Blocks.AIR.defaultBlockState());
        for (int i = 0; i < 29; i++) {
            WalkerHealthEquipmentRuntime.tick(core);
        }
        if (equipment.cooldownTicks(slot) != 1 || !close(combat.armor(), 1.0D)
                || !close(combat.capacitance(), 8.0D)) {
            h.fail("signal loss paused or charged the armor windup: cooldown="
                    + equipment.cooldownTicks(slot) + " armor=" + combat.armor()
                    + " energy=" + combat.capacitance());
            return;
        }

        // That already-started repair completes even with redstone still off.
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.armor(), 3.0D) || !close(combat.capacitance(), 8.0D)
                || equipment.cooldownTicks(slot) != 0) {
            h.fail("armor repair in its windup did not complete without redstone: armor="
                    + combat.armor() + " energy=" + combat.capacitance()
                    + " cooldown=" + equipment.cooldownTicks(slot));
            return;
        }
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.armor(), 3.0D) || !close(combat.capacitance(), 8.0D)
                || equipment.cooldownTicks(slot) != 0) {
            h.fail("unpowered armor repairer started another cycle after completing the first");
            return;
        }

        // Power returns: a new 40-tick windup starts and pays 2 energy upfront
        // with no immediate repair.
        level.setBlockAndUpdate(signalPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.armor(), 3.0D) || !close(combat.capacitance(), 6.0D)
                || equipment.cooldownTicks(slot) != 40) {
            h.fail("re-powered armor repairer did not start a fresh windup: armor="
                    + combat.armor() + " energy=" + combat.capacitance()
                    + " cooldown=" + equipment.cooldownTicks(slot));
            return;
        }
        for (int i = 0; i < 39; i++) {
            WalkerHealthEquipmentRuntime.tick(core);
        }
        if (!close(combat.armor(), 3.0D) || !close(combat.capacitance(), 6.0D)
                || equipment.cooldownTicks(slot) != 1) {
            h.fail("second armor windup completed early or started another cycle: armor="
                    + combat.armor() + " energy=" + combat.capacitance()
                    + " cooldown=" + equipment.cooldownTicks(slot));
            return;
        }
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.armor(), 5.0D) || !close(combat.capacitance(), 4.0D)
                || equipment.cooldownTicks(slot) != 40) {
            h.fail("powered armor repairer did not complete its second cycle: armor="
                    + combat.armor() + " energy=" + combat.capacitance()
                    + " cooldown=" + equipment.cooldownTicks(slot));
            return;
        }

        // The next cycle has already started while powered. Cutting power now
        // still lets that cycle finish its repair, then stops further cycles.
        level.setBlockAndUpdate(signalPos, Blocks.AIR.defaultBlockState());
        for (int i = 0; i < 39; i++) {
            WalkerHealthEquipmentRuntime.tick(core);
        }
        if (!close(combat.armor(), 5.0D) || !close(combat.capacitance(), 4.0D)
                || equipment.cooldownTicks(slot) != 1) {
            h.fail("ongoing armor repair cycle did not advance after signal loss: armor="
                    + combat.armor() + " energy=" + combat.capacitance()
                    + " cooldown=" + equipment.cooldownTicks(slot));
            return;
        }
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.armor(), 7.0D) || !close(combat.capacitance(), 4.0D)
                || equipment.cooldownTicks(slot) != 0) {
            h.fail("armor repair cycle did not finish after signal loss or started a new one: armor="
                    + combat.armor() + " energy=" + combat.capacitance()
                    + " cooldown=" + equipment.cooldownTicks(slot));
            return;
        }
        ArmamentCoordinator.release(core);
        h.succeed();
    }

    private static boolean close(double actual, double expected) {
        return Math.abs(actual - expected) < EPS;
    }
}
