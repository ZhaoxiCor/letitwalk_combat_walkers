package com.combatwalkers.armament.runtime;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.ArmamentReadout;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.StationDescriptor;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.StationTickContext;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.WalkerWeaponState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * S1 focused tests for the unified trigger pipeline (PLAN 6.1): the production
 * coordinator runtime is driven with recording stations bound to the new
 * trigger groups, exercising fresh input, heartbeat latches, expiry
 * suspension, explicit reset revisions, safety disarm and readout publishing.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TriggerPipelineGameTests {
    private TriggerPipelineGameTests() {
    }

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    /** Station double that records the last trigger intent it received. */
    private static final class RecordingStation implements WeaponStation {
        private final StationDescriptor descriptor;
        @Nullable
        private final StationReadout readout;
        private TriggerIntent lastTrigger;
        private int ticks;

        RecordingStation(String id, String driverId, TriggerGroup group, ActivationMode mode,
                         @Nullable StationReadout readout) {
            this.descriptor = new StationDescriptor(new StationId(id),
                    ResourceLocation.fromNamespaceAndPath(ModRegistry.MOD_ID, driverId), group, mode, false, false);
            this.readout = readout;
        }

        @Override
        public StationDescriptor descriptor() {
            return descriptor;
        }

        @Override
        public ExecutionResult tick(StationTickContext context, TriggerIntent trigger) {
            lastTrigger = trigger;
            ticks++;
            return ExecutionResult.active(false);
        }

        @Override
        @Nullable
        public StationReadout readout() {
            return readout;
        }
    }

    private static TestWalkerCore armedCore(GameTestHelper h, ServerLevel level) {
        BlockPos corePos = h.absolutePos(new BlockPos(1, 1, 1));
        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (!access.convertToCombatWalker() || access.getOrCreateWeaponState() == null
                || access.getCombatWalkerState() == null) {
            h.fail("could not prepare combat walker core for trigger pipeline test");
            return null;
        }
        access.setFireControlArmed(true);
        return core;
    }

    private static void tick(ArmamentCoordinator.Runtime runtime, ServerLevel level, TestWalkerCore core) {
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        WalkerWeaponState weapon = access.getWeaponState();
        runtime.tick(level, core, access, weapon, access.getCombatWalkerState());
    }

    @GameTest(template = "chair_test", batch = "armament_trigger")
    public static void autoLatchSurvivesHeartbeatsAndHoldGroupsFollowHeldMask(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        TestWalkerCore core = armedCore(h, level);
        if (core == null) {
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        long now = level.getGameTime();
        RecordingStation auto = new RecordingStation("test_auto", "driver_auto",
                TriggerGroup.AUTONOMOUS_2, ActivationMode.TOGGLE, null);
        RecordingStation fire = new RecordingStation("test_fire", "driver_fire",
                TriggerGroup.FIRE_3, ActivationMode.HOLD, null);
        AtomicReference<List<WeaponStation>> discovery = new AtomicReference<>(List.of(auto, fire));
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(
                ignored -> 1L, context -> discovery.get());

        // No input recorded yet: neutral zero, armed stations stay authorized to aim.
        tick(runtime, level, core);
        if (auto.lastTrigger == null || !auto.lastTrigger.authorized() || auto.lastTrigger.held()
                || auto.lastTrigger.toggledOn() || auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("neutral start must report authorized idle intent for the autonomous station: "
                    + auto.lastTrigger);
            return;
        }
        if (fire.lastTrigger == null || !fire.lastTrigger.authorized() || fire.lastTrigger.held()
                || fire.lastTrigger.activeFor(ActivationMode.HOLD)) {
            h.fail("neutral start must report authorized idle intent for the fire group station: "
                    + fire.lastTrigger);
            return;
        }

        access.setPilotTriggerMask(TriggerGroup.AUTONOMOUS_2.bit(), now);
        tick(runtime, level, core);
        if (!auto.lastTrigger.authorized() || !auto.lastTrigger.pressed() || !auto.lastTrigger.held()
                || !auto.lastTrigger.toggledOn() || !auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("rising edge on AUTONOMOUS_2 must latch the toggle station on: " + auto.lastTrigger);
            return;
        }
        if (fire.lastTrigger.held() || fire.lastTrigger.activeFor(ActivationMode.HOLD)) {
            h.fail("pressing AUTONOMOUS_2 must not activate the FIRE_3 station: " + fire.lastTrigger);
            return;
        }

        // Fresh zero heartbeat: releases held edges but keeps the autonomous latch.
        access.setPilotTriggerMask(0, now - 2);
        tick(runtime, level, core);
        if (!auto.lastTrigger.authorized() || !auto.lastTrigger.released() || auto.lastTrigger.held()
                || !auto.lastTrigger.toggledOn() || !auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("zero-mask heartbeat must release the key but keep the autonomous latch: " + auto.lastTrigger);
            return;
        }
        access.setPilotTriggerMask(0, now - 1);
        tick(runtime, level, core);
        if (auto.lastTrigger.pressed() || auto.lastTrigger.released() || auto.lastTrigger.held()
                || !auto.lastTrigger.toggledOn() || !auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("repeated zero-mask heartbeats must keep the autonomous latch on: " + auto.lastTrigger);
            return;
        }

        // FIRE_n is HOLD: active only while the bit is held in a fresh mask.
        access.setPilotTriggerMask(TriggerGroup.FIRE_3.bit(), now);
        tick(runtime, level, core);
        if (!fire.lastTrigger.authorized() || !fire.lastTrigger.pressed() || !fire.lastTrigger.held()
                || !fire.lastTrigger.activeFor(ActivationMode.HOLD)
                || !fire.lastTrigger.activeFor(ActivationMode.PRESS)) {
            h.fail("FIRE_3 press must be HOLD/PRESS-active on its rising edge: " + fire.lastTrigger);
            return;
        }
        if (!auto.lastTrigger.authorized() || !auto.lastTrigger.toggledOn() || auto.lastTrigger.held()) {
            h.fail("fire group input must not disturb the autonomous latch: " + auto.lastTrigger);
            return;
        }
        tick(runtime, level, core);
        if (!fire.lastTrigger.held() || fire.lastTrigger.pressed() || !fire.lastTrigger.activeFor(ActivationMode.HOLD)) {
            h.fail("still-held FIRE_3 must stay HOLD-active without repeating PRESS: " + fire.lastTrigger);
            return;
        }

        // Switch held key to AUTONOMOUS_2 again: FIRE_3 releases, auto toggles off.
        access.setPilotTriggerMask(TriggerGroup.AUTONOMOUS_2.bit(), now);
        tick(runtime, level, core);
        if (!fire.lastTrigger.released() || fire.lastTrigger.held()
                || fire.lastTrigger.activeFor(ActivationMode.HOLD)) {
            h.fail("dropping the FIRE_3 bit must stop HOLD immediately: " + fire.lastTrigger);
            return;
        }
        if (!auto.lastTrigger.pressed() || auto.lastTrigger.toggledOn()
                || auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("second fresh press of AUTONOMOUS_2 must toggle it off: " + auto.lastTrigger);
            return;
        }
        tick(runtime, level, core);
        if (auto.lastTrigger.pressed() || auto.lastTrigger.toggledOn() || !auto.lastTrigger.held()) {
            h.fail("holding the autonomous key must not repeatedly toggle: " + auto.lastTrigger);
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "armament_trigger")
    public static void expiredOrRegressedInputSuspendsAndPreservesHeldWithoutMisfire(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        TestWalkerCore core = armedCore(h, level);
        if (core == null) {
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        long now = level.getGameTime();
        RecordingStation auto = new RecordingStation("test_auto", "driver_auto",
                TriggerGroup.AUTONOMOUS_1, ActivationMode.TOGGLE, null);
        RecordingStation fire = new RecordingStation("test_fire", "driver_fire",
                TriggerGroup.FIRE_1, ActivationMode.HOLD, null);
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(
                ignored -> 1L, context -> List.of(auto, fire));

        access.setPilotTriggerMask(TriggerGroup.AUTONOMOUS_1.bit(), now);
        tick(runtime, level, core);
        if (!auto.lastTrigger.toggledOn() || !auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("AUTONOMOUS_1 press did not latch on: " + auto.lastTrigger);
            return;
        }
        tick(runtime, level, core);
        if (auto.lastTrigger.pressed() || !auto.lastTrigger.held() || !auto.lastTrigger.toggledOn()) {
            h.fail("still-held AUTONOMOUS_1 must stay latched without re-pressing: " + auto.lastTrigger);
            return;
        }

        // Last packet arrived 11 ticks ago: stale input suspends everything.
        access.setPilotTriggerMask(TriggerGroup.AUTONOMOUS_1.bit(), now - 11);
        tick(runtime, level, core);
        TriggerIntent suspendedAuto = auto.lastTrigger;
        if (suspendedAuto.authorized() || suspendedAuto.held() || suspendedAuto.pressed()
                || suspendedAuto.released() || suspendedAuto.toggledOn()
                || suspendedAuto.activeFor(ActivationMode.TOGGLE) || suspendedAuto.activeFor(ActivationMode.HOLD)) {
            h.fail("expired input must suspend and unlatch the autonomous station: " + suspendedAuto);
            return;
        }
        if (fire.lastTrigger.authorized() || fire.lastTrigger.held() || fire.lastTrigger.activeFor(ActivationMode.HOLD)) {
            h.fail("expired input must deny every station, including an idle HOLD group: " + fire.lastTrigger);
            return;
        }

        // Fresh input returns while the old key is still down: no new press edge.
        access.setPilotTriggerMask(TriggerGroup.AUTONOMOUS_1.bit(), now);
        tick(runtime, level, core);
        if (!auto.lastTrigger.authorized() || !auto.lastTrigger.held() || auto.lastTrigger.pressed()
                || auto.lastTrigger.released() || auto.lastTrigger.toggledOn()
                || auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("resuming fresh input with the old key still held must not re-latch autonomous fire: "
                    + auto.lastTrigger);
            return;
        }

        // A timestamp in the future is a regression and is suspended too.
        access.setPilotTriggerMask(TriggerGroup.AUTONOMOUS_1.bit(), now + 1);
        tick(runtime, level, core);
        if (auto.lastTrigger.authorized() || auto.lastTrigger.held() || auto.lastTrigger.toggledOn()
                || auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("regressed (future) input timestamp must be suspended: " + auto.lastTrigger);
            return;
        }

        // Release then press again recovers.
        access.setPilotTriggerMask(0, now);
        tick(runtime, level, core);
        if (!auto.lastTrigger.authorized() || !auto.lastTrigger.released() || auto.lastTrigger.toggledOn()) {
            h.fail("zero heartbeat after suspension must release the preserved held state: " + auto.lastTrigger);
            return;
        }
        access.setPilotTriggerMask(TriggerGroup.AUTONOMOUS_1.bit(), now);
        tick(runtime, level, core);
        if (!auto.lastTrigger.pressed() || !auto.lastTrigger.toggledOn()
                || !auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("explicit release + fresh press must toggle autonomous fire on again: " + auto.lastTrigger);
            return;
        }

        // FIRE_n HOLD group expires and resumes under the same rules.
        access.setPilotTriggerMask(TriggerGroup.FIRE_1.bit(), now);
        tick(runtime, level, core);
        if (!fire.lastTrigger.authorized() || !fire.lastTrigger.held()
                || !fire.lastTrigger.activeFor(ActivationMode.HOLD)) {
            h.fail("fresh FIRE_1 press must be HOLD-active: " + fire.lastTrigger);
            return;
        }
        if (!auto.lastTrigger.toggledOn() || auto.lastTrigger.held()) {
            h.fail("autonomous latch must hold while another group's key is used: " + auto.lastTrigger);
            return;
        }
        access.setPilotTriggerMask(TriggerGroup.FIRE_1.bit(), now - 11);
        tick(runtime, level, core);
        if (fire.lastTrigger.authorized() || fire.lastTrigger.held()
                || fire.lastTrigger.activeFor(ActivationMode.HOLD)) {
            h.fail("expired FIRE_1 input must stop HOLD fire: " + fire.lastTrigger);
            return;
        }
        access.setPilotTriggerMask(TriggerGroup.FIRE_1.bit(), now);
        tick(runtime, level, core);
        if (!fire.lastTrigger.authorized() || !fire.lastTrigger.held() || fire.lastTrigger.pressed()
                || !fire.lastTrigger.activeFor(ActivationMode.HOLD)) {
            h.fail("still-held FIRE_1 must resume HOLD after fresh input without a fabricated press edge: "
                    + fire.lastTrigger);
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "armament_trigger")
    public static void resetRevisionAndSafetyDisarmClearInputLatchesAndStopFire(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        TestWalkerCore core = armedCore(h, level);
        if (core == null) {
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        long now = level.getGameTime();
        RecordingStation primary = new RecordingStation("test_primary", "driver_primary",
                TriggerGroup.PRIMARY, ActivationMode.HOLD, null);
        RecordingStation secondary = new RecordingStation("test_secondary", "driver_secondary",
                TriggerGroup.SECONDARY, ActivationMode.HOLD, null);
        RecordingStation auto = new RecordingStation("test_auto", "driver_auto",
                TriggerGroup.AUTONOMOUS_3, ActivationMode.TOGGLE, null);
        RecordingStation fire = new RecordingStation("test_fire", "driver_fire",
                TriggerGroup.FIRE_4, ActivationMode.HOLD, null);
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(
                ignored -> 1L, context -> List.of(primary, secondary, auto, fire));

        // Legacy low-bit API still drives the original PRIMARY/SECONDARY groups.
        access.setFireHeld(true, false, now);
        tick(runtime, level, core);
        if (!primary.lastTrigger.authorized() || !primary.lastTrigger.pressed() || !primary.lastTrigger.held()
                || !primary.lastTrigger.activeFor(ActivationMode.HOLD) || secondary.lastTrigger.held()) {
            h.fail("legacy left fire button must drive PRIMARY HOLD only: primary=" + primary.lastTrigger
                    + " secondary=" + secondary.lastTrigger);
            return;
        }
        access.setFireHeld(false, true, now);
        tick(runtime, level, core);
        if (!primary.lastTrigger.released() || !primary.lastTrigger.authorized()
                || !secondary.lastTrigger.held() || !secondary.lastTrigger.activeFor(ActivationMode.HOLD)) {
            h.fail("legacy right fire button must drive SECONDARY HOLD and release PRIMARY: primary="
                    + primary.lastTrigger + " secondary=" + secondary.lastTrigger);
            return;
        }
        access.setFireHeld(false, false, now);
        tick(runtime, level, core);
        if (secondary.lastTrigger.held() || secondary.lastTrigger.activeFor(ActivationMode.HOLD)
                || !secondary.lastTrigger.authorized()) {
            h.fail("releasing the legacy buttons must stop fire without disarming: " + secondary.lastTrigger);
            return;
        }

        // Latch AUTONOMOUS_3 on while its key is held, then releaseAll.
        access.setPilotTriggerMask(TriggerGroup.AUTONOMOUS_3.bit(), now);
        tick(runtime, level, core);
        if (!auto.lastTrigger.pressed() || !auto.lastTrigger.toggledOn()
                || !auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("AUTONOMOUS_3 did not latch on: " + auto.lastTrigger);
            return;
        }
        access.clearPilotTriggers();
        tick(runtime, level, core);
        if (!auto.lastTrigger.authorized() || auto.lastTrigger.held() || auto.lastTrigger.pressed()
                || auto.lastTrigger.released() || auto.lastTrigger.toggledOn()
                || auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("clearPilotTriggers must release held keys and latch without fabricating edges: "
                    + auto.lastTrigger);
            return;
        }
        access.setPilotTriggerMask(TriggerGroup.AUTONOMOUS_3.bit(), now);
        tick(runtime, level, core);
        if (!auto.lastTrigger.pressed() || !auto.lastTrigger.toggledOn()) {
            h.fail("fresh press after clearPilotTriggers must toggle the group on again: " + auto.lastTrigger);
            return;
        }

        // Hard reset: drops held memory too so the next held packet is a fresh press.
        access.resetPilotTriggers();
        tick(runtime, level, core);
        if (!auto.lastTrigger.authorized() || auto.lastTrigger.held() || auto.lastTrigger.pressed()
                || auto.lastTrigger.released() || auto.lastTrigger.toggledOn()
                || auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("resetPilotTriggers must clear latch and held state without fabricated edges: "
                    + auto.lastTrigger);
            return;
        }
        access.setPilotTriggerMask(TriggerGroup.AUTONOMOUS_3.bit(), now);
        tick(runtime, level, core);
        if (!auto.lastTrigger.pressed() || !auto.lastTrigger.toggledOn()
                || !auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("fresh press after resetPilotTriggers must toggle on: " + auto.lastTrigger);
            return;
        }

        // Safety disarm: clears mask + latches, denies every station.
        access.setFireControlArmed(false);
        tick(runtime, level, core);
        if (auto.lastTrigger.authorized() || auto.lastTrigger.held() || auto.lastTrigger.toggledOn()
                || auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("disarming fire control must clear the autonomous latch and input: " + auto.lastTrigger);
            return;
        }
        if (primary.lastTrigger.authorized() || secondary.lastTrigger.authorized()
                || fire.lastTrigger.authorized() || fire.lastTrigger.activeFor(ActivationMode.HOLD)) {
            h.fail("disarmed walker must report every station unauthorized");
            return;
        }

        // Held input arriving while disarmed stays unauthorized and cannot latch.
        int heldWhileLocked = TriggerGroup.AUTONOMOUS_3.bit() | TriggerGroup.FIRE_4.bit()
                | TriggerGroup.PRIMARY.bit();
        access.setPilotTriggerMask(heldWhileLocked, now);
        tick(runtime, level, core);
        if (auto.lastTrigger.authorized() || auto.lastTrigger.toggledOn()
                || auto.lastTrigger.activeFor(ActivationMode.TOGGLE)
                || !auto.lastTrigger.held() || !auto.lastTrigger.pressed()) {
            h.fail("held input while disarmed must be tracked raw but never authorized or latched: "
                    + auto.lastTrigger);
            return;
        }
        if (fire.lastTrigger.authorized() || fire.lastTrigger.activeFor(ActivationMode.HOLD)
                || primary.lastTrigger.authorized() || primary.lastTrigger.activeFor(ActivationMode.HOLD)) {
            h.fail("no station may fire while disarmed");
            return;
        }

        // Re-arm while the same keys are still held: no fabricated TOGGLE press; HOLD resumes.
        access.setFireControlArmed(true);
        tick(runtime, level, core);
        if (!auto.lastTrigger.authorized() || !auto.lastTrigger.held() || auto.lastTrigger.pressed()
                || auto.lastTrigger.toggledOn() || auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("re-arming while the group key is held must not fabricate an autonomous toggle press: "
                    + auto.lastTrigger);
            return;
        }
        if (!fire.lastTrigger.authorized() || !fire.lastTrigger.held() || fire.lastTrigger.pressed()
                || !fire.lastTrigger.activeFor(ActivationMode.HOLD)) {
            h.fail("re-arming while held must resume FIRE_4 HOLD without a new press edge: "
                    + fire.lastTrigger);
            return;
        }
        if (!primary.lastTrigger.authorized() || !primary.lastTrigger.held() || primary.lastTrigger.pressed()
                || !primary.lastTrigger.activeFor(ActivationMode.HOLD)) {
            h.fail("re-arming while held must resume PRIMARY HOLD without a new press edge: "
                    + primary.lastTrigger);
            return;
        }
        access.setPilotTriggerMask(0, now);
        tick(runtime, level, core);
        access.setPilotTriggerMask(TriggerGroup.AUTONOMOUS_3.bit(), now);
        tick(runtime, level, core);
        if (!auto.lastTrigger.pressed() || !auto.lastTrigger.toggledOn()
                || !auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("release + fresh press after re-arming must toggle the autonomous group on: "
                    + auto.lastTrigger);
            return;
        }
        runtime.detachAll(core);
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "armament_trigger")
    public static void stationReconfigurationClearsLatchesAndReadoutTracksContributors(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        TestWalkerCore core = armedCore(h, level);
        if (core == null) {
            return;
        }
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        long now = level.getGameTime();
        StationReadout readoutFire = new StationReadout("test_fire", "hud.test.fire",
                List.of(), TriggerGroup.FIRE_2, ActivationMode.HOLD, false);
        StationReadout readoutAuto = new StationReadout("test_auto", "hud.test.auto",
                List.of(), TriggerGroup.AUTONOMOUS_4, ActivationMode.TOGGLE, false);
        RecordingStation primary = new RecordingStation("test_primary", "driver_primary",
                TriggerGroup.PRIMARY, ActivationMode.HOLD, null);
        RecordingStation auto = new RecordingStation("test_auto", "driver_auto_v1",
                TriggerGroup.AUTONOMOUS_4, ActivationMode.TOGGLE, readoutAuto);
        RecordingStation fire = new RecordingStation("test_fire", "driver_fire",
                TriggerGroup.FIRE_2, ActivationMode.HOLD, readoutFire);
        AtomicReference<List<WeaponStation>> discovery = new AtomicReference<>(List.of(fire, primary, auto));
        long[] revision = {1L};
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(
                ignored -> revision[0], context -> discovery.get());

        tick(runtime, level, core);
        ArmamentReadout readout = access.getArmamentReadout();
        if (readout == null || readout.stations().size() != 2
                || !readout.stations().get(0).equals(readoutAuto)
                || !readout.stations().get(1).equals(readoutFire)) {
            h.fail("readout must collect non-null station snapshots sorted by station key: " + readout);
            return;
        }
        if (!readout.followers(TriggerGroup.PRIMARY).isEmpty()
                || !readout.followers(TriggerGroup.SECONDARY).isEmpty()) {
            h.fail("group-bound stations must not appear as left/right followers");
            return;
        }

        access.setPilotTriggerMask(TriggerGroup.AUTONOMOUS_4.bit(), now);
        tick(runtime, level, core);
        if (!auto.lastTrigger.toggledOn() || !auto.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("AUTONOMOUS_4 did not latch on before reconfiguration: " + auto.lastTrigger);
            return;
        }

        // The mount is rebound to a new adapter instance (same station id and
        // group, different driver): the old latch must not carry over and the
        // still-held key must not fabricate a press on the new instance.
        StationReadout readoutAutoV2 = new StationReadout("test_auto", "hud.test.auto.v2",
                List.of(), TriggerGroup.AUTONOMOUS_4, ActivationMode.TOGGLE, false);
        RecordingStation replacement = new RecordingStation("test_auto", "driver_auto_v2",
                TriggerGroup.AUTONOMOUS_4, ActivationMode.TOGGLE, readoutAutoV2);
        discovery.set(List.of(fire, primary, replacement));
        revision[0]++;
        tick(runtime, level, core);
        if (replacement.ticks != 1) {
            h.fail("replacement station was not ticked after the lifecycle revision changed: ticks="
                    + replacement.ticks);
            return;
        }
        if (replacement.lastTrigger == null || !replacement.lastTrigger.authorized()
                || !replacement.lastTrigger.held() || replacement.lastTrigger.pressed()
                || replacement.lastTrigger.toggledOn()
                || replacement.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("rebound station must not inherit the latch or see a fabricated press while the key stayed held: "
                    + replacement.lastTrigger);
            return;
        }
        ArmamentReadout updated = access.getArmamentReadout();
        if (updated == null || updated.stations().size() != 2
                || !updated.stations().get(0).equals(readoutAutoV2)
                || !updated.stations().get(1).equals(readoutFire)) {
            h.fail("readout was not refreshed for the rebound station: " + updated);
            return;
        }

        access.setPilotTriggerMask(0, now);
        tick(runtime, level, core);
        if (!replacement.lastTrigger.released() || replacement.lastTrigger.toggledOn()) {
            h.fail("release after reconfiguration must stay off: " + replacement.lastTrigger);
            return;
        }
        access.setPilotTriggerMask(TriggerGroup.AUTONOMOUS_4.bit(), now);
        tick(runtime, level, core);
        if (!replacement.lastTrigger.pressed() || !replacement.lastTrigger.toggledOn()
                || !replacement.lastTrigger.activeFor(ActivationMode.TOGGLE)) {
            h.fail("release + fresh press must toggle the rebound autonomous station on: "
                    + replacement.lastTrigger);
            return;
        }

        // No stations left: the published snapshot is cleared.
        discovery.set(List.of());
        revision[0]++;
        tick(runtime, level, core);
        if (access.getArmamentReadout() != null) {
            h.fail("readout must be cleared when no station contributes: " + access.getArmamentReadout());
            return;
        }
        discovery.set(List.of(fire, primary, replacement));
        revision[0]++;
        tick(runtime, level, core);
        if (access.getArmamentReadout() == null) {
            h.fail("readout was not republished after stations returned");
            return;
        }
        runtime.detachAll(core);
        if (access.getArmamentReadout() != null) {
            h.fail("detachAll must clear the armament readout");
            return;
        }
        h.succeed();
    }
}
