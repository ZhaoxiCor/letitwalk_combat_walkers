package com.combatwalkers.armament.runtime;

import com.combatwalkers.armament.contract.AimIntent;
import com.combatwalkers.armament.contract.ArmamentReadout;
import com.combatwalkers.armament.contract.ExecutionReason;
import com.combatwalkers.armament.contract.ExecutionResult;
import com.combatwalkers.armament.contract.StationDescriptor;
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
import com.combatwalkers.firecontrol.model.AssistAimState;
import com.combatwalkers.firecontrol.model.PilotAimInput;
import com.combatwalkers.firecontrol.track.AssistAimTracker;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
        return access != null && access.isFireControlArmed();
    }

    /**
     * Production tick entry, called from the walker core after its combat
     * resource updates.
     */
    public static void tick(@Nullable WalkerCoreBlockEntity core) {
        if (core == null || !(core.getLevel() instanceof ServerLevel server)) {
            return;
        }
        Runtime runtime = RUNTIMES.get(core);
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            if (runtime != null) {
                runtime.detachAll(core);
                RUNTIMES.remove(core);
            }
            return;
        }
        CombatWalkerState combat = access.getCombatWalkerState();
        WalkerWeaponState state = access.getWeaponState();
        if (combat == null || combat.isDestroyed() || state == null) {
            if (runtime != null) {
                runtime.detachAll(core);
                RUNTIMES.remove(core);
            }
            return;
        }
        runtime = RUNTIMES.computeIfAbsent(core, ignored -> new Runtime());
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
        synchronized (RUNTIMES) {
            for (Map.Entry<WalkerCoreBlockEntity, Runtime> entry : RUNTIMES.entrySet()) {
                entry.getValue().detachAll(entry.getKey());
            }
            RUNTIMES.clear();
        }
        ArmamentStations.clearMountedRegistry();
    }

    private static boolean isHeld(CombatWalkerAccess access, TriggerGroup group, long gameTime) {
        return (access.pilotTriggerMask(gameTime) & group.bit()) != 0;
    }

    static final class Runtime {
        private final ToLongFunction<ServerLevel> mountedRevision;
        private final Function<MountedStationDiscoveryContext, List<WeaponStation>> mountedDiscovery;
        private final TriggerTracker triggers = new TriggerTracker();
        private final Map<StationId, WeaponStation> stations = new LinkedHashMap<>();
        // Event-fed mounted stations stay resident until a lifecycle revision
        // says the active mount set changed.
        private final Map<StationId, WeaponStation> mountedStations = new LinkedHashMap<>();
        private final AssistAimTracker assistAim = new AssistAimTracker();
        private long mountedRevisionSeen = Long.MIN_VALUE;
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
                for (WeaponStation station : ArmamentStations.resolveHand(discovery)) {
                    discovered.putIfAbsent(station.descriptor().id(), station);
                }
            }
            long mountedRevisionNow = mountedRevision.applyAsLong(server);
            long cannonConfigRevisionNow = state.cannonConfigRevision();
            if (mountedRevisionNow != mountedRevisionSeen
                    || cannonConfigRevisionNow != cannonConfigRevisionSeen) {
                mountedRevisionSeen = mountedRevisionNow;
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
                if (next == null
                        || !next.descriptor().driverId().equals(previous.getValue().descriptor().driverId())) {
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
            // Derived, idempotent reservations. A station that does not fit
            // reserves nothing and receives no authorized trigger; existing
            // zero-load hand stations are unaffected.
            LoadAdmission.Result reservation = LoadAdmission.evaluate(stations.values(),
                    combat.maxCpu(), combat.maxPowerGrid());
            boolean dirty = combat.setLoadReservations(reservation.cpu(), reservation.powerGrid());
            long gameTime = server.getGameTime();
            AimIntent directAim = AimIntent.fromNullable(access.getAimTarget(gameTime));
            AssistAimState assistState = null;
            if (authorized && access.isAssistAimEnabled()) {
                PilotAimInput input = access.getPilotAimInput(gameTime);
                if (input != null && input.validAt(gameTime, CombatWalkerAccess.AIM_TIMEOUT_TICKS)) {
                    assistState = assistAim.update(server, core, input);
                } else {
                    assistAim.reset();
                }
            } else {
                assistAim.reset();
            }
            access.setAssistAimState(assistState);
            AimIntent assistedAim = assistState == null ? null : new AimIntent.Assisted(
                    assistState.aimPoint(), assistState.velocityPerTick(), assistState.observerEye());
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
            for (WeaponStation station : stations.values()) {
                TriggerIntent trigger = intents.get(station.descriptor().triggerGroup());
                if (!reservation.isAdmitted(station.descriptor().id())) {
                    trigger = new TriggerIntent(trigger.group(), trigger.held(), trigger.pressed(), trigger.released(),
                            trigger.toggledOn(), false);
                }
                AimIntent stationAim = assistedAim != null && station.descriptor().supportsAimAssist()
                        ? assistedAim : directAim;
                StationTickContext context = new StationTickContext(
                        server, core, access, gameTime, stationAim);
                ExecutionResult result = station.tick(context, trigger);
                dirty |= result.stateChanged();
            }
            publishReadout(access);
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
        private void publishReadout(CombatWalkerAccess access) {
            List<StationReadout> collected = new ArrayList<>();
            for (WeaponStation station : stations.values()) {
                StationReadout readout = station.readout();
                if (readout != null) {
                    collected.add(readout);
                }
            }
            ArmamentReadout current = access.getArmamentReadout();
            if (collected.isEmpty()) {
                if (current != null) {
                    access.clearArmamentReadout();
                }
                return;
            }
            collected.sort(Comparator.comparing(StationReadout::stationKey));
            ArmamentReadout desired = new ArmamentReadout(collected);
            if (!desired.equals(current)) {
                access.setArmamentReadout(desired);
            }
        }

        /**
         * Reconciles cached mounted adapters only when CBC's lifecycle feed
         * reports a change. An unchanged station keeps its instance (and
         * takeover actuator state); removed or reconfigured stations are
         * detached exactly once here.
         *
         * @return true when the mounted station set or one of its descriptors
         *         changed compared with the previously cached adapters
         */
        private boolean refreshMountedStations(ServerLevel server, WalkerCoreBlockEntity core,
                                               CombatWalkerAccess access) {
            Map<StationId, StationDescriptor> before = descriptorsOf(mountedStations);
            Map<StationId, WeaponStation> refreshed = new LinkedHashMap<>();
            MountedStationDiscoveryContext mounted = new MountedStationDiscoveryContext(server, core, access);
            for (WeaponStation candidate : mountedDiscovery.apply(mounted)) {
                StationId id = candidate.descriptor().id();
                WeaponStation existing = mountedStations.get(id);
                WeaponStation selected = existing != null
                        && existing.descriptor().equals(candidate.descriptor())
                        && existing.loadRequirement().equals(candidate.loadRequirement())
                        ? existing : candidate;
                refreshed.putIfAbsent(id, selected);
            }
            for (Map.Entry<StationId, WeaponStation> old : mountedStations.entrySet()) {
                if (refreshed.get(old.getKey()) != old.getValue()) {
                    old.getValue().onDetached(core);
                    if (stations.get(old.getKey()) == old.getValue()) {
                        stations.remove(old.getKey());
                    }
                }
            }
            mountedStations.clear();
            mountedStations.putAll(refreshed);
            return !before.equals(descriptorsOf(mountedStations));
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
            mountedRevisionSeen = Long.MIN_VALUE;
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
