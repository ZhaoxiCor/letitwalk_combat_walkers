package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStation;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStationFactory;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountCatalog;
import com.combatwalkers.armament.contract.ActivationMode;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.StationDescriptor;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.StationTickContext;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.firecontrol.ballistics.BallisticSolver;
import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.policy.AutonomousStation;
import com.combatwalkers.firecontrol.policy.EngagementAllocator;
import com.combatwalkers.firecontrol.policy.EngagementScore;
import com.combatwalkers.firecontrol.sensor.TargetObservation;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Pure-logic GameTests of the autonomous engagement layer (§14.2–14.8):
 * two-axis configuration and legacy migration, shared track lifecycle,
 * deterministic allocation, ballistic degradation and rate quota. Real-mount
 * behaviour is covered by the existing CBC mount test suites.
 */
@GameTestHolder(ModRegistry.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AutonomousEngagementGameTests {
    private AutonomousEngagementGameTests() {
    }

    @GameTest(template = "chair_test", batch = "autonomous_engagement")
    public static void aimSourceMatrixAndLegacyMigration(GameTestHelper h) {
        for (AimSource source : AimSource.values()) {
            if (AimSource.byWireId(source.wireId()) != source || AimSource.byName(source.serializedName()) != source) {
                h.fail("AimSource wire id / serialized name does not round-trip: " + source);
                return;
            }
        }
        if (AimSource.byWireId(99) != null || AimSource.byName("radar") != null
                || !AimSource.FOLLOW_MOUSE.isAllowedFor(CannonMountInfo.Family.AUTOCANNON)
                || !AimSource.FOLLOW_MOUSE.isAllowedFor(CannonMountInfo.Family.BIG_CANNON)
                || !AimSource.AUTONOMOUS.isAllowedFor(CannonMountInfo.Family.AUTOCANNON)
                || AimSource.AUTONOMOUS.isAllowedFor(CannonMountInfo.Family.BIG_CANNON)
                || AimSource.allowedFor(CannonMountInfo.Family.AUTOCANNON).size() != 2
                || AimSource.allowedFor(CannonMountInfo.Family.BIG_CANNON).size() != 1) {
            h.fail("AimSource family matrix mismatch");
            return;
        }
        // Old trigger ordinals stay stable; new autonomous reasons are appended.
        if (ExecutionReason.values()[ExecutionReason.NOT_ALIGNED.ordinal()] != ExecutionReason.NOT_ALIGNED
                || ExecutionReason.valueOf("BALLISTICS_UNRESOLVED") == null
                || ExecutionReason.valueOf("RATE_LIMITED") == null
                || ExecutionReason.valueOf("LINE_OF_SIGHT_BLOCKED") == null) {
            h.fail("ExecutionReason contract changed unexpectedly");
            return;
        }

        var registries = h.getLevel().registryAccess();
        BlockPos a = new BlockPos(1, 2, 3);
        BlockPos b = new BlockPos(1, 2, 4);
        WalkerWeaponState state = new WalkerWeaponState();
        if (state.cannonAimSource(a) != null || state.setCannonAimSource(a, null)
                || state.cannonConfigRevision() != 0L) {
            h.fail("absent aim source must read null and clearing it must be a no-op");
            return;
        }
        // Legacy save: only Assignment, no AimSource tag.
        CompoundTag legacy = new CompoundTag();
        ListTag cannons = new ListTag();
        CompoundTag legacyAuto = new CompoundTag();
        legacyAuto.putLong("Pos", a.asLong());
        legacyAuto.putString("Assignment", "autonomous_1");
        cannons.add(legacyAuto);
        CompoundTag legacyFire = new CompoundTag();
        legacyFire.putLong("Pos", b.asLong());
        legacyFire.putString("Assignment", "fire_group_2");
        cannons.add(legacyFire);
        legacy.put("Cannons", cannons);
        WalkerWeaponState migrated = WalkerWeaponState.load(legacy, registries);
        if (migrated.cannonAssignment(a) != FireAssignment.AUTONOMOUS_1
                || migrated.cannonAimSource(a) != null
                || CbcCannonMountStationFactory.effectiveAimSource(migrated, a, CannonMountInfo.Family.AUTOCANNON)
                != AimSource.FOLLOW_MOUSE
                || CbcCannonMountStationFactory.effectiveAimSource(migrated, a, CannonMountInfo.Family.BIG_CANNON)
                != AimSource.FOLLOW_MOUSE) {
            h.fail("legacy autonomous_1 save must stay follow-mouse, never enter auto-engage");
            return;
        }
        if (CbcCannonMountStationFactory.effectiveAssignment(migrated, b, CannonMountInfo.Family.AUTOCANNON, 0)
                != FireAssignment.FIRE_GROUP_2
                || CbcCannonMountStationFactory.effectiveAssignment(migrated, b, CannonMountInfo.Family.BIG_CANNON, 0)
                != FireAssignment.FOLLOW_LEFT
                || CbcCannonMountStationFactory.effectiveAssignment(migrated, b, CannonMountInfo.Family.BIG_CANNON, 1)
                != FireAssignment.FOLLOW_RIGHT
                || migrated.cannonAssignment(b) != FireAssignment.FIRE_GROUP_2
                || migrated.cannonAimSource(b) != null) {
            h.fail("legacy fire_group_2 must be legal on autocannons and fall back by index (raw kept) on big cannons");
            return;
        }

        // New field round-trips; setting it bumps the revision once.
        if (!state.setCannonAimSource(a, AimSource.AUTONOMOUS) || state.cannonConfigRevision() != 1L
                || state.setCannonAimSource(a, AimSource.AUTONOMOUS) || state.cannonConfigRevision() != 1L
                || state.cannonEntry(a) == null || state.cannonEntry(a).aimSource() != AimSource.AUTONOMOUS) {
            h.fail("saving the aim source must bump the revision exactly once");
            return;
        }
        CompoundTag saved = state.save(registries);
        CompoundTag savedEntry = saved.getList("Cannons", Tag.TAG_COMPOUND).getCompound(0);
        if (!"autonomous".equals(savedEntry.getString("AimSource"))) {
            h.fail("saved entry must carry AimSource=autonomous: " + savedEntry);
            return;
        }
        WalkerWeaponState reloaded = WalkerWeaponState.load(saved, registries);
        if (reloaded.cannonAimSource(a) != AimSource.AUTONOMOUS
                || reloaded.cannonAssignment(a) != null
                || CbcCannonMountStationFactory.effectiveAimSource(reloaded, a, CannonMountInfo.Family.BIG_CANNON)
                != AimSource.FOLLOW_MOUSE
                || reloaded.cannonAimSource(a) != AimSource.AUTONOMOUS) {
            h.fail("AimSource must round-trip and fall back to follow-mouse on an illegal family");
            return;
        }
        if (!state.setCannonAimSource(a, null) || state.cannonEntry(a) != null) {
            h.fail("clearing the last aim-source value must remove the entry");
            return;
        }

        // CannonMountInfo enforces family legality; compat constructor defaults to follow-mouse.
        CannonMountInfo autoInfo = new CannonMountInfo(a, CannonMountInfo.Family.AUTOCANNON, cbc("cast_iron"),
                2, 0, 0, 1, 1, CannonMountInfo.BreechKind.AUTOCANNON, false, FireAssignment.FIRE_GROUP_1,
                ItemStack.EMPTY, AimSource.AUTONOMOUS);
        CannonMountInfo bigInfo = new CannonMountInfo(b, CannonMountInfo.Family.BIG_CANNON, cbc("steel"),
                4, 1, 0, 1, 0, CannonMountInfo.BreechKind.QUICKFIRING, true, FireAssignment.AUTONOMOUS_2,
                ItemStack.EMPTY);
        if (bigInfo.aimSource() != AimSource.FOLLOW_MOUSE
                || autoInfo.withAssignment(FireAssignment.FOLLOW_LEFT).aimSource() != AimSource.AUTONOMOUS
                || autoInfo.withAimSource(AimSource.FOLLOW_MOUSE).aimSource() != AimSource.FOLLOW_MOUSE) {
            h.fail("CannonMountInfo aim-source projection mismatch");
            return;
        }
        boolean rejected = false;
        try {
            new CannonMountInfo(b, CannonMountInfo.Family.BIG_CANNON, cbc("steel"), 4, 1, 0, 1, 0,
                    CannonMountInfo.BreechKind.QUICKFIRING, true, FireAssignment.FOLLOW_LEFT, ItemStack.EMPTY,
                    AimSource.AUTONOMOUS);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        if (!rejected) {
            h.fail("CannonMountInfo must reject autonomous aim source on a big cannon");
            return;
        }
        if (CbcCannonMountCatalog.cycleCannonAimSource(autoInfo, true) != AimSource.FOLLOW_MOUSE
                || CbcCannonMountCatalog.cycleCannonAimSource(autoInfo.withAimSource(AimSource.FOLLOW_MOUSE), true)
                != AimSource.AUTONOMOUS
                || CbcCannonMountCatalog.cycleCannonAimSource(autoInfo.withAimSource(AimSource.FOLLOW_MOUSE), false)
                != AimSource.AUTONOMOUS
                || CbcCannonMountCatalog.cycleCannonAimSource(bigInfo, true) != AimSource.FOLLOW_MOUSE) {
            h.fail("aim-source cycling must stay inside the family's legal sources");
            return;
        }
        // Station descriptor carries the aim source so the coordinator rebuilds it on change.
        if (!FireAssignment.allowedFor(CannonMountInfo.Family.AUTOCANNON).contains(FireAssignment.FIRE_GROUP_4)
                || !FireAssignment.allowedFor(CannonMountInfo.Family.BIG_CANNON)
                .contains(FireAssignment.AUTONOMOUS_4)
                || FireAssignment.allowedFor(CannonMountInfo.Family.BIG_CANNON).contains(FireAssignment.FIRE_GROUP_1)
                || CbcCannonMountStation.NATIVE_ROUNDS_PER_TICK != 0.25D) {
            h.fail("two-axis matrix or native rate contract changed");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "autonomous_engagement")
    public static void sharedTrackLifecycleSmoothingPredictionAndCap(GameTestHelper h) {
        SharedTrackTable table = new SharedTrackTable();
        AssistTargetKey key = new AssistTargetKey(AssistTargetKind.LIVING, new java.util.UUID(0L, 1L));
        table.observe(0L, TargetObservation.of(key, new AABB(-0.5, 0, -0.5, 0.5, 1.8, 0.5)));
        SharedTrackTable.TrackView first = table.snapshot(0L).get(0);
        if (first.state() != SharedTrackTable.State.OBSERVED || first.velocityPerTick().lengthSqr() != 0.0D
                || !first.observable(0L) || first.observedTicks() != 1) {
            h.fail("new track must start observed with zero velocity: " + first);
            return;
        }
        table.beginScan();
        table.observe(5L, TargetObservation.of(key, new AABB(4.5, 0, -0.5, 5.5, 1.8, 0.5)));
        table.endScan(5L);
        SharedTrackTable.TrackView second = table.snapshot(5L).get(0);
        double expectedVelocity = 0.35D * 1.0D;
        if (Math.abs(second.velocityPerTick().x - expectedVelocity) > 1.0E-9D
                || second.state() != SharedTrackTable.State.OBSERVED || second.observedTicks() != 2) {
            h.fail("velocity smoothing must be 0.35 * instantaneous: " + second);
            return;
        }
        // Missed scan -> predicted, extrapolated, never observable.
        table.beginScan();
        table.endScan(10L);
        SharedTrackTable.TrackView predicted = table.snapshot(10L).get(0);
        if (predicted.state() != SharedTrackTable.State.PREDICTED || predicted.observable(10L)
                || Math.abs(predicted.center().x - (5.0D + expectedVelocity * 5.0D)) > 1.0E-9D
                || predicted.quality(10L) >= second.quality(5L)) {
            h.fail("lost track must enter predicted state with extrapolated centre and decayed quality: " + predicted);
            return;
        }
        // Still present at age 10, removed once lost longer than 10 ticks.
        table.advance(15L);
        if (table.size() != 1) {
            h.fail("track lost for 10 ticks must still be retained");
            return;
        }
        table.advance(16L);
        if (table.size() != 0) {
            h.fail("track lost for more than 10 ticks must be removed");
            return;
        }
        // Speed cap: instantaneous 100 blocks / 5 ticks is clamped to 3 blocks/tick.
        SharedTrackTable capped = new SharedTrackTable();
        capped.observe(0L, TargetObservation.of(key, new AABB(0, 0, 0, 1, 1, 1)));
        capped.beginScan();
        capped.observe(5L, TargetObservation.of(key, new AABB(100, 0, 0, 101, 1, 1)));
        capped.endScan(5L);
        if (Math.abs(capped.snapshot(5L).get(0).velocityPerTick().x - 0.35D * 3.0D) > 1.0E-9D) {
            h.fail("velocity estimate must clamp instantaneous speed to 3 blocks/tick");
            return;
        }
        // Observed track goes stale past the freshness window without a scan.
        capped.advance(11L);
        if (capped.snapshot(11L).get(0).state() != SharedTrackTable.State.PREDICTED
                || capped.snapshot(11L).get(0).observable(11L)) {
            h.fail("stale observed track must degrade to predicted after the 5 tick window");
            return;
        }
        // Hard cap of 16 tracks.
        SharedTrackTable full = new SharedTrackTable();
        for (int i = 0; i < 20; i++) {
            AssistTargetKey k = new AssistTargetKey(AssistTargetKind.LIVING, new java.util.UUID(0L, 100L + i));
            full.observe(0L, TargetObservation.of(k, new AABB(i, 0, 0, i + 1, 1, 1)));
        }
        if (full.size() != SharedTrackTable.MAX_TRACKS) {
            h.fail("track table must cap at " + SharedTrackTable.MAX_TRACKS + ", got " + full.size());
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "autonomous_engagement")
    public static void allocatorIsDeterministicGreedyAndSticky(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        SharedTrackTable table = new SharedTrackTable();
        AssistTargetKey key1 = new AssistTargetKey(AssistTargetKind.COMBAT_WALKER, new java.util.UUID(0L, 1L));
        AssistTargetKey key2 = new AssistTargetKey(AssistTargetKind.LIVING, new java.util.UUID(0L, 2L));
        AssistTargetKey key3 = new AssistTargetKey(AssistTargetKind.LIVING, new java.util.UUID(0L, 3L));
        long now = 0L;
        for (int round = 0; round < 3; round++) {
            table.beginScan();
            table.observe(now, TargetObservation.of(key1, new AABB(10, 0, 0, 11, 1.8, 1)));
            table.observe(now, TargetObservation.of(key2, new AABB(20, 0, 0, 21, 1.8, 1)));
            table.endScan(now);
            now += 5L;
        }
        List<SharedTrackTable.TrackView> tracks = table.snapshot(now);
        FakeStation a = new FakeStation("cbc_mount:a");
        FakeStation b = new FakeStation("cbc_mount:b");
        a.score = (track, time) -> track.key().equals(key1) ? new EngagementScore(2, 5, 4, 0)
                : new EngagementScore(1, 10, 6, 0);
        b.score = a.score;
        EngagementAllocator allocator = new EngagementAllocator();
        Map<StationId, SharedTrackTable.TrackView> first = allocator.allocate(level, now, tracks, List.of(b, a));
        Map<StationId, SharedTrackTable.TrackView> again = allocator.allocate(level, now, tracks, List.of(a, b));
        if (!first.get(a.descriptor().id()).key().equals(key1)
                || !first.get(b.descriptor().id()).key().equals(key2)
                || !again.get(a.descriptor().id()).key().equals(key1)
                || !again.get(b.descriptor().id()).key().equals(key2)) {
            h.fail("two stations must get distinct targets in stable-id order: " + first);
            return;
        }
        // Third station: all feasible tracks are taken -> focuses the highest-priority target.
        FakeStation c = new FakeStation("cbc_mount:c");
        c.score = a.score;
        Map<StationId, SharedTrackTable.TrackView> focused = allocator.allocate(level, now, tracks, List.of(a, b, c));
        if (focused.size() != 3 || !focused.get(c.descriptor().id()).key().equals(key1)) {
            h.fail("surplus station must focus the highest-priority target: " + focused);
            return;
        }
        // Stickiness: station a keeps key1 although a new clearly-better target appears before residency ends.
        FakeStation solo = new FakeStation("cbc_mount:solo");
        solo.score = (track, time) -> track.key().equals(key3) ? new EngagementScore(3, 1, 1, 0)
                : new EngagementScore(1, 20, 10, 0);
        EngagementAllocator sticky = new EngagementAllocator();
        Map<StationId, SharedTrackTable.TrackView> initial = sticky.allocate(level, 0L, tracks, List.of(solo));
        AssistTargetKey initialKey = initial.get(solo.descriptor().id()).key();
        table.beginScan();
        table.observe(now, TargetObservation.of(key3, new AABB(30, 0, 0, 31, 1.8, 1)));
        table.endScan(now);
        List<SharedTrackTable.TrackView> withNew = table.snapshot(now);
        Map<StationId, SharedTrackTable.TrackView> resident = sticky.allocate(level, now, withNew, List.of(solo));
        if (!resident.get(solo.descriptor().id()).key().equals(initialKey) || now - 0L >= 20L) {
            h.fail("assignment must be sticky inside the minimum residency window: " + resident);
            return;
        }
        Map<StationId, SharedTrackTable.TrackView> switched = sticky.allocate(level, 20L, table.snapshot(20L), List.of(solo));
        if (!switched.get(solo.descriptor().id()).key().equals(key3)
                || sticky.assignedSince(solo.descriptor().id().value()) != 20L) {
            h.fail("clearly better challenger must take over after residency and restart the residency clock: "
                    + switched);
            return;
        }
        // Infeasible current target -> immediate reallocation.
        solo.score = (track, time) -> track.key().equals(key3) ? null : new EngagementScore(1, 20, 10, 0);
        Map<StationId, SharedTrackTable.TrackView> fallback = sticky.allocate(level, 25L, table.snapshot(25L), List.of(solo));
        if (fallback.get(solo.descriptor().id()).key().equals(key3)
                || !fallback.get(solo.descriptor().id()).key().equals(initialKey)) {
            h.fail("an infeasible current target must be replaced immediately: " + fallback);
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "autonomous_engagement")
    public static void ballisticSolverRefusesToGuessAndDegrades(GameTestHelper h) {
        Vec3 muzzle = Vec3.ZERO;
        Vec3 axis = new Vec3(1, 0, 0);
        Vec3 center = new Vec3(50, 0, 0);
        AABB bounds = new AABB(49.5, -0.9, -0.5, 50.5, 0.9, 0.5);
        var request = new BallisticSolver.Request(muzzle, axis, 7.0D, center, new Vec3(0.2D, 0, 0), bounds);
        BallisticSolver.Solution unknown = BallisticSolver.solve(request,
                ResourceLocation.fromNamespaceAndPath("createbigcannons", "machine_gun_round"));
        if (unknown.mode() != BallisticSolver.Mode.UNRESOLVED || unknown.converged() || unknown.allowsFire()
                || !unknown.aimPoint().equals(center) || unknown.flightTicks() != 0.0D) {
            h.fail("uncalibrated rounds must stay UNRESOLVED and tracking-only: " + unknown);
            return;
        }
        ResourceLocation roundId = ResourceLocation.fromNamespaceAndPath("createbigcannons", "machine_gun_round");
        // Speed-only profile: LEAD_ONLY inside the calibrated close-range flight-time bound.
        var leadOnly = new BallisticSolver.Profile(roundId, 0.0D, 0.0D, 8.0D, false, "speed-only");
        BallisticSolver.Solution near = BallisticSolver.solve(request, roundId, leadOnly);
        double straight = 50.0D / 7.0D;
        if (near.mode() != BallisticSolver.Mode.LEAD_ONLY || !near.converged() || !near.allowsFire()
                || near.aimPoint().distanceTo(center.add(0.2D * straight, 0, 0)) > 1.0E-9D
                || Math.abs(near.flightTicks() - straight) > 1.0E-9D) {
            h.fail("LEAD_ONLY must apply first-order lead without drop inside the close bound: " + near);
            return;
        }
        var farRequest = new BallisticSolver.Request(muzzle, axis, 7.0D, new Vec3(100, 0, 0),
                new Vec3(0.2D, 0, 0), new AABB(99.5, -0.9, -0.5, 100.5, 0.9, 0.5));
        BallisticSolver.Solution far = BallisticSolver.solve(farRequest, roundId, leadOnly);
        if (far.mode() != BallisticSolver.Mode.CENTER_ONLY || far.converged() || far.allowsFire()
                || !far.aimPoint().equals(new Vec3(100, 0, 0))) {
            h.fail("LEAD_ONLY beyond its calibrated bound must degrade to CENTER_ONLY (no fire): " + far);
            return;
        }
        // FULL profile: lead plus upward drop compensation, bounded flight time.
        var full = new BallisticSolver.Profile(roundId, 0.05D, 0.0D, 8.0D, true, "calibrated");
        BallisticSolver.Solution solved = BallisticSolver.solve(request, roundId, full);
        if (solved.mode() != BallisticSolver.Mode.FULL || !solved.converged() || !solved.allowsFire()
                || !(solved.aimPoint().y > center.y + 0.2D)
                || !(solved.aimPoint().x > center.x)
                || solved.flightTicks() > BallisticSolver.DEFAULT_PREDICTION_TICKS
                || !Double.isFinite(solved.aimPoint().y)) {
            h.fail("FULL with a calibrated profile must lead and compensate drop: " + solved);
            return;
        }
        // Suggestion B: a slow round needs more than 20 ticks to cover 60 blocks.
        // The legacy horizon must report non-convergence and refuse fire; the
        // caller-supplied live material lifetime must produce the full long-flight
        // lead and drop, still bounded by the same fixed-point safety check.
        var slowProf = new BallisticSolver.Profile(roundId, 0.025D, 0.01D, 0.0D, true, "slow-lifetime");
        Vec3 slowCenter = new Vec3(60.0D, 0.0D, 0.0D);
        Vec3 slowVelocity = new Vec3(0.2D, 0.0D, 0.0D);
        AABB slowBounds = new AABB(59.5, -0.9, -0.5, 60.5, 0.9, 0.5);
        var boundedRequest = new BallisticSolver.Request(muzzle, axis, 3.0D, slowCenter, slowVelocity, slowBounds);
        BallisticSolver.Solution bounded = BallisticSolver.solve(boundedRequest, roundId, slowProf);
        if (bounded.mode() != BallisticSolver.Mode.FULL || bounded.converged() || bounded.allowsFire()
                || bounded.flightTicks() != BallisticSolver.DEFAULT_PREDICTION_TICKS) {
            h.fail("a flight beyond the legacy horizon must stay FULL for tracking but never allow fire: "
                    + bounded);
            return;
        }
        var lifetimeRequest = new BallisticSolver.Request(muzzle, axis, 3.0D, slowCenter, slowVelocity,
                slowBounds, 60);
        BallisticSolver.Solution extended = BallisticSolver.solve(lifetimeRequest, roundId, slowProf);
        double expectedX = slowCenter.x + slowVelocity.x * extended.flightTicks();
        double expectedY = BallisticSolver.dropAt(slowProf, extended.flightTicks(), slowProf.gravity());
        if (extended.mode() != BallisticSolver.Mode.FULL || !extended.converged() || !extended.allowsFire()
                || extended.flightTicks() <= BallisticSolver.DEFAULT_PREDICTION_TICKS
                || extended.flightTicks() > 60.0D
                || Math.abs(extended.aimPoint().x - expectedX) > 1.0E-6D
                || Math.abs(extended.aimPoint().y - expectedY) > 1.0E-6D) {
            h.fail("the material lifetime horizon must converge beyond 20 ticks with full lead and drop: "
                    + extended + " expectedX=" + expectedX + " expectedY=" + expectedY);
            return;
        }
        var unreachableRequest = new BallisticSolver.Request(muzzle, axis, 3.0D, new Vec3(1000.0D, 0.0D, 0.0D),
                Vec3.ZERO, new AABB(999.5, -0.9, -0.5, 1000.5, 0.9, 0.5), 60);
        BallisticSolver.Solution unreachable = BallisticSolver.solve(unreachableRequest, roundId, slowProf);
        if (unreachable.mode() != BallisticSolver.Mode.FULL || unreachable.converged()
                || unreachable.allowsFire() || unreachable.flightTicks() != 60.0D) {
            h.fail("an unreached range at the prediction horizon must be marked not converged and never fire: "
                    + unreachable);
            return;
        }
        if (BallisticSolver.hasProfile(roundId)) {
            h.fail("no round may be marked calibrated without real calibration data");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "autonomous_engagement")
    public static void autonomousCbcAutocannonRangeIsCappedAt64Blocks(GameTestHelper h) {
        if (CbcCannonMountStation.MAX_AUTONOMOUS_ENGAGEMENT_RANGE != 64.0D) {
            h.fail("autonomous CBC autocannon range cap must be 64 blocks");
            return;
        }
        if (CbcCannonMountStation.autonomousEngagementRange(10.0D, 100) != 64.0D
                || CbcCannonMountStation.autonomousEngagementRange(3.0D, 11) != 33.0D
                || CbcCannonMountStation.autonomousEngagementRange(0.0D, 60) != 0.0D
                || CbcCannonMountStation.autonomousEngagementRange(Double.NaN, 60) != 0.0D) {
            h.fail("CBC autocannon range must be min(material speed * projectile lifetime, 64), "
                    + "with invalid geometry disabled");
            return;
        }
        h.succeed();
    }

    @GameTest(template = "chair_test", batch = "autonomous_engagement")
    public static void autonomousRateQuotaAndScoreContract(GameTestHelper h) {
        double perTick = CbcCannonMountStation.NATIVE_ROUNDS_PER_TICK
                * CbcCannonMountStation.BASE_AUTONOMOUS_FIRE_RATE_FACTOR;
        if (Math.abs(perTick - 0.0625D) > 1.0E-12D) {
            h.fail("autonomous credit rate must be 0.0625 rounds/tick at factor 0.25: " + perTick);
            return;
        }
        double credit = 0.0D;
        int fired = 0;
        int ticks = 0;
        for (int i = 0; i < 160; i++) {
            credit = Math.min(CbcCannonMountStation.AUTONOMOUS_CREDIT_CAP, credit + perTick);
            ticks++;
            if (credit >= CbcCannonMountStation.AUTONOMOUS_CREDIT_CAP - 1.0E-9D) {
                credit = Math.max(0.0D, credit - CbcCannonMountStation.AUTONOMOUS_CREDIT_CAP);
                fired++;
                if (ticks != 16) {
                    h.fail("each autonomous shot must take exactly 16 ticks of credit, took " + ticks);
                    return;
                }
                ticks = 0;
            }
        }
        if (fired != 10) {
            h.fail("160 ticks at factor 0.25 must fund exactly 10 requests (75 rds/min), got " + fired);
            return;
        }
        // Cap: blocked ticks never bank more than one round.
        credit = 0.0D;
        for (int i = 0; i < 100; i++) {
            credit = Math.min(CbcCannonMountStation.AUTONOMOUS_CREDIT_CAP, credit + perTick);
        }
        if (Math.abs(credit - 1.0D) > 1.0E-12D) {
            h.fail("credit must cap at exactly one round");
            return;
        }
        // Deterministic score ordering and switch margin.
        EngagementScore best = new EngagementScore(2, 5.0D, 10.0D, 10.0D);
        EngagementScore lowerThreat = new EngagementScore(1, 1.0D, 1.0D, 1.0D);
        EngagementScore slower = new EngagementScore(2, 8.0D, 10.0D, 10.0D);
        EngagementScore longerFlight = new EngagementScore(2, 5.0D, 12.0D, 10.0D);
        EngagementScore weaker = new EngagementScore(2, 5.0D, 10.0D, 4.0D);
        if (best.compareTo(lowerThreat) >= 0 || best.compareTo(slower) >= 0 || best.compareTo(longerFlight) >= 0
                || weaker.compareTo(best) >= 0) {
            h.fail("EngagementScore ordering must be threat desc, response asc, flight asc, health asc");
            return;
        }
        if (!EngagementScore.clearlyBetter(new EngagementScore(3, 50, 5, 5), new EngagementScore(2, 1, 1, 1))
                || !EngagementScore.clearlyBetter(new EngagementScore(2, 29.0D, 5, 5), new EngagementScore(2, 40.0D, 1, 1))
                || EngagementScore.clearlyBetter(new EngagementScore(2, 30.0D, 5, 5), new EngagementScore(2, 40.0D, 1, 1))
                || EngagementScore.clearlyBetter(new EngagementScore(1, 1.0D, 1, 1), new EngagementScore(2, 40.0D, 1, 1))) {
            h.fail("clearlyBetter switch margin mismatch");
            return;
        }
        h.succeed();
    }

    private static ResourceLocation cbc(String path) {
        return ResourceLocation.fromNamespaceAndPath("createbigcannons", path);
    }

    @FunctionalInterface
    private interface ScoreFn {
        @Nullable
        EngagementScore score(SharedTrackTable.TrackView track, long gameTime);
    }

    /** Minimal neutral station used to exercise the allocator without a real mount. */
    private static final class FakeStation implements AutonomousStation {
        private final StationDescriptor descriptor;
        private ScoreFn score;

        private FakeStation(String id) {
            this.descriptor = new StationDescriptor(new StationId(id),
                    ResourceLocation.fromNamespaceAndPath("letitwalk_combat_walkers", "cbc_cannon_mount"),
                    TriggerGroup.AUTONOMOUS_1, ActivationMode.TOGGLE, true, true, AimSource.AUTONOMOUS);
        }

        @Override
        public StationDescriptor descriptor() {
            return descriptor;
        }

        @Override
        public ExecutionResult tick(StationTickContext context, TriggerIntent trigger) {
            return ExecutionResult.idle(ExecutionReason.NONE);
        }

        @Override
        @Nullable
        public EngagementScore scoreEngagement(ServerLevel level, SharedTrackTable.TrackView track, long gameTime) {
            return score.score(track, gameTime);
        }
    }
}
