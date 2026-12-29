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
public final class WalkerAmplifierGameTests {
    private static final double EPS = 1.0E-9D;
    private static final WalkerEquipmentSlot[] AMPLIFIER_SLOTS = {
            WalkerEquipmentSlot.ADAPTIVE_SHIELD_AMPLIFIER,
            WalkerEquipmentSlot.REACTIVE_ARMOR_AMPLIFIER,
            WalkerEquipmentSlot.SELF_TUNING_SHIELD_MASK,
            WalkerEquipmentSlot.VOLTAGE_NANOFILM
    };
    private static final WalkerEquipmentSlot ACTIVE_SHIELD = WalkerEquipmentSlot.ADAPTIVE_SHIELD_AMPLIFIER;
    private static final WalkerEquipmentSlot ACTIVE_ARMOR = WalkerEquipmentSlot.REACTIVE_ARMOR_AMPLIFIER;
    private static final WalkerEquipmentSlot PASSIVE_SHIELD = WalkerEquipmentSlot.SELF_TUNING_SHIELD_MASK;
    private static final WalkerEquipmentSlot PASSIVE_ARMOR = WalkerEquipmentSlot.VOLTAGE_NANOFILM;

    private WalkerAmplifierGameTests() {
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
        return access.convertToCombatWalker() ? core : null;
    }

    @GameTest(template = "chair_test", batch = "walker_amplifiers", timeoutTicks = 100)
    public static void amplifierBlocksBindReservePersistAndRelease(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = newCore(level, corePos);
        if (core == null) {
            h.fail("could not convert amplifier test core");
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        CombatWalkerState combat = access.getCombatWalkerState();
        WalkerEquipmentState equipment = access.getOrCreateEquipmentState();
        if (combat == null || equipment == null || !WalkerEquipmentRules.resolve(core).isEmpty()) {
            h.fail("fresh amplifier test walker must be empty with equipment state available");
            return;
        }

        double expectedCpu = 0.0D;
        double expectedGrid = 0.0D;
        for (WalkerEquipmentSlot slot : AMPLIFIER_SLOTS) {
            var block = WalkerEquipmentTestSupport.blockFor(slot);
            if (!(block instanceof CombatWalkerEquipmentBlock installedBlock)
                    || installedBlock.slot() != slot
                    || !(block.asItem() instanceof CombatWalkerEquipmentBlockItem item)
                    || item.slot() != slot) {
                h.fail("amplifier block/item registration mismatch for " + slot);
                return;
            }
            if (!WalkerEquipmentTestSupport.install(level, core, access, slot)) {
                h.fail("could not install amplifier block for " + slot);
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
                h.fail("amplifier did not bind or reserve its load for " + slot
                        + ": pos=" + pos + " load=" + snapshot.load());
                return;
            }

            BlockPos duplicatePos = corePos.above();
            level.setBlockAndUpdate(duplicatePos, block.defaultBlockState());
            WalkerEquipmentRules.bindPlaced(core, duplicatePos, slot);
            WalkerEquipmentRules.Snapshot duplicate = WalkerEquipmentRules.resolve(core);
            if (!pos.equals(equipment.position(slot))
                    || !close(duplicate.load().cpu(), expectedCpu)
                    || !close(duplicate.load().powerGrid(), expectedGrid)) {
                h.fail("duplicate amplifier stacked its load for " + slot + ": " + duplicate.load());
                return;
            }
            level.setBlockAndUpdate(duplicatePos, Blocks.AIR.defaultBlockState());
        }
        // 2+1+2+1 CPU and 1+1+1+1 PG.
        if (!close(expectedCpu, 6.0D) || !close(expectedGrid, 4.0D)) {
            h.fail("four amplifier blocks must total 6 CPU / 4 PG: "
                    + expectedCpu + " / " + expectedGrid);
            return;
        }
        // The coordinator reserves equipment load before any weapon station.
        ArmamentCoordinator.tick(core);
        if (!close(combat.cpu(), 6.0D) || !close(combat.powerGrid(), 4.0D)) {
            h.fail("amplifier load was not reserved on the walker: "
                    + combat.cpu() + "/" + combat.powerGrid());
            return;
        }

        // Every amplifier block item refuses plain ground.
        BlockPos groundPos = h.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(groundPos, Blocks.STONE.defaultBlockState());
        Player player = h.makeMockPlayer(GameType.SURVIVAL);
        for (WalkerEquipmentSlot slot : AMPLIFIER_SLOTS) {
            ItemStack stack = new ItemStack(WalkerEquipmentTestSupport.blockFor(slot).asItem());
            InteractionResult result = ((CombatWalkerEquipmentBlockItem) stack.getItem()).useOn(
                    new UseOnContext(level, player, InteractionHand.MAIN_HAND, stack,
                            new BlockHitResult(Vec3.atCenterOf(groundPos), Direction.UP, groundPos, false)));
            if (result != InteractionResult.FAIL || !level.getBlockState(groundPos.above()).isAir()) {
                h.fail("amplifier item was placeable off a combat walker for " + slot
                        + ": result=" + result);
                return;
            }
        }

        // Positions, active benefit timers and total load survive core NBT.
        equipment.setCooldownTicks(ACTIVE_SHIELD, 77);
        equipment.setCooldownTicks(ACTIVE_ARMOR, 100);
        CompoundTag tag = new CompoundTag();
        core.write(tag, level.registryAccess(), false);
        TestWalkerCore restored = new TestWalkerCore(corePos);
        restored.setLevel(level);
        restored.read(tag, level.registryAccess(), false);
        CombatWalkerAccess restoredAccess = (CombatWalkerAccess) (Object) restored;
        WalkerEquipmentRules.Snapshot restoredSnapshot = WalkerEquipmentRules.resolve(restored);
        if (restoredAccess.getEquipmentState() == null
                || restoredSnapshot.positions().size() != 4
                || !close(restoredSnapshot.load().cpu(), 6.0D)
                || !close(restoredSnapshot.load().powerGrid(), 4.0D)
                || restoredAccess.getEquipmentState().cooldownTicks(ACTIVE_SHIELD) != 77
                || restoredAccess.getEquipmentState().cooldownTicks(ACTIVE_ARMOR) != 100) {
            h.fail("amplifier positions/timers/load were not restored from core NBT: "
                    + restoredSnapshot.positions() + " load=" + restoredSnapshot.load());
            return;
        }

        for (WalkerEquipmentSlot slot : AMPLIFIER_SLOTS) {
            double cpuBefore = WalkerEquipmentRules.resolve(core).load().cpu();
            double gridBefore = WalkerEquipmentRules.resolve(core).load().powerGrid();
            WalkerEquipmentTestSupport.remove(level, core, access, slot);
            WalkerEquipmentRules.Snapshot after = WalkerEquipmentRules.resolve(core);
            if (after.has(slot) || equipment.position(slot) != null
                    || equipment.cooldownTicks(slot) != 0
                    || !close(after.load().cpu(), cpuBefore - slot.cpuLoad())
                    || !close(after.load().powerGrid(), gridBefore - slot.powerGridLoad())) {
                h.fail("removing " + slot + " did not release its own load and timer: " + after.load()
                        + " cooldown=" + equipment.cooldownTicks(slot));
                return;
            }
        }
        WalkerEquipmentRules.Snapshot empty = WalkerEquipmentRules.resolve(core);
        if (!empty.isEmpty() || !close(empty.load().cpu(), 0.0D)
                || !close(empty.load().powerGrid(), 0.0D)) {
            h.fail("removing all amplifiers did not clear the snapshot: " + empty);
            return;
        }
        ArmamentCoordinator.release(core);
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "walker_amplifiers", timeoutTicks = 300)
    public static void redstoneDrivesShieldAmplifierWindowThroughPowerLoss(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = newCore(level, corePos);
        if (core == null) {
            h.fail("could not convert shield-amplifier test core");
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        CombatWalkerState combat = access.getCombatWalkerState();
        WalkerEquipmentSlot slot = ACTIVE_SHIELD;
        if (!WalkerEquipmentTestSupport.install(level, core, access, slot)) {
            h.fail("could not install adaptive shield amplifier");
            return;
        }
        WalkerEquipmentState equipment = access.getEquipmentState();
        BlockPos equipmentPos = equipment.position(slot);
        if (equipmentPos == null) {
            h.fail("adaptive shield amplifier position missing");
            return;
        }
        BlockPos signalPos = equipmentPos.above();
        combat.setConstructionMode(false);

        // Leave exactly enough shield for one normal and two reduced hits.
        combat.hurt(combat.maxShield() - 10.0D);
        // No redstone: no payment, no window, no damage reduction.
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.capacitance(), 10.0D) || equipment.cooldownTicks(slot) != 0) {
            h.fail("unpowered shield amplifier started a cycle");
            return;
        }
        access.damageCombatWalker(4.0F);
        if (!close(combat.shield(), 6.0D) || !close(combat.armor(), combat.maxArmor())) {
            h.fail("unpowered shield amplifier reduced damage: shield=" + combat.shield());
            return;
        }

        // Power on: pays 2 energy, starts 100 tick window, shield hit is 25% smaller.
        level.setBlockAndUpdate(signalPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
        ArmamentCoordinator.tick(core);
        WalkerHealthEquipmentRuntime.tick(core);
        if (!close(combat.capacitance(), 8.0D) || equipment.cooldownTicks(slot) != 100
                || !close(combat.cpu(), 2.0D) || !close(combat.powerGrid(), 1.0D)) {
            h.fail("powered shield amplifier expected energy 8, cooldown 100, load 2/1; got energy="
                    + combat.capacitance() + " cooldown=" + equipment.cooldownTicks(slot)
                    + " load=" + combat.cpu() + "/" + combat.powerGrid());
            return;
        }
        access.damageCombatWalker(4.0F); // 4 * 0.75 = 3 from shield
        if (!close(combat.shield(), 3.0D) || !close(combat.armor(), combat.maxArmor())) {
            h.fail("powered shield amplifier did not reduce shield damage by 25%: shield="
                    + combat.shield() + " armor=" + combat.armor());
            return;
        }

        // Cut power: the paid window keeps running and keeps protecting.
        level.setBlockAndUpdate(signalPos, Blocks.AIR.defaultBlockState());
        WalkerHealthEquipmentRuntime.tick(core);
        if (equipment.cooldownTicks(slot) != 99 || !close(combat.capacitance(), 8.0D)) {
            h.fail("cutting redstone reset the shield amplifier window: cooldown="
                    + equipment.cooldownTicks(slot) + " energy=" + combat.capacitance());
            return;
        }
        // Re-powering cannot restart or charge the running window.
        level.setBlockAndUpdate(signalPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
        WalkerHealthEquipmentRuntime.tick(core);
        if (equipment.cooldownTicks(slot) != 98 || !close(combat.capacitance(), 8.0D)) {
            h.fail("re-powering during the window retriggered the shield amplifier: cooldown="
                    + equipment.cooldownTicks(slot) + " energy=" + combat.capacitance());
            return;
        }
        for (int i = 0; i < 97; i++) {
            WalkerHealthEquipmentRuntime.tick(core);
        }
        if (equipment.cooldownTicks(slot) != 1 || !close(combat.capacitance(), 8.0D)) {
            h.fail("shield amplifier window did not count down to its final tick: cooldown="
                    + equipment.cooldownTicks(slot) + " energy=" + combat.capacitance());
            return;
        }
        // Still inside the window on its last tick.
        access.damageCombatWalker(4.0F); // shield 3 -> 0
        if (!close(combat.shield(), 0.0D) || !close(combat.armor(), combat.maxArmor())) {
            h.fail("shield amplifier protection ended before its window did: shield="
                    + combat.shield() + " armor=" + combat.armor());
            return;
        }
        // Window ends while still powered: renews immediately for another 2 energy.
        WalkerHealthEquipmentRuntime.tick(core);
        if (equipment.cooldownTicks(slot) != 100 || !close(combat.capacitance(), 6.0D)) {
            h.fail("powered shield amplifier did not renew at window end: cooldown="
                    + equipment.cooldownTicks(slot) + " energy=" + combat.capacitance());
            return;
        }

        // Now run the renewed window out entirely unpowered: it must not renew.
        level.setBlockAndUpdate(signalPos, Blocks.AIR.defaultBlockState());
        for (int i = 0; i < 100; i++) {
            WalkerHealthEquipmentRuntime.tick(core);
        }
        if (equipment.cooldownTicks(slot) != 0 || !close(combat.capacitance(), 6.0D)) {
            h.fail("unpowered shield amplifier renewed or charged after its window: cooldown="
                    + equipment.cooldownTicks(slot) + " energy=" + combat.capacitance());
            return;
        }
        // Window gone: armor now takes the whole hit after the empty shield.
        access.damageCombatWalker(4.0F);
        if (!close(combat.shield(), 0.0D) || !close(combat.armor(), combat.maxArmor() - 4.0D)) {
            h.fail("expired shield amplifier still reduced damage: shield="
                    + combat.shield() + " armor=" + combat.armor());
            return;
        }
        ArmamentCoordinator.release(core);
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "walker_amplifiers", timeoutTicks = 300)
    public static void activeAndPassiveAmplifiersStackMultiplicativelyOnRealDamage(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = newCore(level, corePos);
        if (core == null) {
            h.fail("could not convert stacking test core");
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        CombatWalkerState combat = access.getCombatWalkerState();
        for (WalkerEquipmentSlot slot : AMPLIFIER_SLOTS) {
            if (!WalkerEquipmentTestSupport.install(level, core, access, slot)) {
                h.fail("could not install amplifier " + slot);
                return;
            }
        }
        WalkerEquipmentState equipment = access.getEquipmentState();
        BlockPos activeShieldPos = equipment.position(ACTIVE_SHIELD);
        BlockPos activeArmorPos = equipment.position(ACTIVE_ARMOR);
        if (activeShieldPos == null || activeArmorPos == null) {
            h.fail("active amplifier positions missing");
            return;
        }
        // Power only the two redstone-triggered amplifiers.
        level.setBlockAndUpdate(activeShieldPos.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(activeArmorPos.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        ArmamentCoordinator.tick(core);
        WalkerHealthEquipmentRuntime.tick(core);
        if (equipment.cooldownTicks(ACTIVE_SHIELD) != 100
                || equipment.cooldownTicks(ACTIVE_ARMOR) != 100
                || !close(combat.capacitance(), 6.0D)
                || !close(combat.cpu(), 6.0D) || !close(combat.powerGrid(), 4.0D)) {
            h.fail("both active amplifiers did not pay/start: cooldown="
                    + equipment.cooldownTicks(ACTIVE_SHIELD) + "/" + equipment.cooldownTicks(ACTIVE_ARMOR)
                    + " energy=" + combat.capacitance() + " load=" + combat.cpu() + "/" + combat.powerGrid());
            return;
        }
        combat.setConstructionMode(false);

        // Set up 10 shield directly so the second reduced hit reaches armor.
        combat.hurt(combat.maxShield() - 10.0D);
        // Shield: 8 damage * 0.75 * 0.90 = 5.4 -> shield 4.6, armor untouched.
        access.damageCombatWalker(8.0F);
        if (!close(combat.shield(), 4.6D) || !close(combat.armor(), combat.maxArmor())) {
            h.fail("shield active+passive multipliers did not combine to 0.675: shield="
                    + combat.shield() + " armor=" + combat.armor());
            return;
        }
        // Shield 4.6 vs 10*0.675 = 6.75 -> absorbs 4.6, overflow 2.15;
        // armor takes 2.15*0.675 = 1.45125, walker survives.
        access.damageCombatWalker(10.0F);
        double armorAfterOverflow = combat.maxArmor() - 1.45125D;
        if (!close(combat.shield(), 0.0D) || !close(combat.armor(), armorAfterOverflow)
                || combat.isDestroyed()) {
            h.fail("overflow did not apply the armor active+passive multiplier: shield="
                    + combat.shield() + " armor=" + combat.armor() + " destroyed=" + combat.isDestroyed());
            return;
        }

        // Let both active windows lapse unpowered. Only the passive 10%
        // reductions remain, and the spent capacitor is not recharged here.
        level.setBlockAndUpdate(activeShieldPos.above(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(activeArmorPos.above(), Blocks.AIR.defaultBlockState());
        for (int i = 0; i < 100; i++) {
            WalkerHealthEquipmentRuntime.tick(core);
        }
        if (equipment.cooldownTicks(ACTIVE_SHIELD) != 0
                || equipment.cooldownTicks(ACTIVE_ARMOR) != 0
                || !close(combat.capacitance(), 6.0D)) {
            h.fail("active windows did not lapse cleanly: cooldown="
                    + equipment.cooldownTicks(ACTIVE_SHIELD) + "/" + equipment.cooldownTicks(ACTIVE_ARMOR)
                    + " energy=" + combat.capacitance());
            return;
        }
        // Passive armor alone: 4 * 0.90 = 3.6 (shield empty).
        access.damageCombatWalker(4.0F);
        if (!close(combat.armor(), armorAfterOverflow - 3.6D) || !close(combat.shield(), 0.0D)) {
            h.fail("voltage nanofilm did not keep its passive 10% armor reduction: armor="
                    + combat.armor());
            return;
        }
        // Passive shield alone: refill shield, 4 * 0.90 = 3.6 -> shield 6.4.
        combat.addShield(10.0D);
        double armorBefore = combat.armor();
        access.damageCombatWalker(4.0F);
        if (!close(combat.shield(), 6.4D) || !close(combat.armor(), armorBefore)) {
            h.fail("self-tuning shield mask did not keep its passive 10% shield reduction: shield="
                    + combat.shield() + " armor=" + combat.armor());
            return;
        }
        ArmamentCoordinator.release(core);
        h.succeed();
    }

    private static boolean close(double actual, double expected) {
        return Math.abs(actual - expected) < EPS;
    }
}
