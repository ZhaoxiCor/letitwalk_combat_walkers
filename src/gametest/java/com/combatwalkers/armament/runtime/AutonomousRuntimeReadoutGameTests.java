package com.combatwalkers.armament.runtime;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.ArmamentReadout;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.ExecutionStatus;
import com.combatwalkers.armament.contract.StationDescriptor;
import com.combatwalkers.armament.contract.StationFireControlReadout;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.StationTickContext;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerEquipmentSlot;
import com.combatwalkers.gametest.WalkerEquipmentTestSupport;
import com.combatwalkers.firecontrol.policy.AutonomousStation;
import com.combatwalkers.firecontrol.policy.EngagementScore;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runtime-level checks for §14.5 and §14.9: the look-around scan cadence is
 * independent of how many autonomous stations are active, and the coordinator
 * publishes per-station fire-control readouts derived from the live tick
 * result and the configured descriptor.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AutonomousRuntimeReadoutGameTests {
    private static final TriggerGroup GROUP = TriggerGroup.FIRE_1;
    private static final int MASK = GROUP.bit();

    private AutonomousRuntimeReadoutGameTests() {
    }

    private static class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState());
        }
    }

    private static final class FakeAutonomousStation implements AutonomousStation {
        private final StationDescriptor descriptor;
        private final StationReadout readout;
        private int ticks;

        FakeAutonomousStation(String id) {
            this.descriptor = new StationDescriptor(new StationId(id),
                    ResourceLocation.fromNamespaceAndPath(ModRegistry.MOD_ID, "test_autonomous"),
                    GROUP, ActivationMode.HOLD, false, false, AimSource.AUTONOMOUS);
            this.readout = new StationReadout(id, "hud.test.autonomous", List.of(), GROUP,
                    ActivationMode.HOLD, false);
        }

        @Override
        public StationDescriptor descriptor() {
            return descriptor;
        }

        @Override
        public ExecutionResult tick(StationTickContext context, TriggerIntent trigger) {
            ticks++;
            if (!trigger.authorized()) {
                return ExecutionResult.idle(ExecutionReason.SAFETY_LOCKED);
            }
            return trigger.activeFor(descriptor.activationMode())
                    ? ExecutionResult.active(false)
                    : ExecutionResult.idle(ExecutionReason.TRIGGER_INACTIVE);
        }

        @Override
        @Nullable
        public StationReadout readout() {
            return readout;
        }

        @Override
        @Nullable
        public EngagementScore scoreEngagement(ServerLevel level, SharedTrackTable.TrackView track, long gameTime) {
            return null;
        }
    }

    @GameTest(template = "chair_test", batch = "autonomous_runtime_readout", timeoutTicks = 250)
    public static void scanCadenceIsIndependentOfStationCountAndReadoutIsPublished(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(1, 1, 1));
        TestWalkerCore core = new TestWalkerCore(corePos);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) core;
        if (!access.convertToCombatWalker() || access.getOrCreateWeaponState() == null
                || access.getCombatWalkerState() == null
                || !WalkerEquipmentTestSupport.install(level, core, access,
                WalkerEquipmentSlot.RADAR_CONTROLLER)) {
            h.fail("could not prepare combat walker core for autonomous runtime readout test");
            return;
        }
        WalkerWeaponState weapon = access.getWeaponState();
        FakeAutonomousStation first = new FakeAutonomousStation("auto_a");
        FakeAutonomousStation second = new FakeAutonomousStation("auto_b");
        AtomicReference<List<WeaponStation>> discovery = new AtomicReference<>(List.of(first));
        long[] revision = {1L};
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(
                ignored -> revision[0], context -> discovery.get());
        Runnable tick = () -> {
            long now = level.getGameTime();
            access.setPilotTriggerMask(MASK, now);
            runtime.tick(level, core, access, weapon, access.getCombatWalkerState());
        };
        var sequence = h.startSequence();
        // Safety locked: no active participant, no scan, yet the readout is already published.
        sequence.thenExecuteFor(10, tick).thenExecute(() -> {
            ArmamentReadout readout = access.getArmamentReadout();
            if (runtime.scanCount() != 0 || first.ticks != 10 || readout == null
                    || readout.fireControl().size() != 1) {
                h.fail("locked runtime must not scan but must publish its station readout: scans="
                        + runtime.scanCount() + " ticks=" + first.ticks + " readout=" + readout);
                return;
            }
            StationFireControlReadout fc = readout.fireControl().get(0);
            if (!fc.stationKey().equals("auto_a") || fc.aimSource() != AimSource.AUTONOMOUS
                    || fc.triggerGroup() != GROUP || fc.activationMode() != ActivationMode.HOLD
                    || !fc.admitted() || fc.status() != ExecutionStatus.IDLE
                    || fc.reason() != ExecutionReason.SAFETY_LOCKED || fc.hasTarget()
                    || fc.targetKind() != null || !fc.targetNameKey().isEmpty() || fc.trackState() != null) {
                h.fail("locked station fire-control readout mismatch: " + fc);
                return;
            }
            // One active autonomous station: first scan immediately, then every 5 ticks.
            access.setFireControlArmed(true);
        }).thenExecuteFor(25, tick).thenExecute(() -> {
            ArmamentReadout readout = access.getArmamentReadout();
            if (runtime.scanCount() != 5 || first.ticks != 35 || second.ticks != 0) {
                h.fail("one active autonomous station should scan 5 times in 25 ticks: scans="
                        + runtime.scanCount() + " ticks=" + first.ticks + "/" + second.ticks);
                return;
            }
            if (readout == null || readout.fireControl().size() != 1) {
                h.fail("active autonomous station must publish exactly one fire-control readout: " + readout);
                return;
            }
            StationFireControlReadout fc = readout.fireControl().get(0);
            if (!fc.admitted() || fc.status() != ExecutionStatus.ACTIVE
                    || fc.reason() != ExecutionReason.NONE) {
                h.fail("active autonomous station readout must report ACTIVE/NONE from the server tick: " + fc);
                return;
            }
            // Two active stations: same five-tick cadence, never one scan per station.
            discovery.set(List.of(first, second));
            revision[0]++;
        }).thenExecuteFor(25, tick).thenExecute(() -> {
            ArmamentReadout readout = access.getArmamentReadout();
            if (runtime.scanCount() != 10 || first.ticks != 60 || second.ticks != 25) {
                h.fail("adding a second station must not double the scan cadence: scans="
                        + runtime.scanCount() + " ticks=" + first.ticks + "/" + second.ticks);
                return;
            }
            if (readout == null || readout.fireControl().size() != 2
                    || !readout.fireControl().get(0).stationKey().equals("auto_a")
                    || !readout.fireControl().get(1).stationKey().equals("auto_b")
                    || !readout.fireControl().get(1).admitted()
                    || readout.fireControl().get(1).status() != ExecutionStatus.ACTIVE
                    || readout.fireControl().get(1).aimSource() != AimSource.AUTONOMOUS) {
                h.fail("two-station fire-control readout must be sorted and complete: " + readout);
                return;
            }
            // Safety closed again: no further scans while nothing is active.
            access.setFireControlArmed(false);
        }).thenExecuteFor(10, tick).thenExecute(() -> {
            ArmamentReadout readout = access.getArmamentReadout();
            if (runtime.scanCount() != 10) {
                h.fail("locked runtime must stop scanning again: scans=" + runtime.scanCount());
                return;
            }
            if (readout == null || readout.fireControl().size() != 2
                    || readout.fireControl().get(0).reason() != ExecutionReason.SAFETY_LOCKED
                    || readout.fireControl().get(1).reason() != ExecutionReason.SAFETY_LOCKED) {
                h.fail("safety lock must be reflected in every station readout: " + readout);
                return;
            }
            runtime.detachAll(core);
            h.succeed();
        });
    }
}
