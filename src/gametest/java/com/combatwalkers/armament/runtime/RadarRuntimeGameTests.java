package com.combatwalkers.armament.runtime;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.LoadRequirement;
import com.combatwalkers.armament.contract.StationDescriptor;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.StationTickContext;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerHitbox;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerEquipmentSlot;
import com.combatwalkers.content.WalkerEquipmentRules;
import com.combatwalkers.gametest.WalkerEquipmentTestSupport;
import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.model.AssistAimState;
import com.combatwalkers.firecontrol.model.PilotAimInput;
import com.combatwalkers.firecontrol.policy.AutonomousStation;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import com.combatwalkers.firecontrol.policy.EngagementScore;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.firecontrol.sensor.RadarHudSnapshot;
import com.combatwalkers.firecontrol.sensor.RadarMode;
import com.combatwalkers.firecontrol.sensor.RadarScan;
import com.combatwalkers.firecontrol.sensor.RadarSensor;
import com.combatwalkers.firecontrol.sensor.TargetObservation;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import com.combatwalkers.firecontrol.sensor.AssistTargetSensor;
import com.combatwalkers.firecontrol.track.AssistAimTracker;
import dev.letitwalk.content.SimpleFacingBlock;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Server radar sensor, autonomous gating and transient HUD snapshot checks.
 * These run without a Sable hull so the geometry and source behavior stay
 * deterministic; the full assembled walker acceptance uses the existing
 * real-mount suite.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RadarRuntimeGameTests {
    private static final TriggerGroup GROUP = TriggerGroup.FIRE_1;
    private static final int MASK = GROUP.bit();

    private RadarRuntimeGameTests() {
    }

    private static final class TestWalkerCore extends WalkerCoreBlockEntity {
        private TestWalkerCore(BlockPos pos, Direction facing) {
            super(dev.letitwalk.ModContent.WALKER_CORE_BE.get(), pos,
                    dev.letitwalk.ModContent.WALKER_CORE.get().defaultBlockState()
                            .setValue(SimpleFacingBlock.FACING, facing));
        }
    }

    private static final class RecordingAutonomousStation implements AutonomousStation {
        private final StationDescriptor descriptor;
        private final LoadRequirement load;
        @Nullable
        private AssistTargetKey current;

        RecordingAutonomousStation() {
            this(LoadRequirement.NONE);
        }

        RecordingAutonomousStation(LoadRequirement load) {
            this.load = load;
            this.descriptor = new StationDescriptor(new StationId("radar_test_auto"),
                    ResourceLocation.fromNamespaceAndPath(ModRegistry.MOD_ID, "test_radar_autonomous"),
                    GROUP, ActivationMode.HOLD, false, false, AimSource.AUTONOMOUS);
        }

        @Override
        public StationDescriptor descriptor() {
            return descriptor;
        }

        @Override
        public LoadRequirement loadRequirement() {
            return load;
        }

        @Override
        public ExecutionResult tick(StationTickContext context, TriggerIntent trigger) {
            current = context.assignedTrack() == null ? null : context.assignedTrack().key();
            return trigger.activeFor(descriptor.activationMode())
                    ? ExecutionResult.active(false)
                    : ExecutionResult.idle(ExecutionReason.TRIGGER_INACTIVE);
        }

        @Override
        @Nullable
        public StationReadout readout() {
            return null;
        }

        @Override
        @Nullable
        public EngagementScore scoreEngagement(ServerLevel level, SharedTrackTable.TrackView track, long gameTime) {
            return new EngagementScore(EngagementScore.THREAT_HOSTILE_LIVING, 1.0D, 1.0D, 0.0D);
        }
    }

    @GameTest(template = "chair_test", batch = "radar_runtime", timeoutTicks = 100)
    public static void sensorFiltersForwardSectorAndOnlyObservesPolicyTargets(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = new TestWalkerCore(corePos, Direction.SOUTH);
        core.setLevel(level);
        Vec3 origin = Vec3.atCenterOf(corePos);
        Pillager front = spawnPillager(level, origin.add(0.0D, 0.0D, 2.0D));
        Pillager behind = spawnPillager(level, origin.add(0.0D, 0.0D, -2.0D));
        Pillager side = spawnPillager(level, origin.add(2.0D, 0.0D, 0.0D));
        if (front == null || behind == null || side == null) {
            h.fail("could not spawn radar sensor test targets");
            return;
        }
        try {
            RadarScan scan = RadarSensor.scan(level, core, RadarCapability.DEFAULT, null, null,
                    EngagementPolicy.DEFAULT, level.getGameTime());
            AssistTargetKey frontKey = new AssistTargetKey(AssistTargetKind.LIVING, front.getUUID());
            AssistTargetKey behindKey = new AssistTargetKey(AssistTargetKind.LIVING, behind.getUUID());
            AssistTargetKey sideKey = new AssistTargetKey(AssistTargetKind.LIVING, side.getUUID());
            if (scan.observations().size() != 1 || !scan.observes(frontKey)
                    || scan.observes(behindKey) || scan.observes(sideKey)) {
                h.fail("radar must observe only the forward target: " + scan.observations().keySet());
                return;
            }
        } finally {
            front.discard();
            behind.discard();
            side.discard();
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "radar_runtime", timeoutTicks = 100)
    public static void ownHitboxProxyIsNeverRadarOrAssistTarget(GameTestHelper h) {
        clearTestVolume(h);
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = new TestWalkerCore(corePos, Direction.SOUTH);
        core.setLevel(level);
        Vec3 origin = Vec3.atCenterOf(corePos);
        CombatWalkerHitbox proxy = ModRegistry.COMBAT_WALKER_HITBOX.get().create(level);
        if (proxy == null) {
            h.fail("could not create walker hitbox proxy");
            return;
        }
        UUID walkerId = core.walkerId();
        proxy.bind(walkerId == null ? UUID.randomUUID() : walkerId, core);
        proxy.setBox(origin.x, origin.y - 1.5D, origin.z, 3.0D, 3.0D, 3.0D);
        if (!level.addFreshEntity(proxy)) {
            proxy.discard();
            h.fail("could not add walker hitbox proxy to level");
            return;
        }
        Pillager target = null;
        try {
            AssistTargetKey proxyKey = new AssistTargetKey(AssistTargetKind.LIVING, proxy.getUUID());
            EngagementPolicy permissive = new EngagementPolicy(true, true, true, true);
            if (permissive.isEngageable(level, core, null, null, proxyKey)
                    || permissive.isEngageableForAutonomous(level, core, null, null, proxyKey)) {
                h.fail("internal walker hitbox proxy must never pass engagement policy");
                return;
            }
            List<TargetObservation> observed = AssistTargetSensor.collect(
                    level, core, origin, null, AssistAimTracker.MAX_RANGE, permissive);
            if (observed.stream().anyMatch(o -> o.key().id().equals(proxy.getUUID()))) {
                h.fail("assist sensor exposed own walker hitbox proxy as a living target");
                return;
            }
            RadarScan scan = RadarSensor.scan(level, core, RadarCapability.DEFAULT, null, null,
                    permissive, level.getGameTime());
            if (scan.observes(proxyKey)
                    || scan.observations().keySet().stream().anyMatch(key -> key.id().equals(proxy.getUUID()))) {
                h.fail("radar scan observed own walker hitbox proxy: " + scan.observations().keySet());
                return;
            }
            Vec3 aimOrigin = origin.add(0.0D, 0.0D, -3.0D);
            Vec3 look = new Vec3(0.0D, 0.0D, 1.0D);
            AssistAimTracker tracker = new AssistAimTracker();
            AssistAimState empty = tracker.update(level, core,
                    new PilotAimInput(aimOrigin, look, null, level.getGameTime()));
            if (empty != null || tracker.lockedKey() != null) {
                h.fail("crosshair assist locked own hitbox proxy: " + tracker.lockedKey());
                return;
            }
            target = spawnPillager(level, origin.add(0.0D, 0.0D, 2.0D));
            if (target == null) {
                h.fail("could not spawn real assist target beside proxy");
                return;
            }
            AssistAimState state = tracker.update(level, core,
                    new PilotAimInput(aimOrigin, look, null, level.getGameTime() + 1L));
            if (state == null || tracker.lockedKey() == null
                    || !tracker.lockedKey().id().equals(target.getUUID())) {
                h.fail("assist did not lock the real hostile beyond the excluded proxy: " + tracker.lockedKey());
                return;
            }
            h.succeed();
        } finally {
            proxy.discard();
            if (target != null) {
                target.discard();
            }
        }
    }

    @GameTest(template = "chair_test", batch = "radar_runtime", timeoutTicks = 100)
    public static void autonomousAssignmentRequiresRadarAndRechecksLiveTargetBeforeTick(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = new TestWalkerCore(corePos, Direction.SOUTH);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        if (!access.convertToCombatWalker() || access.getOrCreateWeaponState() == null
                || access.getCombatWalkerState() == null) {
            h.fail("could not prepare combat walker core for radar runtime test");
            return;
        }
        WalkerWeaponState weapon = access.getWeaponState();
        if (!installRadarController(level, core, access)) {
            h.fail("could not install radar controller on test walker");
            return;
        }
        Vec3 origin = Vec3.atCenterOf(corePos);
        Pillager target = spawnPillager(level, origin.add(0.0D, 0.0D, 2.0D));
        if (target == null) {
            h.fail("could not spawn radar runtime target");
            return;
        }
        RecordingAutonomousStation station = new RecordingAutonomousStation();
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(
                ignored -> 1L, context -> List.of(station));
        ArmamentCoordinator.installRuntimeForTest(core, runtime);
        Runnable tick = () -> {
            long now = level.getGameTime();
            access.setFireControlArmed(true);
            access.setPilotTriggerMask(MASK, now);
            runtime.tick(level, core, access, weapon, access.getCombatWalkerState());
        };
        try {
            tick.run();
            AssistTargetKey expected = new AssistTargetKey(AssistTargetKind.LIVING, target.getUUID());
            RadarHudSnapshot snapshot = ArmamentCoordinator.radarSnapshot(core);
            if (station.current == null || !station.current.equals(expected)) {
                h.fail("forward radar target was not assigned to autonomous station: current=" + station.current
                        + " scans=" + runtime.scanCount() + " target=" + expected);
                return;
            }
            if (snapshot == null || snapshot.contacts().size() != 1
                    || snapshot.range() != RadarCapability.DEFAULT_RANGE
                    || snapshot.fovDegrees() != RadarCapability.DEFAULT_FOV_DEGREES
                    || !snapshot.contacts().get(0).observed()
                    || snapshot.contacts().get(0).forward() <= 0.0F
                    || Math.abs(snapshot.contacts().get(0).right()) > 0.1F) {
                h.fail("radar HUD snapshot mismatch: " + snapshot);
                return;
            }
            long scansAfterFirstTick = runtime.scanCount();
            // Move the target behind the walker without advancing beyond the
            // five-tick scan cadence. The cached scan still knows its UUID,
            // but the live firing check must reject the stale assignment.
            target.setPos(origin.x, origin.y - target.getBbHeight() / 2.0D, origin.z - 2.0D);
            tick.run();
            if (station.current != null || runtime.scanCount() != scansAfterFirstTick) {
                h.fail("live target moved out of the radar sector but kept firing assignment: current="
                        + station.current + " scans=" + runtime.scanCount() + " expectedScans="
                        + scansAfterFirstTick);
                return;
            }
        } finally {
            ArmamentCoordinator.release(core);
            target.discard();
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "radar_runtime", timeoutTicks = 100)
    public static void crosshairTrackSurvivesAnIndependentRadarObservation(GameTestHelper h) {
        SharedTrackTable table = new SharedTrackTable();
        AssistTargetKey crosshair = new AssistTargetKey(AssistTargetKind.LIVING, UUID.randomUUID());
        AssistTargetKey radarTarget = new AssistTargetKey(AssistTargetKind.LIVING, UUID.randomUUID());
        table.observe(0L, TargetObservation.of(crosshair, new AABB(0, 0, 0, 1, 2, 1)));
        // Radar writes its own observation directly instead of closing a
        // table-wide scan, so the crosshair-only track stays observed.
        table.observe(5L, TargetObservation.of(radarTarget, new AABB(5, 0, 5, 6, 2, 6)));
        table.advance(5L);
        SharedTrackTable.TrackView crosshairView = table.track(crosshair, 5L);
        if (crosshairView == null || crosshairView.state() != SharedTrackTable.State.OBSERVED
                || !crosshairView.observable(5L)) {
            h.fail("radar observation marked an unrelated crosshair track as lost: " + crosshairView);
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "radar_runtime", timeoutTicks = 100)
    public static void radarModeCyclesWidthAgainstRadiusAndPersistsOnWeaponState(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = new TestWalkerCore(corePos, Direction.SOUTH);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        if (!access.convertToCombatWalker() || access.getOrCreateWeaponState() == null
                || access.getCombatWalkerState() == null) {
            h.fail("could not prepare combat walker core for radar mode test");
            return;
        }
        WalkerWeaponState weapon = access.getWeaponState();
        if (!installRadarController(level, core, access)) {
            h.fail("could not install radar controller for radar mode test");
            return;
        }
        Pillager target = spawnPillager(level, Vec3.atCenterOf(corePos).add(0.0D, 0.0D, 2.0D));
        if (target == null) {
            h.fail("could not spawn radar mode test target");
            return;
        }
        RecordingAutonomousStation station = new RecordingAutonomousStation();
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(
                ignored -> 1L, context -> List.of(station));
        ArmamentCoordinator.installRuntimeForTest(core, runtime);
        Runnable tick = () -> {
            long now = level.getGameTime();
            access.setFireControlArmed(true);
            access.setPilotTriggerMask(MASK, now);
            runtime.tick(level, core, access, weapon, access.getCombatWalkerState());
        };
        try {
            tick.run();
            RadarHudSnapshot first = ArmamentCoordinator.radarSnapshot(core);
            if (first == null || first.fovDegrees() != 120.0F || first.range() != 64.0D
                    || runtime.scanCount() != 1 || station.current == null) {
                h.fail("default 120-degree radar snapshot mismatch: " + first);
                return;
            }
            weapon.setRadarMode(RadarMode.FOV_180);
            tick.run();
            RadarHudSnapshot wide = ArmamentCoordinator.radarSnapshot(core);
            if (wide == null || wide.fovDegrees() != 180.0F || wide.range() != 48.0D
                    || runtime.scanCount() != 2 || station.current == null) {
                h.fail("180-degree mode must scan immediately at 48-block radius: " + wide
                        + " scans=" + runtime.scanCount());
                return;
            }
            weapon.setRadarMode(RadarMode.FOV_360);
            tick.run();
            RadarHudSnapshot full = ArmamentCoordinator.radarSnapshot(core);
            if (full == null || full.fovDegrees() != 360.0F || full.range() != 32.0D
                    || runtime.scanCount() != 3 || station.current == null) {
                h.fail("360-degree mode must scan immediately at 32-block radius: " + full
                        + " scans=" + runtime.scanCount());
                return;
            }
            CompoundTag saved = weapon.save(level.registryAccess());
            WalkerWeaponState reloaded = WalkerWeaponState.load(saved, level.registryAccess());
            WalkerWeaponState legacy = WalkerWeaponState.load(new CompoundTag(), level.registryAccess());
            if (reloaded.radarMode() != RadarMode.FOV_360 || reloaded.isEmpty()
                    || legacy.radarMode() != RadarMode.DEFAULT_MODE) {
                h.fail("radar mode persistence/default mismatch: loaded=" + reloaded.radarMode()
                        + " legacy=" + legacy.radarMode());
                return;
            }
        } finally {
            ArmamentCoordinator.release(core);
            target.discard();
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "radar_runtime", timeoutTicks = 100)
    public static void missingRadarControllerDisablesRadarHudScanAndAutonomousFire(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = new TestWalkerCore(corePos, Direction.SOUTH);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        if (!access.convertToCombatWalker() || access.getOrCreateWeaponState() == null
                || access.getCombatWalkerState() == null) {
            h.fail("could not prepare combat walker core for missing radar controller test");
            return;
        }
        WalkerWeaponState weapon = access.getWeaponState();
        Pillager target = spawnPillager(level, Vec3.atCenterOf(corePos).add(0.0D, 0.0D, 2.0D));
        if (target == null) {
            h.fail("could not spawn missing-radar test target");
            return;
        }
        RecordingAutonomousStation station = new RecordingAutonomousStation();
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(
                ignored -> 1L, context -> List.of(station));
        ArmamentCoordinator.installRuntimeForTest(core, runtime);
        Runnable tick = () -> {
            long now = level.getGameTime();
            access.setFireControlArmed(true);
            access.setPilotTriggerMask(MASK, now);
            runtime.tick(level, core, access, weapon, access.getCombatWalkerState());
        };
        try {
            tick.run();
            if (ArmamentCoordinator.radarSnapshot(core) != null || runtime.scanCount() != 0
                    || station.current != null || access.getCombatWalkerState().cpu() != 0.0D
                    || access.getCombatWalkerState().powerGrid() != 0.0D) {
                h.fail("walker without radar controller must have no radar HUD/scan, no autonomous target, "
                        + "and no load: snap=" + ArmamentCoordinator.radarSnapshot(core)
                        + " scans=" + runtime.scanCount() + " target=" + station.current
                        + " cpu=" + access.getCombatWalkerState().cpu()
                        + " pg=" + access.getCombatWalkerState().powerGrid());
                return;
            }
            if (!installRadarController(level, core, access)) {
                h.fail("could not install radar controller");
                return;
            }
            tick.run();
            if (ArmamentCoordinator.radarSnapshot(core) == null || runtime.scanCount() != 1
                    || station.current == null
                    || access.getCombatWalkerState().cpu() != 5.0D
                    || access.getCombatWalkerState().powerGrid() != 2.0D) {
                h.fail("installed radar controller must scan, refresh HUD, enable autonomous assignment, "
                        + "and reserve 5 CPU / 2 PG");
                return;
            }
            WalkerEquipmentTestSupport.remove(level, core, access, WalkerEquipmentSlot.RADAR_CONTROLLER);
            tick.run();
            if (ArmamentCoordinator.radarSnapshot(core) != null || runtime.scanCount() != 1
                    || station.current != null
                    || access.getCombatWalkerState().cpu() != 0.0D
                    || access.getCombatWalkerState().powerGrid() != 0.0D) {
                h.fail("removing radar controller must clear HUD, stop autonomous fire immediately, "
                        + "and release its load");
                return;
            }
        } finally {
            ArmamentCoordinator.release(core);
            target.discard();
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "radar_runtime", timeoutTicks = 100)
    public static void missileRadarOnlyDoesNotFeedOpticalHudOrAutonomousFire(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = new TestWalkerCore(corePos, Direction.SOUTH);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        if (!access.convertToCombatWalker() || access.getOrCreateWeaponState() == null
                || access.getCombatWalkerState() == null) {
            h.fail("could not prepare combat walker core for missile radar gate test");
            return;
        }
        WalkerWeaponState weapon = access.getWeaponState();
        Pillager target = spawnPillager(level, Vec3.atCenterOf(corePos).add(0.0D, 0.0D, 2.0D));
        if (target == null) {
            h.fail("could not spawn missile-radar gate test target");
            return;
        }
        RecordingAutonomousStation station = new RecordingAutonomousStation();
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(
                ignored -> 1L, context -> List.of(station));
        ArmamentCoordinator.installRuntimeForTest(core, runtime);
        Runnable tick = () -> {
            long now = level.getGameTime();
            access.setFireControlArmed(true);
            access.setPilotTriggerMask(MASK, now);
            runtime.tick(level, core, access, weapon, access.getCombatWalkerState());
        };
        try {
            if (!WalkerEquipmentTestSupport.install(level, core, access,
                    WalkerEquipmentSlot.MISSILE_RADAR_CONTROLLER)) {
                h.fail("could not install missile radar controller");
                return;
            }
            tick.run();
            CombatWalkerState combat = access.getCombatWalkerState();
            if (WalkerEquipmentRules.hasRadar(core) || !WalkerEquipmentRules.hasMissileRadar(core)
                    || ArmamentCoordinator.radarSnapshot(core) != null || runtime.scanCount() != 0
                    || station.current != null || ArmamentCoordinator.missileRadarActive(core)
                    || Math.abs(combat.cpu() - 5.0D) > 1.0E-9D
                    || Math.abs(combat.powerGrid() - 2.0D) > 1.0E-9D) {
                h.fail("missile radar alone must not enable the optical HUD, radar scan or autonomous fire; "
                        + "it reserves 5 CPU / 2 PG and needs a seated pilot for missile activity: snap="
                        + ArmamentCoordinator.radarSnapshot(core) + " scans=" + runtime.scanCount()
                        + " target=" + station.current + " cpu=" + combat.cpu() + " pg=" + combat.powerGrid());
                return;
            }
            if (!WalkerEquipmentTestSupport.install(level, core, access, WalkerEquipmentSlot.RADAR_CONTROLLER)) {
                h.fail("could not install optical radar controller");
                return;
            }
            tick.run();
            if (ArmamentCoordinator.radarSnapshot(core) == null || runtime.scanCount() != 1
                    || station.current == null
                    || Math.abs(combat.cpu() - 10.0D) > 1.0E-9D
                    || Math.abs(combat.powerGrid() - 4.0D) > 1.0E-9D) {
                h.fail("the optical radar controller must independently scan and enable autonomous fire "
                        + "beside the missile radar: cpu=" + combat.cpu() + " pg=" + combat.powerGrid());
                return;
            }
            WalkerEquipmentTestSupport.remove(level, core, access,
                    WalkerEquipmentSlot.MISSILE_RADAR_CONTROLLER);
            tick.run();
            if (ArmamentCoordinator.radarSnapshot(core) == null || runtime.scanCount() != 1
                    || station.current == null
                    || Math.abs(combat.cpu() - 5.0D) > 1.0E-9D
                    || Math.abs(combat.powerGrid() - 2.0D) > 1.0E-9D
                    || WalkerEquipmentRules.hasMissileRadar(core)) {
                h.fail("removing the missile radar must release 5 CPU / 2 PG and leave the optical radar running: "
                        + "cpu=" + combat.cpu() + " pg=" + combat.powerGrid());
                return;
            }
        } finally {
            ArmamentCoordinator.release(core);
            target.discard();
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "radar_runtime", timeoutTicks = 100)
    public static void controllersReserveCpuPgBeforeStationAdmission(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos corePos = h.absolutePos(new BlockPos(4, 2, 4));
        TestWalkerCore core = new TestWalkerCore(corePos, Direction.SOUTH);
        core.setLevel(level);
        CombatWalkerAccess access = (CombatWalkerAccess) (Object) core;
        if (!access.convertToCombatWalker() || access.getOrCreateWeaponState() == null
                || access.getCombatWalkerState() == null) {
            h.fail("could not prepare combat walker core for equipment load test");
            return;
        }
        WalkerWeaponState weapon = access.getWeaponState();
        if (!installRadarController(level, core, access)
                || !WalkerEquipmentTestSupport.install(level, core, access,
                WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER)) {
            h.fail("could not install both controllers");
            return;
        }
        Pillager target = spawnPillager(level, Vec3.atCenterOf(corePos).add(0.0D, 0.0D, 2.0D));
        if (target == null) {
            h.fail("could not spawn equipment-load test target");
            return;
        }
        RecordingAutonomousStation station = new RecordingAutonomousStation(new LoadRequirement(1.0D, 1.0D));
        ArmamentCoordinator.Runtime runtime = new ArmamentCoordinator.Runtime(
                ignored -> 1L, context -> List.of(station));
        ArmamentCoordinator.installRuntimeForTest(core, runtime);
        Runnable tick = () -> {
            long now = level.getGameTime();
            access.setFireControlArmed(true);
            access.setPilotTriggerMask(MASK, now);
            runtime.tick(level, core, access, weapon, access.getCombatWalkerState());
        };
        try {
            tick.run();
            CombatWalkerState combat = access.getCombatWalkerState();
            if (combat.cpu() != 10.0D || combat.powerGrid() != 4.0D
                    || station.current != null || runtime.scanCount() != 0) {
                h.fail("two controllers must reserve 10 CPU / 4 PG before stations, "
                        + "denying a 1/1 station that would overflow the 10 CPU baseline: cpu="
                        + combat.cpu() + " pg=" + combat.powerGrid() + " target=" + station.current
                        + " scans=" + runtime.scanCount());
                return;
            }
            WalkerEquipmentTestSupport.remove(level, core, access,
                    WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER);
            tick.run();
            if (combat.cpu() != 6.0D || combat.powerGrid() != 3.0D
                    || station.current == null || runtime.scanCount() != 1
                    || ArmamentCoordinator.radarSnapshot(core) == null) {
                h.fail("removing auxiliary lock controller must free 5 CPU / 2 PG so the 1/1 station "
                        + "is admitted beside the 5/2 radar controller");
                return;
            }
        } finally {
            ArmamentCoordinator.release(core);
            target.discard();
        }
        h.succeed();
    }

    private static boolean installRadarController(ServerLevel level, WalkerCoreBlockEntity core,
                                                  CombatWalkerAccess access) {
        return WalkerEquipmentTestSupport.install(level, core, access, WalkerEquipmentSlot.RADAR_CONTROLLER);
    }

    private static void clearTestVolume(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        for (int x = 0; x <= 8; x++) {
            for (int y = 1; y <= 5; y++) {
                for (int z = 0; z <= 8; z++) {
                    level.setBlockAndUpdate(h.absolutePos(new BlockPos(x, y, z)),
                            Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    @Nullable
    private static Pillager spawnPillager(ServerLevel level, Vec3 center) {
        Pillager target = EntityType.PILLAGER.create(level);
        if (target == null) {
            return null;
        }
        target.setNoAi(true);
        target.setNoGravity(true);
        target.setSilent(true);
        target.setInvulnerable(true);
        target.setPos(center.x, center.y - target.getBbHeight() / 2.0D, center.z);
        return level.addFreshEntity(target) ? target : null;
    }
}
