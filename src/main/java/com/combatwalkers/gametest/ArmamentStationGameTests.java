package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.ExecutionStatus;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.armament.station.ArmamentStations;
import com.combatwalkers.armament.station.HandStationDiscoveryContext;
import com.combatwalkers.armament.station.TriggerTracker;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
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
}
