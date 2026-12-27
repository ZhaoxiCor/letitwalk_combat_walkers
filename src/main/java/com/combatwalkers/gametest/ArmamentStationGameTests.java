package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.ArmamentReadout;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.ExecutionStatus;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.armament.station.ArmamentStations;
import com.combatwalkers.armament.station.HandStationDiscoveryContext;
import com.combatwalkers.armament.station.TriggerTracker;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ArmamentStationGameTests {
    private static final double EPS = 1.0E-6D;

    private ArmamentStationGameTests() {
    }

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    @GameTest(template = "chair_test", batch = "armament_contract")
    public static void triggerModesDistinguishHoldPressToggleAndSafety(GameTestHelper h) {
        TriggerTracker tracker = new TriggerTracker();

        TriggerIntent idle = tracker.update(TriggerGroup.PRIMARY, false, true);
        if (idle.activeFor(ActivationMode.HOLD) || idle.activeFor(ActivationMode.PRESS)
                || idle.activeFor(ActivationMode.TOGGLE)) {
            h.fail("idle trigger unexpectedly active");
            return;
        }

        TriggerIntent down = tracker.update(TriggerGroup.PRIMARY, true, true);
        if (!down.pressed() || down.released() || !down.held() || !down.toggledOn()
                || !down.activeFor(ActivationMode.HOLD) || !down.activeFor(ActivationMode.PRESS)
                || !down.activeFor(ActivationMode.TOGGLE)) {
            h.fail("first authorized press must expose hold, press edge and toggled-on state");
            return;
        }

        TriggerIntent repeating = tracker.update(TriggerGroup.PRIMARY, true, true);
        if (repeating.pressed() || repeating.released() || !repeating.held()
                || !repeating.activeFor(ActivationMode.HOLD) || repeating.activeFor(ActivationMode.PRESS)
                || !repeating.activeFor(ActivationMode.TOGGLE)) {
            h.fail("held input must not repeat press edge or clear toggle latch");
            return;
        }

        TriggerIntent released = tracker.update(TriggerGroup.PRIMARY, false, true);
        if (!released.released() || released.pressed() || released.held()
                || released.activeFor(ActivationMode.HOLD) || released.activeFor(ActivationMode.PRESS)
                || !released.activeFor(ActivationMode.TOGGLE)) {
            h.fail("release must end hold/press but preserve toggle latch");
            return;
        }

        TriggerIntent secondPress = tracker.update(TriggerGroup.PRIMARY, true, true);
        if (!secondPress.pressed() || secondPress.toggledOn()
                || !secondPress.activeFor(ActivationMode.HOLD) || !secondPress.activeFor(ActivationMode.PRESS)
                || secondPress.activeFor(ActivationMode.TOGGLE)) {
            h.fail("second press must flip the toggle latch off while still holding");
            return;
        }
        tracker.update(TriggerGroup.PRIMARY, false, true);
        tracker.update(TriggerGroup.PRIMARY, true, true);

        TriggerIntent locked = tracker.update(TriggerGroup.PRIMARY, true, false);
        if (!locked.blockedBySafety() || locked.authorized() || locked.toggledOn()
                || locked.activeFor(ActivationMode.HOLD) || locked.activeFor(ActivationMode.PRESS)
                || locked.activeFor(ActivationMode.TOGGLE)) {
            h.fail("safety lock must suppress every activation mode and clear toggle latch");
            return;
        }

        TriggerIntent rearmed = tracker.update(TriggerGroup.PRIMARY, true, true);
        if (!rearmed.authorized() || !rearmed.activeFor(ActivationMode.HOLD)
                || rearmed.activeFor(ActivationMode.PRESS) || rearmed.activeFor(ActivationMode.TOGGLE)) {
            h.fail("re-arming while held may resume HOLD, but must not fabricate PRESS or TOGGLE");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "armament_contract")
    public static void handStationsExposeCapabilitiesThroughAdapters(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos gunHand = h.absolutePos(new BlockPos(2, 1, 1));
        BlockPos toolHand = h.absolutePos(new BlockPos(3, 1, 1));
        BlockPos emptyHand = h.absolutePos(new BlockPos(4, 1, 1));

        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (!access.convertToCombatWalker()) {
            h.fail("could not convert test walker");
            return;
        }
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (state == null) {
            h.fail("weapon state missing");
            return;
        }
        state.setWeapon(gunHand, new ItemStack(ModRegistry.TRAINING_SMG.get()));

        ResourceLocation boreheadId = ResourceLocation.fromNamespaceAndPath("offroad", "borehead_bearing");
        if (!BuiltInRegistries.BLOCK.containsKey(boreheadId)) {
            h.fail("Offroad borehead bearing missing from test runtime");
            return;
        }
        Block borehead = BuiltInRegistries.BLOCK.get(boreheadId);
        level.setBlock(toolHand, borehead.defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.DOWN), 3);

        List<WeaponStation> guns = ArmamentStations.resolveHand(new HandStationDiscoveryContext(
                level, core, access, state, WalkerWeaponSystem.HAND_LEFT, gunHand));
        if (guns.size() != 1) {
            h.fail("training firearm should resolve to exactly one logical station");
            return;
        }
        WeaponStation gun = guns.get(0);
        if (!gun.descriptor().id().equals(StationId.HAND_LEFT)
                || !gun.descriptor().driverId().equals(ModRegistry.id("training_firearm"))
                || gun.descriptor().triggerGroup() != TriggerGroup.PRIMARY
                || gun.descriptor().activationMode() != ActivationMode.HOLD
                || !gun.descriptor().usesAmmunition()) {
            h.fail("training firearm descriptor mismatch: " + gun.descriptor());
            return;
        }

        List<WeaponStation> tools = ArmamentStations.resolveHand(new HandStationDiscoveryContext(
                level, core, access, state, WalkerWeaponSystem.HAND_RIGHT, toolHand));
        if (tools.size() != 1) {
            h.fail("borehead hand should resolve to exactly one tool station");
            return;
        }
        WeaponStation tool = tools.get(0);
        if (!tool.descriptor().id().equals(StationId.HAND_RIGHT)
                || !tool.descriptor().driverId().equals(ModRegistry.id("offroad_borehead_tool"))
                || tool.descriptor().triggerGroup() != TriggerGroup.SECONDARY
                || tool.descriptor().activationMode() != ActivationMode.HOLD
                || tool.descriptor().usesAmmunition()) {
            h.fail("borehead tool descriptor mismatch: " + tool.descriptor());
            return;
        }

        List<WeaponStation> empty = ArmamentStations.resolveHand(new HandStationDiscoveryContext(
                level, core, access, state, WalkerWeaponSystem.HAND_LEFT, emptyHand));
        if (!empty.isEmpty()) {
            h.fail("empty hand unexpectedly resolved stations: " + empty);
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "armament_contract")
    public static void coordinatorReturnsStructuredResultsBehindSafetyGate(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos handPos = h.absolutePos(new BlockPos(2, 1, 1));
        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (!access.convertToCombatWalker()) {
            h.fail("could not convert test walker");
            return;
        }
        CombatWalkerState combat = access.getCombatWalkerState();
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (combat == null || state == null) {
            h.fail("combat or weapon state missing");
            return;
        }
        state.setWeapon(handPos, new ItemStack(ModRegistry.TRAINING_SMG.get()));
        WalkerWeaponState.HandEntry entry = state.handEntry(handPos);
        if (entry == null) {
            h.fail("weapon entry missing");
            return;
        }
        entry.setMagazine(30);

        access.setFireHeld(true, false, 0L);
        ExecutionResult locked = ArmamentCoordinator.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, handPos, 0L);
        if (locked.status() != ExecutionStatus.BLOCKED
                || locked.reason() != ExecutionReason.SAFETY_LOCKED
                || entry.magazine() != 30 || Math.abs(combat.capacitance() - 10.0D) > EPS
                || Math.abs(combat.heat()) > EPS) {
            h.fail("safety-locked tick must report BLOCKED/SAFETY_LOCKED without changing resources: "
                    + locked);
            return;
        }

        access.setFireControlArmed(true);
        access.setFireHeld(true, false, 1L);
        ExecutionResult fired = ArmamentCoordinator.tickHand(level, core, access, state,
                WalkerWeaponSystem.HAND_LEFT, handPos, 1L);
        if (fired.status() != ExecutionStatus.FIRED || fired.reason() != ExecutionReason.NONE
                || !fired.stateChanged() || entry.magazine() != 29 || entry.fireCooldown() != 3) {
            h.fail("authorized SMG tick must report FIRED and consume exactly one round: " + fired
                    + " mag=" + entry.magazine() + " cooldown=" + entry.fireCooldown());
            return;
        }
        if (Math.abs(combat.capacitance() - 9.925D) > EPS || Math.abs(combat.heat() - 0.075D) > EPS) {
            h.fail("structured SMG tick changed power/heat behavior: cap=" + combat.capacitance()
                    + " heat=" + combat.heat());
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "armament_contract")
    public static void triggerGroupsExposeTenBitContractAndAssignmentMapping(GameTestHelper h) {
        TriggerGroup[] groups = TriggerGroup.values();
        if (groups.length != 10 || TriggerGroup.PRIMARY.ordinal() != 0 || TriggerGroup.SECONDARY.ordinal() != 1) {
            h.fail("trigger groups must keep PRIMARY/SECONDARY as ordinals 0/1 and append exactly 8 groups");
            return;
        }
        if (TriggerGroup.ALL_MASK != 0x3FF || TriggerGroup.PRIMARY.bit() != 1 || TriggerGroup.SECONDARY.bit() != 2) {
            h.fail("10-bit trigger mask constants changed: ALL_MASK=" + TriggerGroup.ALL_MASK
                    + " primary=" + TriggerGroup.PRIMARY.bit() + " secondary=" + TriggerGroup.SECONDARY.bit());
            return;
        }
        TriggerGroup[] autos = {TriggerGroup.AUTONOMOUS_1, TriggerGroup.AUTONOMOUS_2,
                TriggerGroup.AUTONOMOUS_3, TriggerGroup.AUTONOMOUS_4};
        int[] autoBits = {4, 8, 16, 32};
        TriggerGroup[] fires = {TriggerGroup.FIRE_1, TriggerGroup.FIRE_2, TriggerGroup.FIRE_3, TriggerGroup.FIRE_4};
        int[] fireBits = {64, 128, 256, 512};
        // PRIMARY/SECONDARY keep bits 0/1; the appended auto/fire groups must cover the remaining bits.
        int seen = TriggerGroup.PRIMARY.bit() | TriggerGroup.SECONDARY.bit();
        for (int i = 0; i < autos.length; i++) {
            TriggerGroup auto = autos[i];
            if (auto.bit() != autoBits[i] || !auto.isAutoGroup() || auto.isFireGroup() || (seen & auto.bit()) != 0) {
                h.fail("autonomous group bit/classification mismatch: " + auto + " bit=" + auto.bit());
                return;
            }
            seen |= auto.bit();
            TriggerGroup fire = fires[i];
            if (fire.bit() != fireBits[i] || !fire.isFireGroup() || fire.isAutoGroup() || (seen & fire.bit()) != 0) {
                h.fail("fire group bit/classification mismatch: " + fire + " bit=" + fire.bit());
                return;
            }
            seen |= fire.bit();
        }
        if (seen != TriggerGroup.ALL_MASK
                || TriggerGroup.PRIMARY.isAutoGroup() || TriggerGroup.PRIMARY.isFireGroup()
                || TriggerGroup.SECONDARY.isAutoGroup() || TriggerGroup.SECONDARY.isFireGroup()) {
            h.fail("group bits must cover the low 10 bits exactly and PRIMARY/SECONDARY are neither kind");
            return;
        }
        if (!TriggerGroup.fromMask(0).isEmpty()
                || !TriggerGroup.fromMask(TriggerGroup.ALL_MASK).equals(List.of(groups))
                || !TriggerGroup.fromMask(-1).equals(List.of(groups))
                || !TriggerGroup.fromMask(0x7000).isEmpty()
                // Bit 3 is AUTONOMOUS_2 (autonomous groups occupy bits 2..5), bit 9 is FIRE_4.
                || !TriggerGroup.fromMask(1 | 8 | 512).equals(
                        List.of(TriggerGroup.PRIMARY, TriggerGroup.AUTONOMOUS_2, TriggerGroup.FIRE_4))) {
            h.fail("TriggerGroup.fromMask expansion mismatch: 1|8|512=" + TriggerGroup.fromMask(1 | 8 | 512));
            return;
        }
        if (FireAssignment.FOLLOW_LEFT.triggerGroup() != TriggerGroup.PRIMARY
                || FireAssignment.FOLLOW_LEFT.activationMode() != ActivationMode.HOLD
                || !FireAssignment.FOLLOW_LEFT.isFollow()
                || FireAssignment.FOLLOW_RIGHT.triggerGroup() != TriggerGroup.SECONDARY
                || FireAssignment.FOLLOW_RIGHT.activationMode() != ActivationMode.HOLD
                || !FireAssignment.FOLLOW_RIGHT.isFollow()) {
            h.fail("follow assignments must keep mapping to PRIMARY/SECONDARY HOLD");
            return;
        }
        for (int i = 0; i < 4; i++) {
            FireAssignment auto = FireAssignment.byWireId(10 + i);
            if (auto == null || auto.triggerGroup() != autos[i] || auto.activationMode() != ActivationMode.TOGGLE
                    || !auto.isAuto() || auto.isFireGroup() || !auto.isAllowedFor(CannonMountInfo.Family.AUTOCANNON)
                    || !auto.isAllowedFor(CannonMountInfo.Family.BIG_CANNON)) {
                h.fail("autonomous assignment mapping mismatch at index " + i + ": " + auto);
                return;
            }
            FireAssignment fire = FireAssignment.byWireId(20 + i);
            if (fire == null || fire.triggerGroup() != fires[i] || fire.activationMode() != ActivationMode.HOLD
                    || !fire.isFireGroup() || fire.isAuto() || fire.isAllowedFor(CannonMountInfo.Family.BIG_CANNON)
                    || !fire.isAllowedFor(CannonMountInfo.Family.AUTOCANNON)) {
                h.fail("fire group assignment mapping mismatch at index " + i + ": " + fire);
                return;
            }
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "armament_contract")
    public static void newTriggerGroupsHoldAndToggleSemantics(GameTestHelper h) {
        TriggerTracker tracker = new TriggerTracker();
        TriggerGroup auto = TriggerGroup.AUTONOMOUS_2;
        TriggerGroup otherAuto = TriggerGroup.AUTONOMOUS_3;
        TriggerGroup fire = TriggerGroup.FIRE_3;

        TriggerIntent autoIdle = tracker.update(auto, false, true);
        if (autoIdle.held() || autoIdle.toggledOn() || autoIdle.activeFor(ActivationMode.TOGGLE)) {
            h.fail("idle autonomous group must be inactive");
            return;
        }
        TriggerIntent autoOn = tracker.update(auto, true, true);
        if (!autoOn.pressed() || !autoOn.held() || !autoOn.toggledOn() || !autoOn.activeFor(ActivationMode.TOGGLE)) {
            h.fail("first authorized press of an autonomous group must latch it on: " + autoOn);
            return;
        }
        TriggerIntent autoRepeat = tracker.update(auto, true, true);
        if (autoRepeat.pressed() || !autoRepeat.held() || !autoRepeat.toggledOn()
                || !autoRepeat.activeFor(ActivationMode.TOGGLE)) {
            h.fail("holding an autonomous key must not toggle or clear the latch: " + autoRepeat);
            return;
        }
        TriggerIntent otherIdle = tracker.update(otherAuto, false, true);
        if (otherIdle.toggledOn() || otherIdle.activeFor(ActivationMode.TOGGLE)) {
            h.fail("pressing one autonomous group must not affect another group");
            return;
        }
        // Note: TriggerTracker keeps its generic rising-edge latch for every
        // group (old PRIMARY behaviour); a FIRE_n station is driven with HOLD and
        // therefore only follows the held bit, never the generic toggle latch.
        TriggerIntent fireDown = tracker.update(fire, true, true);
        if (!fireDown.pressed() || !fireDown.held() || !fireDown.authorized()
                || !fireDown.activeFor(ActivationMode.HOLD) || !fireDown.activeFor(ActivationMode.PRESS)) {
            h.fail("fire group press must expose HOLD and PRESS edges: " + fireDown);
            return;
        }
        TriggerIntent fireHeld = tracker.update(fire, true, true);
        if (fireHeld.pressed() || !fireHeld.held() || !fireHeld.activeFor(ActivationMode.HOLD)
                || fireHeld.activeFor(ActivationMode.PRESS)) {
            h.fail("held fire group must stay HOLD-active without repeating PRESS: " + fireHeld);
            return;
        }
        TriggerIntent autoUnaffected = tracker.update(auto, true, true);
        if (!autoUnaffected.toggledOn() || !autoUnaffected.activeFor(ActivationMode.TOGGLE)) {
            h.fail("fire group input must not disturb an autonomous latch");
            return;
        }
        TriggerIntent fireUp = tracker.update(fire, false, true);
        if (!fireUp.released() || fireUp.held() || fireUp.activeFor(ActivationMode.HOLD)) {
            h.fail("releasing a fire group key must stop HOLD immediately: " + fireUp);
            return;
        }
        TriggerIntent autoReleased = tracker.update(auto, false, true);
        if (!autoReleased.released() || autoReleased.held() || !autoReleased.toggledOn()
                || !autoReleased.activeFor(ActivationMode.TOGGLE)) {
            h.fail("releasing an autonomous key must keep its latch on: " + autoReleased);
            return;
        }
        TriggerIntent autoOff = tracker.update(auto, true, true);
        if (!autoOff.pressed() || autoOff.toggledOn() || autoOff.activeFor(ActivationMode.TOGGLE)) {
            h.fail("second press of an autonomous key must latch it off: " + autoOff);
            return;
        }
        for (TriggerGroup group : TriggerGroup.values()) {
            if (!group.isAutoGroup() && !group.isFireGroup()) {
                continue;
            }
            TriggerIntent intent = new TriggerTracker().update(group, true, true);
            if (!intent.pressed() || !intent.held() || !intent.authorized() || !intent.toggledOn()) {
                h.fail("new trigger group " + group + " has wrong fresh-press intent: " + intent);
                return;
            }
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "armament_contract")
    public static void safetyLockAndSuspensionPreserveHeldWithoutMisfire(GameTestHelper h) {
        TriggerTracker tracker = new TriggerTracker();
        TriggerGroup auto = TriggerGroup.AUTONOMOUS_1;
        if (!tracker.update(auto, true, true).toggledOn()) {
            h.fail("autonomous group did not latch on its initial press");
            return;
        }
        // Safety lock without an explicit reset: latch cleared, raw held kept.
        TriggerIntent locked = tracker.update(auto, true, false);
        if (!locked.blockedBySafety() || locked.authorized() || locked.toggledOn()
                || locked.activeFor(ActivationMode.TOGGLE)) {
            h.fail("safety lock must clear the autonomous latch and deny activation: " + locked);
            return;
        }
        TriggerIntent rearmed = tracker.update(auto, true, true);
        if (!rearmed.authorized() || !rearmed.held() || rearmed.pressed() || rearmed.toggledOn()
                || rearmed.activeFor(ActivationMode.TOGGLE)) {
            h.fail("re-arming while the key is still held must not fabricate a fresh toggle press: " + rearmed);
            return;
        }
        tracker.update(auto, false, true);
        TriggerIntent repressed = tracker.update(auto, true, true);
        if (!repressed.pressed() || !repressed.toggledOn()) {
            h.fail("releasing and pressing again after a safety lock must toggle the group on: " + repressed);
            return;
        }
        // Suspension (stale / regressed input): stop everything, clear latches, keep held.
        TriggerIntent suspended = tracker.updateSuspended(auto, true);
        if (suspended.held() || suspended.pressed() || suspended.released() || suspended.toggledOn()
                || suspended.authorized() || suspended.activeFor(ActivationMode.TOGGLE)
                || suspended.activeFor(ActivationMode.HOLD) || suspended.activeFor(ActivationMode.PRESS)) {
            h.fail("suspended input must return an all-idle unauthorized intent: " + suspended);
            return;
        }
        TriggerIntent suspendedAgain = tracker.updateSuspended(auto, false);
        if (suspendedAgain.held() || suspendedAgain.toggledOn() || suspendedAgain.authorized()) {
            h.fail("repeated suspension must stay idle: " + suspendedAgain);
            return;
        }
        TriggerIntent resumedHeld = tracker.update(auto, true, true);
        if (!resumedHeld.authorized() || !resumedHeld.held() || resumedHeld.pressed() || resumedHeld.released()
                || resumedHeld.toggledOn() || resumedHeld.activeFor(ActivationMode.TOGGLE)) {
            h.fail("resuming fresh input while the old key is still down must not re-latch autonomous fire: "
                    + resumedHeld);
            return;
        }
        TriggerIntent released = tracker.update(auto, false, true);
        if (!released.released() || released.toggledOn()) {
            h.fail("release after suspension must stay off: " + released);
            return;
        }
        TriggerIntent pressedAgain = tracker.update(auto, true, true);
        if (!pressedAgain.pressed() || !pressedAgain.toggledOn()
                || !pressedAgain.activeFor(ActivationMode.TOGGLE)) {
            h.fail("a fresh press after releasing must toggle the autonomous group on again: " + pressedAgain);
            return;
        }
        // Held fire group: suspension stops it; the still-held key resumes HOLD without a new press edge.
        TriggerGroup fire = TriggerGroup.FIRE_2;
        if (!tracker.update(fire, true, true).activeFor(ActivationMode.HOLD)) {
            h.fail("held fire group was not active");
            return;
        }
        TriggerIntent fireSuspended = tracker.updateSuspended(fire, true);
        if (fireSuspended.held() || fireSuspended.authorized() || fireSuspended.activeFor(ActivationMode.HOLD)) {
            h.fail("suspended fire group must stop firing: " + fireSuspended);
            return;
        }
        TriggerIntent fireResumed = tracker.update(fire, true, true);
        if (!fireResumed.authorized() || !fireResumed.held() || fireResumed.pressed()
                || !fireResumed.activeFor(ActivationMode.HOLD)) {
            h.fail("resumed fresh input should resume a still-held HOLD group without a new press edge: "
                    + fireResumed);
            return;
        }
        // clearLatches keeps the raw held state, reset forgets it.
        TriggerTracker latches = new TriggerTracker();
        TriggerGroup auto4 = TriggerGroup.AUTONOMOUS_4;
        if (!latches.update(auto4, true, true).toggledOn()) {
            h.fail("autonomous 4 did not latch on");
            return;
        }
        latches.clearLatches();
        TriggerIntent afterClear = latches.update(auto4, true, true);
        if (!afterClear.held() || afterClear.pressed() || afterClear.toggledOn()
                || afterClear.activeFor(ActivationMode.TOGGLE) || !afterClear.authorized()) {
            h.fail("clearLatches must drop only the latch and keep raw held: " + afterClear);
            return;
        }
        latches.update(auto4, false, true);
        if (!latches.update(auto4, true, true).toggledOn()) {
            h.fail("release + press after clearLatches must toggle on again");
            return;
        }
        latches.reset();
        TriggerIntent afterReset = latches.update(auto4, true, true);
        // reset() forgets the raw held state but not the toggle polarity: the next held packet is a genuinely
        // new press of a fresh toggle group, so it latches the autonomous group ON.
        if (!afterReset.pressed() || !afterReset.held() || !afterReset.toggledOn()
                || !afterReset.activeFor(ActivationMode.TOGGLE)) {
            h.fail("reset must forget raw held so the next held packet is a fresh press that latches the group on: "
                    + afterReset);
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "armament_contract")
    public static void transientTriggerMaskBacksLegacyButtonsAndResets(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(1, 1, 1));
        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (!access.convertToCombatWalker()) {
            h.fail("could not convert test walker");
            return;
        }
        long now = level.getGameTime();
        if (access.pilotTriggerMask(now) != 0 || access.getPilotTriggerMask(now) != 0
                || !access.hasFreshPilotTriggerInput(now) || access.getArmamentReadout() != null) {
            h.fail("fresh walker must start with neutral zero input and no readout");
            return;
        }
        access.setPilotTriggerMask(0x7FF | (1 << 15), now);
        if (access.pilotTriggerMask(now) != 0x3FF || access.getPilotTriggerMask(now) != 0x3FF) {
            h.fail("mask must keep only the low 10 bits: " + access.pilotTriggerMask(now));
            return;
        }
        if (access.pilotTriggerMask(now + 10) != 0x3FF || access.pilotTriggerMask(now + 11) != 0
                || !access.hasFreshPilotTriggerInput(now + 10) || access.hasFreshPilotTriggerInput(now + 11)
                || access.pilotTriggerMask(now - 1) != 0 || access.hasFreshPilotTriggerInput(now - 1)) {
            h.fail("freshness window must accept 0..10 ticks and reject timeouts/time regression");
            return;
        }
        int rev0 = access.triggerResetRevision();
        access.clearFireHeld();
        if (access.pilotTriggerMask(now) != 0 || access.isFireHeld(false, now) || access.isFireHeld(true, now)
                || access.triggerResetRevision() != rev0 + 1) {
            h.fail("clearFireHeld must zero the whole mask and bump the reset revision");
            return;
        }
        // Legacy fire buttons update only the low two bits and preserve group bits.
        access.setPilotTriggerMask(0x3FC, now);
        access.setFireHeld(true, false, now);
        if (access.pilotTriggerMask(now) != 0x3FD || !access.isFireHeld(false, now)
                || access.isFireHeld(true, now)) {
            h.fail("legacy left fire must map to PRIMARY and keep high bits: "
                    + Integer.toHexString(access.pilotTriggerMask(now)));
            return;
        }
        if (access.pilotTriggerMask(now + 11) != 0 || access.isFireHeld(false, now + 11)) {
            h.fail("legacy fire reads must expire with the shared timeout");
            return;
        }
        access.setFireHeld(false, true, now);
        if (access.pilotTriggerMask(now) != 0x3FE || access.isFireHeld(false, now)
                || !access.isFireHeld(true, now)) {
            h.fail("legacy right fire must map to SECONDARY and keep high bits: "
                    + Integer.toHexString(access.pilotTriggerMask(now)));
            return;
        }
        access.setFireControlArmed(true);
        access.setPilotTriggerMask(0x3FF, now);
        int beforeRelease = access.triggerResetRevision();
        access.clearPilotTriggers();
        long clearedAt = level.getGameTime();
        if (access.pilotTriggerMask(clearedAt) != 0 || !access.hasFreshPilotTriggerInput(clearedAt)
                || access.triggerResetRevision() != beforeRelease + 1 || !access.isFireControlArmed()) {
            h.fail("clearPilotTriggers must record a fresh zero input and bump the revision");
            return;
        }
        access.setPilotTriggerMask(0x3FF, now);
        int beforeReset = access.triggerResetRevision();
        access.resetPilotTriggers();
        if (access.pilotTriggerMask(now) != 0 || access.triggerResetRevision() != beforeReset + 1
                || !access.isFireControlArmed()) {
            h.fail("resetPilotTriggers must zero the mask, bump the revision and keep arming state");
            return;
        }
        int expected = TriggerGroup.PRIMARY.bit() | TriggerGroup.AUTONOMOUS_4.bit() | TriggerGroup.FIRE_4.bit();
        access.setPilotTriggerMask(expected, level.getGameTime());
        if (access.pilotTriggerMask(level.getGameTime()) != expected) {
            h.fail("fresh input after resetPilotTriggers must be accepted");
            return;
        }
        StationReadout station = new StationReadout("cbc_mount:1", "hud.test.cannon",
                List.of("4"), TriggerGroup.AUTONOMOUS_4, ActivationMode.TOGGLE, false);
        ArmamentReadout readout = new ArmamentReadout(List.of(station));
        access.setArmamentReadout(readout);
        if (!readout.equals(access.getArmamentReadout())) {
            h.fail("armament readout was not stored transiently");
            return;
        }
        access.clearArmamentReadout();
        if (access.getArmamentReadout() != null) {
            h.fail("clearArmamentReadout did not clear the snapshot");
            return;
        }
        int beforeDisarm = access.triggerResetRevision();
        access.setPilotTriggerMask(0x3FF, level.getGameTime());
        access.setFireControlArmed(false);
        if (access.isFireControlArmed() || access.pilotTriggerMask(level.getGameTime()) != 0
                || access.isFireHeld(false, level.getGameTime()) || access.isFireHeld(true, level.getGameTime())
                || access.triggerResetRevision() <= beforeDisarm) {
            h.fail("disarming fire control must clear all trigger bits and bump the reset revision");
            return;
        }
        h.succeed();
    }
}
