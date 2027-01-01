package com.combatwalkers.armament.runtime;

import com.combatwalkers.armament.contract.AimIntent;
import com.combatwalkers.armament.contract.ArmamentReadout;
import com.combatwalkers.armament.contract.BallisticDiagnostic;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.ExecutionStatus;
import com.combatwalkers.armament.contract.FireReceipt;
import com.combatwalkers.armament.contract.LoadRequirement;
import com.combatwalkers.armament.contract.StationDescriptor;
import com.combatwalkers.armament.contract.StationFireControlReadout;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.StationReadout;
import com.combatwalkers.armament.contract.StationTickContext;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.TriggerIntent;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.station.ArmamentStations;
import com.combatwalkers.armament.station.HandStationDiscoveryContext;
import com.combatwalkers.armament.station.MountedStationDiscoveryContext;
import com.combatwalkers.armament.station.TriggerTracker;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.CombatWalkerState;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import com.combatwalkers.content.WalkerWeaponConfigCleanup;
import com.combatwalkers.content.WalkerEquipmentRules;
import com.combatwalkers.firecontrol.model.AssistAimState;
import com.combatwalkers.firecontrol.model.AssistTargetKey;
import com.combatwalkers.firecontrol.model.AssistTargetKind;
import com.combatwalkers.firecontrol.model.PilotAimInput;
import com.combatwalkers.firecontrol.policy.ActiveCombatWalkerPilotResolver;
import com.combatwalkers.firecontrol.policy.AutonomousStation;
import com.combatwalkers.firecontrol.policy.EngagementAllocator;
import com.combatwalkers.firecontrol.policy.EngagementPolicy;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.firecontrol.sensor.RadarGeometry;
import com.combatwalkers.firecontrol.sensor.RadarHudContact;
import com.combatwalkers.firecontrol.sensor.RadarHudSnapshot;
import com.combatwalkers.firecontrol.sensor.RadarMode;
import com.combatwalkers.firecontrol.sensor.RadarScan;
import com.combatwalkers.firecontrol.sensor.RadarSensor;
import com.combatwalkers.firecontrol.sensor.TargetCandidates;
import com.combatwalkers.firecontrol.sensor.TargetObservation;
import com.combatwalkers.firecontrol.track.AssistAimTracker;
import com.combatwalkers.firecontrol.track.SharedTrackTable;
import com.combatwalkers.network.CombatWalkerFireReceiptPayload;
import com.combatwalkers.missile.MissileTracker;
import com.combatwalkers.missile.MissileTarget;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.ToLongFunction;

/**
 * Server-side armament coordinator for combat walkers.
 *
 * <p>One runtime belongs to each walker core. It discovers logical weapon and
 * tool stations on the hands, derives trigger-group intent, applies the single
 * fire-control safety gate, feeds direct aim intent, ticks stations and
 * releases adapters that disappear. It knows no concrete firearm, tool,
 * vendor or block class.</p>
 */
public final class ArmamentCoordinator {
    private static final Map<WalkerCoreBlockEntity, Runtime> RUNTIMES =
            Collections.synchronizedMap(new WeakHashMap<>());

    private ArmamentCoordinator() {
    }

    /**
     * The single fire-control insurance check. A station is only authorized
     * through trigger intent produced while this returns true.
     */
    public static boolean fireControlAllowsFire(@Nullable CombatWalkerAccess access) {
        if (access == null || !access.isFireControlArmed()) return false;
        CombatWalkerState combat = access.getCombatWalkerState();
        return combat != null && !combat.isOverheated();
    }

    /**
     * Production tick entry, called from the walker core after its combat
     * resource updates.
     */
    public static void tick(@Nullable WalkerCoreBlockEntity core) {
        if (core == null || !(core.getLevel() instanceof ServerLevel server)) {
            return;
        }
        if (core.isRemoved()) {
            release(core);
            return;
        }
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            release(core);
            return;
        }
        CombatWalkerState combat = access.getCombatWalkerState();
        if (combat == null || combat.isDestroyed()) {
            release(core);
            return;
        }
        // A native mount or borehead needs no saved configuration. Start discovery
        // even before a proxy menu has been opened. Empty state is omitted from NBT.
        WalkerWeaponState state = access.getOrCreateWeaponState();
        if (state == null) {
            release(core);
            return;
        }
        // Drop saved hand/cannon filters whose physical block is gone. Block
        // hooks do this immediately; this per-tick pass is the fallback for
        // removals that bypass them and runs only on real Sable walkers.
        WalkerWeaponConfigCleanup.pruneMissing(core, server, state,
                pos -> ArmamentStations.isLiveCannonMountAt(server, pos));
        Runtime runtime = RUNTIMES.computeIfAbsent(core, ignored -> new Runtime());
        runtime.tick(server, core, access, state, combat);
    }

    /**
     * Direct one-hand entry retained as a compatibility facade for focused
     * regression tests of station execution. Production always uses
     * {@link #tick(WalkerCoreBlockEntity)} and its stateful trigger tracker.
     * This entry still derives authorization through the same coordinator gate
     * but keeps no edge or toggle memory across separate calls; both
     * first-phase adapters are HOLD stations, so production semantics live in
     * the per-walker runtime above.
     */
    public static ExecutionResult tickHand(ServerLevel level, WalkerCoreBlockEntity core,
                                           CombatWalkerAccess access, WalkerWeaponState state,
                                           int side, BlockPos handPos, long gameTime) {
        if (level == null || core == null || access == null || state == null || handPos == null) {
            return ExecutionResult.idle(ExecutionReason.NO_WEAPON);
        }
        HandStationDiscoveryContext discovery = new HandStationDiscoveryContext(
                level, core, access, state, side, handPos);
        List<WeaponStation> stations = ArmamentStations.resolveHand(discovery);
        if (stations.isEmpty()) {
            return ExecutionResult.idle(ExecutionReason.NO_WEAPON);
        }
        WeaponStation station = stations.get(0);
        TriggerTracker tracker = new TriggerTracker();
        TriggerIntent trigger = tracker.update(
                station.descriptor().triggerGroup(),
                isHeld(access, station.descriptor().triggerGroup(), gameTime),
                fireControlAllowsFire(access));
        StationTickContext context = new StationTickContext(
                level, core, access, gameTime, AimIntent.fromNullable(access.getAimTarget(gameTime)));
        ExecutionResult result = station.tick(context, trigger);
        if (result.stateChanged()) {
            core.setChanged();
        }
        return result;
    }

    public static void clearAll() {
        List<Map.Entry<WalkerCoreBlockEntity, Runtime>> detached;
        synchronized (RUNTIMES) {
            detached = new ArrayList<>(RUNTIMES.entrySet());
            RUNTIMES.clear();
        }
        for (Map.Entry<WalkerCoreBlockEntity, Runtime> entry : detached) {
            entry.getValue().detachAll(entry.getKey());
        }
        ArmamentStations.clearMountedRegistry();
    }

    /**
     * Deterministically releases one core's armed stations and runtime before
     * the core disappears. Called from block-entity removal/invalidation
     * (including chunk unload, which vanilla performs through
     * {@code setRemoved()}) and from combat destruction, so takeover never
     * depends on a later station tick or on garbage collection of the weak
     * runtime table key.
     */
    public static void release(@Nullable WalkerCoreBlockEntity core) {
        if (core == null) {
            return;
        }
        Runtime runtime;
        synchronized (RUNTIMES) {
            runtime = RUNTIMES.remove(core);
        }
        if (runtime != null) {
            runtime.detachAll(core);
        }
    }

    /**
     * Releases every runtime whose core belongs to an unloading server level.
     * Per-core removal already covers chunk unload; this is the deterministic
     * dimension/server-level backstop for cores whose unload hooks are skipped
     * by a host mod.
     */
    public static void releaseLevel(@Nullable ServerLevel level) {
        if (level == null) {
            return;
        }
        List<Map.Entry<WalkerCoreBlockEntity, Runtime>> detached = new ArrayList<>();
        synchronized (RUNTIMES) {
            var iterator = RUNTIMES.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<WalkerCoreBlockEntity, Runtime> entry = iterator.next();
                if (entry.getKey().getLevel() == level) {
                    detached.add(entry);
                    iterator.remove();
                }
            }
        }
        for (Map.Entry<WalkerCoreBlockEntity, Runtime> entry : detached) {
            entry.getValue().detachAll(entry.getKey());
        }
    }

    /**
     * Latest transient radar display snapshot for one walker, or null when
     * radar is inactive or the runtime has been released.
     */
    @Nullable
    public static RadarHudSnapshot radarSnapshot(@Nullable WalkerCoreBlockEntity core) {
        if (core == null) {
            return null;
        }
        Runtime runtime;
        synchronized (RUNTIMES) {
            runtime = RUNTIMES.get(core);
        }
        return runtime == null ? null : runtime.radarHud;
    }

    @Nullable
    public static MissileTracker missileTracker(WalkerCoreBlockEntity core) {
        Runtime runtime = RUNTIMES.get(core);
        return runtime == null ? null : runtime.missiles;
    }

    /**
     * True while this walker's own missile radar controller is gating the
     * missile lock system (installed, seated pilot, server tick active).
     */
    public static boolean missileRadarActive(@Nullable WalkerCoreBlockEntity core) {
        if (core == null) {
            return false;
        }
        Runtime runtime;
        synchronized (RUNTIMES) {
            runtime = RUNTIMES.get(core);
        }
        return runtime != null && runtime.missileRadarActive;
    }

    public static void switchMissileTarget(WalkerCoreBlockEntity core, ServerPlayer pilot, int entityId) {
        MissileTracker missiles = missileTracker(core);
        if (missiles != null) missiles.prefer(pilot, entityId);
    }

    /** Package-private seam for lifecycle tests that inject a real-station runtime. */
    static void installRuntimeForTest(WalkerCoreBlockEntity core, Runtime runtime) {
        synchronized (RUNTIMES) {
            RUNTIMES.put(core, runtime);
        }
    }

    private static boolean isHeld(CombatWalkerAccess access, TriggerGroup group, long gameTime) {
        return (access.pilotTriggerMask(gameTime) & group.bit()) != 0;
    }

    static final class Runtime {
        private record RadarKnown(TargetObservation observation, long lastSeenTick) {
        }

        private final ToLongFunction<ServerLevel> mountedRevision;
        private final Function<MountedStationDiscoveryContext, List<WeaponStation>> mountedDiscovery;
        private final TriggerTracker triggers = new TriggerTracker();
        private final Map<StationId, WeaponStation> stations = new LinkedHashMap<>();
        // Event-fed mounted stations stay resident until a lifecycle revision
        // says the active mount set changed.
        private final Map<StationId, WeaponStation> mountedStations = new LinkedHashMap<>();
        private final AssistAimTracker assistAim = new AssistAimTracker();
        /** Shared, in-memory track table of this walker (§14.5). */
        private final SharedTrackTable tracks = new SharedTrackTable();
        private RadarMode radarModeSeen = RadarMode.DEFAULT_MODE;
        private final Map<AssistTargetKey, RadarKnown> radarKnown = new LinkedHashMap<>();
        @Nullable
        private RadarScan radarScan;
        @Nullable
        private RadarHudSnapshot radarHud;
        private boolean missileRadarActive;
        private final EngagementAllocator allocator = new EngagementAllocator();
        private final MissileTracker missiles = new MissileTracker();
        private final FireReceiptCollector fireReceipts = new FireReceiptCollector();
        private long lastScanTick = Long.MIN_VALUE;
        private long scanCount;
        private long mountedRevisionSeen = Long.MIN_VALUE;
        private long structureSignatureSeen = Long.MIN_VALUE;
        private WalkerWeaponState weaponStateSeen;
        private long cannonConfigRevisionSeen = Long.MIN_VALUE;
        private long triggerResetRevisionSeen = Long.MIN_VALUE;

        Runtime() {
            this(ArmamentStations::mountedRevision, ArmamentStations::resolveMounted);
        }

        Runtime(ToLongFunction<ServerLevel> mountedRevision,
                Function<MountedStationDiscoveryContext, List<WeaponStation>> mountedDiscovery) {
            this.mountedRevision = Objects.requireNonNull(mountedRevision, "mountedRevision");
            this.mountedDiscovery = Objects.requireNonNull(mountedDiscovery, "mountedDiscovery");
        }

        void tick(ServerLevel server, WalkerCoreBlockEntity core, CombatWalkerAccess access,
                  WalkerWeaponState state, CombatWalkerState combat) {
            Map<StationId, WeaponStation> discovered = new LinkedHashMap<>();
            WalkerWeaponSystem.HandSlots hands = WalkerWeaponSystem.handSlots(core);
            for (int side = 0; side < WalkerWeaponSystem.HAND_COUNT; side++) {
                BlockPos handPos = hands.hand(side);
                if (handPos == null) {
                    continue;
                }
                HandStationDiscoveryContext discovery = new HandStationDiscoveryContext(
                        server, core, access, state, side, handPos);
                for (WeaponStation candidate : ArmamentStations.resolveHand(discovery)) {
                    StationId id = candidate.descriptor().id();
                    WeaponStation existing = stations.get(id);
                    // The logical side can stay the same across a hand replacement.
                    // Each adapter checks the physical bindings it retains.
                    boolean mountedOwner = existing != null && mountedStations.get(id) == existing;
                    WeaponStation selected = existing != null && !mountedOwner
                            && existing.hasSameAdapterIdentity(candidate) ? existing : candidate;
                    discovered.putIfAbsent(id, selected);
                }
            }
            long mountedRevisionNow = mountedRevision.applyAsLong(server);
            long cannonConfigRevisionNow = state.cannonConfigRevision();
            if (mountedRevisionNow != mountedRevisionSeen
                    || core.structureSignature != structureSignatureSeen
                    || state != weaponStateSeen
                    || cannonConfigRevisionNow != cannonConfigRevisionSeen) {
                mountedRevisionSeen = mountedRevisionNow;
                structureSignatureSeen = core.structureSignature;
                weaponStateSeen = state;
                cannonConfigRevisionSeen = cannonConfigRevisionNow;
                if (refreshMountedStations(server, core, access)) {
                    // Added, removed or rebound mounted stations (mount
                    // lifecycle event or a cannon binding/filter revision):
                    // keep the raw button state but drop every latch so a
                    // held group key cannot fabricate a press for a freshly
                    // bound group. A filter-only change resolves to the same
                    // descriptor, so the cached adapter is kept and latches
                    // survive untouched.
                    triggers.clearLatches();
                }
            }
            for (WeaponStation station : mountedStations.values()) {
                discovered.putIfAbsent(station.descriptor().id(), station);
            }

            for (Map.Entry<StationId, WeaponStation> previous : stations.entrySet()) {
                WeaponStation next = discovered.get(previous.getKey());
                if (next != previous.getValue()) {
                    previous.getValue().onDetached(core);
                }
            }
            stations.clear();
            stations.putAll(discovered);

            long resetRevisionNow = access.triggerResetRevision();
            if (resetRevisionNow != triggerResetRevisionSeen) {
                // Release-all, safety lock, seat change, re-read: forget every
                // raw button state and latch before deriving this tick's intent.
                triggerResetRevisionSeen = resetRevisionNow;
                triggers.reset();
            }

            boolean authorized = fireControlAllowsFire(access);
            // Installed controllers reserve their fixed CPU/PG first; weapon
            // stations use the remaining budget. A station that does not fit
            // reserves nothing and receives no authorized trigger.
            WalkerEquipmentRules.Snapshot equipment = WalkerEquipmentRules.resolve(core);
            if (stations.isEmpty() && equipment.isEmpty() && !authorized) {
                // Keep discovery revisions, but don't run targeting or enumerate
                // online pilots for an idle, unequipped walker.
                if (combat.setLoadReservations(0.0D, 0.0D)) {
                    core.setChanged();
                }
                access.setAssistAimEnabled(false);
                access.clearAssistAim();
                access.clearArmamentReadout();
                triggers.reset();
                assistAim.reset();
                tracks.clear();
                allocator.clear();
                clearRadar();
                return;
            }
            LoadRequirement equipmentLoad = equipment.load();
            LoadAdmission.Result reservation = LoadAdmission.evaluateReserving(stations.values(),
                    equipmentLoad.cpu(), equipmentLoad.powerGrid(),
                    combat.maxCpu(), combat.maxPowerGrid());
            boolean dirty = combat.setLoadReservations(reservation.cpu(), reservation.powerGrid());
            // The optical radar controller gates the circular radar HUD and the
            // autonomous-fire radar system; the missile radar controller gates
            // only the missile lock system. Both are separate equipment slots.
            boolean opticalRadar = equipment.hasRadar();
            boolean missileRadar = equipment.hasMissileRadar();
            boolean auxiliaryLockController = equipment.hasAuxiliaryLock();
            long gameTime = server.getGameTime();
            EngagementPolicy policy = EngagementPolicy.fromConfig();
            AimIntent directAim = AimIntent.fromNullable(access.getAimTarget(gameTime));
            if (!auxiliaryLockController && access.isAssistAimEnabled()) {
                access.setAssistAimEnabled(false);
            }
            boolean freshInput = access.hasFreshPilotTriggerInput(gameTime);
            int triggerMask = access.pilotTriggerMask(gameTime);
            Map<TriggerGroup, TriggerIntent> intents = new EnumMap<>(TriggerGroup.class);
            for (TriggerGroup group : TriggerGroup.values()) {
                TriggerIntent intent;
                if (freshInput) {
                    // Raw held state drives edges even while safety-locked;
                    // TriggerIntent applies authorization to activation.
                    intent = triggers.update(group, (triggerMask & group.bit()) != 0, authorized);
                } else {
                    // Stale or regressed input: stop every group, clear latches,
                    // keep the last known held state to avoid fabricated presses.
                    intent = triggers.updateSuspended(group, authorized);
                }
                intents.put(group, intent);
            }
            Map<StationId, TriggerIntent> stationTriggers = new LinkedHashMap<>();
            for (WeaponStation station : stations.values()) {
                TriggerIntent trigger = intents.get(station.descriptor().triggerGroup());
                if (!reservation.isAdmitted(station.descriptor().id())) {
                    trigger = new TriggerIntent(trigger.group(), trigger.held(), trigger.pressed(), trigger.released(),
                            trigger.toggledOn(), false);
                }
                stationTriggers.put(station.descriptor().id(), trigger);
            }
            // ---- Autonomous engagement (§14.3–14.6) --------------------------
            PilotAimInput pilotInput = access.getPilotAimInput(gameTime);
            UUID pilotId = pilotInput == null ? null : pilotInput.pilotId();
            List<AutonomousStation> participants = new ArrayList<>();
            for (WeaponStation station : stations.values()) {
                StationDescriptor descriptor = station.descriptor();
                if (!descriptor.aimSource().isAutonomous() || !(station instanceof AutonomousStation autonomous)) {
                    continue;
                }
                TriggerIntent trigger = stationTriggers.get(descriptor.id());
                boolean stationAuthorized = trigger.authorized() && reservation.isAdmitted(descriptor.id());
                if (stationAuthorized && trigger.activeFor(descriptor.activationMode())) {
                    participants.add(autonomous);
                }
            }
            if (!opticalRadar) {
                // Autonomous stations require the optical radar controller.
                // No radar scan, no target allocation and no fire.
                participants.clear();
            }
            // One radar sensor per walker feeds the HUD even without weapons,
            // and feeds autonomous stations only while they are authorized and
            // trigger-active. IFF uses actual seat occupancy with the recent
            // authenticated input as fallback.
            RadarMode radarMode = state.radarMode();
            if (radarMode != radarModeSeen) {
                radarModeSeen = radarMode;
                // Changing the scope sweep must not drop the pilot's designated target.
                clearRadarSweep();
            }
            RadarCapability radarCapability = radarMode.capability();
            var seatedPilot = opticalRadar || missileRadar
                    ? ActiveCombatWalkerPilotResolver.findActivePilot(server, core.walkerId()) : null;
            UUID iffPilotId = seatedPilot != null ? seatedPilot.getUUID() : pilotId;
            boolean radarActive = opticalRadar && (seatedPilot != null || !participants.isEmpty());
            boolean sweep = radarActive && (lastScanTick == Long.MIN_VALUE || gameTime < lastScanTick
                    || gameTime - lastScanTick >= radarCapability.scanIntervalTicks());
            boolean missileRadarActive = missileRadar && !combat.isOverheated() && seatedPilot instanceof ServerPlayer;
            this.missileRadarActive = missileRadarActive;
            boolean assist = authorized && auxiliaryLockController && access.isAssistAimEnabled()
                    && pilotInput != null && pilotInput.validAt(gameTime, CombatWalkerAccess.AIM_TIMEOUT_TICKS);

            // Register both observation windows before the missile tracker adds its own
            // (only on acquisition ticks). The first consumer performs the combined query.
            TargetCandidates candidates = new TargetCandidates(server, core, policy);
            if (assist) candidates.include(pilotInput.origin(), AssistAimTracker.MAX_RANGE);
            if (sweep) candidates.include(RadarGeometry.frame(server, core).origin(), radarCapability.range());
            Map<StationId, MissileTarget> missileAssignments;
            if (missileRadarActive && seatedPilot instanceof ServerPlayer driver) {
                missileAssignments = missiles.update(server, core, driver, policy, state, stations.values(),
                        reservation, candidates);
            } else {
                missiles.clear();
                missileAssignments = Map.of();
            }

            AssistAimState assistState = null;
            if (assist) {
                // The crosshair uses every eligible observation, even when the shared table fills up.
                List<TargetObservation> observations = candidates.observations(
                        pilotInput.origin(), AssistAimTracker.MAX_RANGE, pilotId);
                for (TargetObservation observation : observations) tracks.observe(gameTime, observation);
                assistState = assistAim.update(server, core, pilotInput, tracks, observations, gameTime);
            } else {
                assistAim.reset();
            }
            access.setAssistAimState(assistState);
            AimIntent assistedAim = assistState == null ? null : new AimIntent.Assisted(
                    assistState.aimPoint(), assistState.velocityPerTick(), assistState.observerEye());
            tracks.advance(gameTime);
            if (!radarActive) {
                clearRadarSweep();
            } else if (sweep) {
                lastScanTick = gameTime;
                scanRadarTargets(server, core, iffPilotId, gameTime, policy, radarCapability, candidates);
            }
            Map<StationId, SharedTrackTable.TrackView> assigned;
            if (participants.isEmpty()) {
                // allocate(..., empty participants) already cleared every
                // reservation. Do not snapshot tracks or run IFF queries when
                // no autonomous station can consume the result.
                allocator.clear();
                assigned = Map.of();
            } else {
                assigned = allocator.allocate(server, gameTime,
                        engageableTracks(server, core, iffPilotId, gameTime, policy), participants);
            }
            List<StationFireControlReadout> fireControl = new ArrayList<>();
            List<StationReadout> displayReadouts = new ArrayList<>();
            for (WeaponStation station : stations.values()) {
                StationDescriptor descriptor = station.descriptor();
                TriggerIntent trigger = stationTriggers.get(descriptor.id());
                // A previous hand may have reached the heat limit this tick.
                // Still tick locked adapters to silence CBC and spin down tools.
                if (trigger.authorized() && combat.isOverheated()) {
                    trigger = new TriggerIntent(trigger.group(), trigger.held(), trigger.pressed(), trigger.released(),
                            false, false);
                }
                boolean admitted = reservation.isAdmitted(descriptor.id());
                AimIntent stationAim = assistedAim != null && station.descriptor().supportsAimAssist()
                        ? assistedAim : directAim;
                SharedTrackTable.TrackView assignedTrack = assigned.get(descriptor.id());
                if (assignedTrack != null
                        && (!policy.isEngageable(server, core, iffPilotId,
                                assignedTrack.key())
                        || !radarAllows(server, core, assignedTrack.key()))) {
                    assignedTrack = null;
                }
                StationTickContext context = new StationTickContext(
                        server, core, access, gameTime, stationAim, assignedTrack,
                        fireReceipts.sinkFor(descriptor.id().value(), gameTime), missileAssignments.get(descriptor.id()));
                ExecutionResult result = station.tick(context, trigger);
                dirty |= result.stateChanged();
                StationReadout stationReadout = station.readout();
                if (stationReadout != null) {
                    displayReadouts.add(stationReadout);
                    fireControl.add(fireControlReadout(stationReadout, descriptor, admitted, result,
                            assignedTrack, station.ballisticDiagnostic()));
                }
            }
            // Wireless fire is resolved at level tick end. Grant permission only
            // after all heat-producing stations have settled, regardless of pilot input.
            if (combat.isOverheated()) {
                if (authorized) {
                    triggers.clearLatches();
                    assistAim.reset();
                    access.clearAssistAim();
                    allocator.clear();
                    this.missileRadarActive = false;
                    missiles.clear();
                }
            } else {
                for (WeaponStation station : mountedStations.values()) {
                    if (station instanceof com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStation mount
                            && mount.proxyPos() != null && reservation.isAdmitted(station.descriptor().id())) {
                        com.combatwalkers.autonomy.AutonomousFireControl.admit(server, mount.proxyPos(), core.walkerId());
                    }
                }
            }
            publishReadout(access, displayReadouts, fireControl);
            List<FireReceipt> emittedReceipts = fireReceipts.drain();
            if (pilotId != null) {
                for (FireReceipt receipt : emittedReceipts) {
                    CombatWalkerFireReceiptPayload.enqueue(pilotId, receipt);
                }
            }
            if (dirty) {
                core.setChanged();
            }
        }

        /**
         * Publishes the display snapshot of the stations that settled this
         * tick. The readout is a transient presentation value: it is only
         * written when the collected snapshot differs from the stored one,
         * and cleared when no station contributes one (no stations, all
         * omitted, cleared or destroyed).
         */
        private void publishReadout(CombatWalkerAccess access, List<StationReadout> collected,
                                    List<StationFireControlReadout> fireControl) {
            ArmamentReadout current = access.getArmamentReadout();
            if (collected.isEmpty()) {
                if (current != null) {
                    access.clearArmamentReadout();
                }
                return;
            }
            collected.sort(Comparator.comparing(StationReadout::stationKey));
            List<StationFireControlReadout> fireControlSorted = new ArrayList<>(fireControl);
            fireControlSorted.sort(Comparator.comparing(StationFireControlReadout::stationKey));
            ArmamentReadout desired = new ArmamentReadout(collected, fireControlSorted);
            if (!desired.equals(current)) {
                access.setArmamentReadout(desired);
            }
        }

        /**
         * Tracks eligible for allocation this tick. Dead, removed, spectator
         * or otherwise non-engageable targets are removed before the allocator
         * ranks candidates, so a vanished target cannot keep its station
         * sticky for the rest of the sensor cycle: the station switches to the
         * next qualifying target on the very next tick.
         */
        private List<SharedTrackTable.TrackView> engageableTracks(ServerLevel server, WalkerCoreBlockEntity core,
                                                                    @Nullable UUID pilotId,
                                                                    long gameTime,
                                                                    EngagementPolicy policy) {
            List<SharedTrackTable.TrackView> eligible = new ArrayList<>();
            for (SharedTrackTable.TrackView view : tracks.snapshot(gameTime)) {
                if (policy.isEngageable(server, core, pilotId, view.key())
                        && radarAllows(server, core, view.key())) {
                    eligible.add(view);
                }
            }
            return eligible;
        }

        private static StationFireControlReadout fireControlReadout(StationReadout readout,
                                                                     StationDescriptor descriptor, boolean admitted,
                                                                     ExecutionResult result,
                                                                     @Nullable SharedTrackTable.TrackView track,
                                                                     @Nullable BallisticDiagnostic ballisticDiagnostic) {
            ExecutionStatus status = result.status();
            ExecutionReason reason = result.reason();
            if (!admitted) {
                status = ExecutionStatus.BLOCKED;
                reason = ExecutionReason.ADMISSION_DENIED;
            }
            AssistTargetKind targetKind = track == null ? null : track.kind();
            String targetNameKey = track == null ? "" : track.nameKey();
            SharedTrackTable.State trackState = track == null ? null : track.state();
            return new StationFireControlReadout(readout.stationKey(), readout.nameKey(), readout.nameArgs(),
                    descriptor.aimSource(), descriptor.triggerGroup(), descriptor.activationMode(), admitted,
                    status, reason, targetKind, targetNameKey, trackState, ballisticDiagnostic);
        }

        /** Diagnostic scan counter (incremented once per look-around scan). */
        long scanCount() {
            return scanCount;
        }

        /**
         * Reconciles cached mounted adapters only when CBC's lifecycle feed
         * reports a change. An unchanged station keeps its instance (and
         * takeover actuator state); a candidate with a different descriptor,
         * load requirement or full adapter hardware identity (such as a CBC
         * cannon Head material/parts) replaces it. Removed or replaced stations
         * are detached exactly once here.
         *
         * @return true when the mounted station set, one of its descriptors or
         *         a cached adapter instance changed and trigger latches must reset
         */
        private boolean refreshMountedStations(ServerLevel server, WalkerCoreBlockEntity core,
                                               CombatWalkerAccess access) {
            Map<StationId, StationDescriptor> before = descriptorsOf(mountedStations);
            Map<StationId, WeaponStation> refreshed = new LinkedHashMap<>();
            boolean replaced = false;
            MountedStationDiscoveryContext mounted = new MountedStationDiscoveryContext(server, core, access);
            for (WeaponStation candidate : mountedDiscovery.apply(mounted)) {
                StationId id = candidate.descriptor().id();
                WeaponStation existing = mountedStations.get(id);
                WeaponStation selected = existing != null
                        && existing.hasSameAdapterIdentity(candidate) ? existing : candidate;
                if (existing != null && selected != existing) {
                    replaced = true;
                }
                refreshed.putIfAbsent(id, selected);
            }
            for (Map.Entry<StationId, WeaponStation> old : mountedStations.entrySet()) {
                if (refreshed.get(old.getKey()) != old.getValue()) {
                    old.getValue().onDetached(core);
                    allocator.clearStation(old.getKey().value());
                    if (stations.get(old.getKey()) == old.getValue()) {
                        stations.remove(old.getKey());
                    }
                }
            }
            mountedStations.clear();
            mountedStations.putAll(refreshed);
            return replaced || !before.equals(descriptorsOf(mountedStations));
        }

        /**
         * One shared radar cycle: spherical range plus horizontal forward FOV,
         * IFF-filtered, capped and sorted deterministically. Observed targets
         * are merged into the general track table directly; radar deliberately
         * does not call {@link SharedTrackTable#endScan}, which would mark a
         * crosshair-only target outside the radar sector as lost.
         */
        private void scanRadarTargets(ServerLevel server, WalkerCoreBlockEntity core,
                                      @Nullable UUID pilotId, long gameTime,
                                      EngagementPolicy policy, RadarCapability capability, TargetCandidates candidates) {
            RadarScan scan = RadarSensor.scan(server, core, capability, pilotId, null,
                    policy, gameTime, candidates);
            for (TargetObservation observation : scan.observations().values()) {
                if (observation.relation().canLock()) tracks.observe(gameTime, observation);
            }
            radarScan = scan;
            updateRadarHud(scan, server, core, pilotId, policy);
            scanCount++;
        }

        private void updateRadarHud(RadarScan scan, ServerLevel server, WalkerCoreBlockEntity core,
                                    @Nullable UUID pilotId, EngagementPolicy policy) {
            long now = scan.gameTime();
            radarKnown.entrySet().removeIf(entry ->
                    now - entry.getValue().lastSeenTick() > SharedTrackTable.LOST_TIMEOUT_TICKS);
            for (Map.Entry<AssistTargetKey, TargetObservation> entry : scan.observations().entrySet()) {
                radarKnown.put(entry.getKey(), new RadarKnown(entry.getValue(), now));
            }
            List<RadarHudContact> contacts = new ArrayList<>();
            for (TargetObservation observation : scan.observations().values()) {
                RadarHudContact contact = hudContact(scan, observation, true);
                if (contact != null) {
                    contacts.add(contact);
                }
            }
            int maxTracks = scan.capability().maxTracks();
            if (contacts.size() < maxTracks) {
                for (Map.Entry<AssistTargetKey, RadarKnown> entry : radarKnown.entrySet()) {
                    if (contacts.size() >= maxTracks) {
                        break;
                    }
                    if (scan.observes(entry.getKey())) {
                        continue;
                    }
                    TargetObservation observation = entry.getValue().observation();
                    // A changed IFF must not linger on the scope as a predicted target.
                    if (policy.identify(server, core, pilotId, observation.key()) != observation.relation()) continue;
                    if (!scan.capability().inEnvelope(scan.origin(), scan.forward(), observation.center())) {
                        continue;
                    }
                    RadarHudContact contact = hudContact(scan, observation, false);
                    if (contact != null) {
                        contacts.add(contact);
                    }
                }
            }
            radarHud = new RadarHudSnapshot(scan.capability().range(), scan.capability().fovDegrees(),
                    scan.frameYaw(), contacts);
        }

        @Nullable
        private static RadarHudContact hudContact(RadarScan scan, TargetObservation observation, boolean observed) {
            RadarCapability.RadarProjection projection = scan.capability().project(
                    scan.origin(), scan.forward(), observation.center());
            if (projection == null) {
                return null;
            }
            float right = (float) Math.max(-1.0D, Math.min(1.0D, projection.right()));
            float forward = (float) Math.max(-1.0D, Math.min(1.0D, projection.forward()));
            return new RadarHudContact(observation.key().kind(), right, forward, observed, observation.relation());
        }

        private boolean radarAllows(ServerLevel server, WalkerCoreBlockEntity core, AssistTargetKey key) {
            RadarScan scan = radarScan;
            return scan != null && scan.observes(key) && scan.stillInEnvelope(server, core, key);
        }

        private void clearRadar() {
            missileRadarActive = false;
            missiles.clear();
            clearRadarSweep();
        }

        private void clearRadarSweep() {
            radarScan = null;
            radarHud = null;
            radarKnown.clear();
            lastScanTick = Long.MIN_VALUE;
        }

        private static Map<StationId, StationDescriptor> descriptorsOf(Map<StationId, WeaponStation> source) {
            Map<StationId, StationDescriptor> descriptors = new LinkedHashMap<>();
            for (Map.Entry<StationId, WeaponStation> entry : source.entrySet()) {
                descriptors.put(entry.getKey(), entry.getValue().descriptor());
            }
            return descriptors;
        }

        void detachAll(WalkerCoreBlockEntity core) {
            for (WeaponStation station : stations.values()) {
                station.onDetached(core);
            }
            stations.clear();
            mountedStations.clear();
            triggers.reset();
            assistAim.reset();
            tracks.clear();
            clearRadar();
            radarModeSeen = RadarMode.DEFAULT_MODE;
            allocator.clear();
            fireReceipts.clear();
            mountedRevisionSeen = Long.MIN_VALUE;
            structureSignatureSeen = Long.MIN_VALUE;
            weaponStateSeen = null;
            cannonConfigRevisionSeen = Long.MIN_VALUE;
            triggerResetRevisionSeen = Long.MIN_VALUE;
            if (core instanceof CombatWalkerAccess access) {
                CombatWalkerState combat = access.getCombatWalkerState();
                if (combat != null && combat.setLoadReservations(0.0D, 0.0D)) {
                    core.setChanged();
                }
                access.clearAssistAim();
                access.clearArmamentReadout();
            }
        }
    }
}
