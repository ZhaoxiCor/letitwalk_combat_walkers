package com.combatwalkers.network;

import com.combatwalkers.armament.runtime.ArmamentCoordinator;
import com.combatwalkers.client.WalkerRadarHud;
import com.combatwalkers.config.CombatWalkersConfig;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.firecontrol.sensor.RadarHudContact;
import com.combatwalkers.firecontrol.sensor.RadarHudSnapshot;
import com.combatwalkers.missile.MissileLock;
import com.combatwalkers.missile.MissileTracker;
import com.combatwalkers.missile.SubLevelContact;
import com.mojang.logging.LogUtils;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/** Full cockpit state. Only RadarHudUpdate crosses the wire. */
public record CombatWalkerRadarHudPayload(boolean active, double range, float fovDegrees, float frameYaw,
                                          List<RadarHudContact> contacts, @Nullable Integer primaryId,
                                          boolean allowFriendlyTargets, Set<Integer> friendlyIds, List<MissileLock> locks,
                                          List<SubLevelContact> subLevels, boolean scope, boolean missileRadar) {
    public CombatWalkerRadarHudPayload(boolean active, double range, float fovDegrees, float frameYaw,
                                       List<RadarHudContact> contacts) {
        this(active, range, fovDegrees, frameYaw, contacts, null, false, Set.of(), List.of(), List.of(),
                active, false);
    }

    /** Full cockpit snapshot with the circular optical radar scope enabled. */
    public CombatWalkerRadarHudPayload(boolean active, double range, float fovDegrees, float frameYaw,
                                       List<RadarHudContact> contacts, @Nullable Integer primaryId,
                                       boolean allowFriendlyTargets, Set<Integer> friendlyIds, List<MissileLock> locks,
                                       List<SubLevelContact> subLevels) {
        this(active, range, fovDegrees, frameYaw, contacts, primaryId, allowFriendlyTargets, friendlyIds, locks,
                subLevels, active, active);
    }

    /** Full cockpit snapshot with explicit optical scope and missile-radar flags. */
    public CombatWalkerRadarHudPayload(boolean active, double range, float fovDegrees, float frameYaw,
                                       List<RadarHudContact> contacts, @Nullable Integer primaryId,
                                       boolean allowFriendlyTargets, Set<Integer> friendlyIds, List<MissileLock> locks,
                                       List<SubLevelContact> subLevels, boolean scope) {
        this(active, range, fovDegrees, frameYaw, contacts, primaryId, allowFriendlyTargets, friendlyIds, locks,
                subLevels, scope, active);
    }
    public static final int MAX_CONTACTS = RadarCapability.DEFAULT_MAX_TRACKS;
    public static final CombatWalkerRadarHudPayload INACTIVE =
            new CombatWalkerRadarHudPayload(false, 0.0D, 0.0F, 0.0F, List.of());

    public CombatWalkerRadarHudPayload {
        if (!active) {
            range = 0.0D;
            fovDegrees = 0.0F;
            frameYaw = 0.0F;
            contacts = List.of();
            primaryId = null;
            allowFriendlyTargets = false;
            friendlyIds = Set.of();
            locks = List.of();
            subLevels = List.of();
            scope = false;
            missileRadar = false;
        } else {
            if (locks.size() > MissileTracker.MAX_TARGETS || subLevels.size() > MissileTracker.MAX_TARGETS
                    || friendlyIds.size() > subLevels.size()) {
                throw new IllegalArgumentException("Invalid missile HUD snapshot");
            }
            friendlyIds = Set.copyOf(friendlyIds);
            locks = List.copyOf(locks);
            subLevels = List.copyOf(subLevels);
            if (!Double.isFinite(range) || range <= 0.0D) {
                throw new IllegalArgumentException("radar range must be finite and positive: " + range);
            }
            if (!Float.isFinite(fovDegrees) || fovDegrees <= 0.0F || fovDegrees > 360.0F) {
                throw new IllegalArgumentException("radar fov must be in (0, 360]: " + fovDegrees);
            }
            if (!Float.isFinite(frameYaw)) {
                throw new IllegalArgumentException("radar frameYaw must be finite: " + frameYaw);
            }
            if (contacts == null || contacts.size() > MAX_CONTACTS) {
                throw new IllegalArgumentException("invalid radar contact list");
            }
            contacts = List.copyOf(contacts);
        }
    }

    private record Sent(long epoch, @Nullable UUID walker, int sequence, CombatWalkerRadarHudPayload snapshot) {}
    private static final Map<UUID, Sent> LAST_SENT = new HashMap<>();
    private static final Logger LOGGER = LogUtils.getLogger();

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("7").playToClient(RadarHudUpdate.TYPE, RadarHudUpdate.STREAM_CODEC, (update, context) -> {
            if (FMLEnvironment.dist.isClient()) context.enqueueWork(() -> WalkerRadarHud.apply(update));
        });
    }

    public static void tick(ServerTickEvent.Post event) {
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            UUID playerId = player.getUUID();
            long epoch = PilotHudSession.activeEpoch(player);
            if (epoch == 0L || !(player.getVehicle() instanceof ControlChairSeatEntity seat)) {
                LAST_SENT.remove(playerId);
                continue;
            }
            ServerLevel level = player.serverLevel();
            WalkerCoreBlockEntity core = seat.chairPos() != null
                    && level.getBlockEntity(seat.chairPos()) instanceof ControlChairBlockEntity chair
                    ? CombatWalkerPilotHudPayload.resolveChairWalker(level, chair) : null;
            var current = core == null ? INACTIVE : forCore(core);
            int generation = PilotHudSession.generation(playerId);
            Sent previous = LAST_SENT.get(playerId);
            RadarHudUpdate update = next(playerId, epoch, generation, core == null ? null : core.walkerId(), current);
            if (update != null) PacketDistributor.sendToPlayer(player, update);
            // Report idle scopes too: a stable empty list produces no network traffic.
            if (level.getGameTime() % 100 == 0 || update != null && current.sampleUpdate(update,
                    previous == null ? INACTIVE : previous.snapshot())) {
                current.logRadarState("send", player.getGameProfile().getName(), generation,
                        LAST_SENT.get(playerId).sequence(), update);
            }
        }
    }

    /** Temporary diagnostics. Sample the same packets at both ends, including first contact and loss. */
    public boolean sampleUpdate(RadarHudUpdate update, CombatWalkerRadarHudPayload previous) {
        return update.reset() || update.sequence() % 100 == 0
                || subLevels.isEmpty() != previous.subLevels.isEmpty();
    }

    public void logRadarState(String stage, String pilot, int generation, int sequence, @Nullable RadarHudUpdate update) {
        var changes = update == null ? List.<RadarHudUpdate.Change>of() : update.changes();
        int removed = 0;
        for (var change : changes) if (change.remove()) removed++;
        var sample = subLevels.isEmpty() ? null : subLevels.getFirst();
        LOGGER.info("[SableRadar][{}] pilot={} gen={} seq={} packet={} active={} upserts={} removes={} "
                        + "contacts={} locks={} sampleId={} sampleMember={}",
                stage, pilot, generation, sequence, update == null ? "idle" : update.reset() ? "reset" : "delta",
                active, changes.size() - removed, removed, subLevels.size(), locks.size(),
                sample == null ? null : sample.id(), sample == null ? null : sample.member());
    }

    @Nullable
    static RadarHudUpdate next(UUID player, long epoch, int generation, @Nullable UUID walker,
                               CombatWalkerRadarHudPayload current) {
        Sent previous = LAST_SENT.get(player);
        boolean reset = previous == null || previous.epoch() != epoch || !Objects.equals(previous.walker(), walker)
                || previous.snapshot().active() != current.active() || previous.sequence() == Integer.MAX_VALUE;
        int sequence = reset ? 1 : previous.sequence() + 1;
        RadarHudUpdate update = current.changesSince(reset ? null : previous.snapshot(), generation, sequence);
        if (update != null) LAST_SENT.put(player, new Sent(epoch, walker, sequence, current));
        return update;
    }

    @Nullable
    private RadarHudUpdate changesSince(@Nullable CombatWalkerRadarHudPayload old, int generation, int sequence) {
        boolean reset = old == null;
        if (!active) return reset
                ? new RadarHudUpdate(generation, sequence, true, null, null, false, null, null, List.of()) : null;
        var config = reset || range != old.range || fovDegrees != old.fovDegrees
                || allowFriendlyTargets != old.allowFriendlyTargets || scope != old.scope
                || missileRadar != old.missileRadar
                ? new RadarHudUpdate.Config(range, fovDegrees, allowFriendlyTargets, scope, missileRadar) : null;
        var sweep = reset || frameYaw != old.frameYaw || !RadarHudUpdate.sameDots(contacts, old.contacts)
                ? new RadarHudUpdate.Sweep(frameYaw, contacts) : null;
        boolean mark = reset || !Objects.equals(primaryId, old.primaryId);
        boolean syncLocks = reset || locksChanged(old.locks, locks);
        List<RadarHudUpdate.Change> changes = bodyChanges(old);
        if (config == null && sweep == null && !mark && !syncLocks && changes.isEmpty()) return null;
        return new RadarHudUpdate(generation, sequence, reset, config, sweep, mark, mark ? primaryId : null,
                syncLocks ? locks : null, changes);
    }

    /** Progress between ten-tick corrections is purely visual. Server transitions always go out immediately. */
    private static boolean locksChanged(List<MissileLock> previous, List<MissileLock> current) {
        if (previous.size() != current.size()) return true;
        for (int i = 0; i < current.size(); i++) {
            MissileLock a = previous.get(i), b = current.get(i);
            if (a.entityId() != b.entityId() || a.loaded() != b.loaded() || a.locked() != b.locked()
                    || b.ticks() < a.ticks() || a.ticks() / 10 != b.ticks() / 10) return true;
        }
        return false;
    }

    private List<RadarHudUpdate.Change> bodyChanges(@Nullable CombatWalkerRadarHudPayload old) {
        if (old != null && subLevels.equals(old.subLevels) && friendlyIds.equals(old.friendlyIds)) return List.of();
        Map<Integer, SubLevelContact> remaining = new HashMap<>();
        if (old != null) for (var contact : old.subLevels) remaining.put(contact.id(), contact);
        List<RadarHudUpdate.Change> changes = new ArrayList<>();
        for (var body : subLevels) {
            int id = body.id();
            var before = remaining.remove(id);
            boolean friendly = friendlyIds.contains(id);
            if (old != null && body.equals(before) && friendly == old.friendlyIds.contains(id)) continue;
            UUID member = before == null || !body.member().equals(before.member()) ? body.member() : null;
            changes.add(new RadarHudUpdate.Change(id, false, friendly, member, body.localPoint()));
        }
        for (int id : remaining.keySet()) changes.add(new RadarHudUpdate.Change(id, true, false, null, null));
        return changes;
    }

    /** Apply the whole update atomically, including changes between a surface point and a live center. */
    public CombatWalkerRadarHudPayload apply(RadarHudUpdate update) {
        if (update.reset() && update.config() == null) return INACTIVE;
        var config = update.config();
        var sweep = update.sweep();
        List<SubLevelContact> bodies = subLevels;
        Set<Integer> friendly = friendlyIds;
        if (update.reset() || !update.changes().isEmpty()) {
            Map<Integer, SubLevelContact> byId = new TreeMap<>();
            friendly = new HashSet<>();
            if (!update.reset()) {
                for (var body : subLevels) byId.put(body.id(), body);
                friendly.addAll(friendlyIds);
            }
            for (var change : update.changes()) {
                int id = change.id();
                var previous = byId.remove(id);
                friendly.remove(id);
                if (change.remove()) continue;
                UUID member = change.member();
                if (member == null && previous != null) member = previous.member();
                byId.put(id, new SubLevelContact(id, member, change.point()));
                if (change.friendly()) friendly.add(id);
            }
            bodies = List.copyOf(byId.values());
        }
        return new CombatWalkerRadarHudPayload(true, config == null ? range : config.range(),
                config == null ? fovDegrees : config.fovDegrees(),
                sweep == null ? frameYaw : sweep.frameYaw(), sweep == null ? contacts : sweep.contacts(),
                update.primaryChanged() ? update.primaryId() : primaryId,
                config == null ? allowFriendlyTargets : config.allowFriendlyTargets(), friendly,
                update.locks() == null ? locks : update.locks(), bodies,
                config == null ? scope : config.scope(),
                config == null ? missileRadar : config.missileRadar());
    }

    public static void clearPlayer(UUID playerId) {
        LAST_SENT.remove(playerId);
    }

    public static void clearAll() {
        LAST_SENT.clear();
    }

    private static CombatWalkerRadarHudPayload forCore(WalkerCoreBlockEntity core) {
        RadarHudSnapshot snapshot = ArmamentCoordinator.radarSnapshot(core);
        boolean missileActive = ArmamentCoordinator.missileRadarActive(core);
        if (snapshot == null && !missileActive) return INACTIVE;
        if (snapshot == null) {
            // Missile-radar-only cockpit: carry the missile lock data without
            // an optical scope. The default envelope is never drawn because
            // scope is false; the dial, dots and shell trails stay off.
            MissileTracker tracker = ArmamentCoordinator.missileTracker(core);
            if (tracker == null) return INACTIVE;
            return new CombatWalkerRadarHudPayload(true, RadarCapability.DEFAULT_RANGE,
                    RadarCapability.DEFAULT_FOV_DEGREES, 0.0F, List.of(), tracker.primaryId(),
                    CombatWalkersConfig.LOCK_FRIENDLY_MOBS.get(), tracker.friendlyIds(), tracker.locks(),
                    tracker.subLevels(), false, true);
        }
        MissileTracker tracker = missileActive ? ArmamentCoordinator.missileTracker(core) : null;
        if (tracker == null) return fromSnapshot(snapshot);
        return new CombatWalkerRadarHudPayload(true, snapshot.range(), snapshot.fovDegrees(),
                snapshot.frameYaw(), snapshot.contacts(), tracker.primaryId(), CombatWalkersConfig.LOCK_FRIENDLY_MOBS.get(),
                tracker.friendlyIds(), tracker.locks(), tracker.subLevels(), true, true);
    }

    static CombatWalkerRadarHudPayload fromSnapshot(@Nullable RadarHudSnapshot snapshot) {
        if (snapshot == null) {
            return INACTIVE;
        }
        return new CombatWalkerRadarHudPayload(true, snapshot.range(), snapshot.fovDegrees(),
                snapshot.frameYaw(), snapshot.contacts());
    }

}
