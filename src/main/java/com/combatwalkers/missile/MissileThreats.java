package com.combatwalkers.missile;

import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.ControlChairBlockEntity;
import com.combatwalkers.content.WalkerBodyFilter;
import com.combatwalkers.entity.ControlChairSeatEntity;
import com.combatwalkers.network.MissileThreatPayload;
import com.combatwalkers.network.MissileThreatPayload.Alert;
import com.combatwalkers.network.MissileThreatPayload.Bearing;
import com.combatwalkers.network.PilotHudSession;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Aggregate this tick's validated station and guidance reports before notifying each driver once. */
public final class MissileThreats {
    private record Sent(long epoch, long tick, MissileThreatPayload payload) {}
    private static final Map<UUID, Sent> SENT = new HashMap<>();
    private static final Map<ServerLevel, Map<UUID, MissileThreats>> REPORTS = new HashMap<>();
    private boolean tracking;
    private boolean locked;
    private final Set<Integer> shells = new HashSet<>();

    private MissileThreats() {}

    private static MissileThreats report(ServerLevel level, MissileTarget target) {
        UUID id = target.entity() instanceof ServerPlayer pilot ? pilot.getUUID() : target.memberId();
        if (id == null) return null;
        return REPORTS.computeIfAbsent(level, ignored -> new HashMap<>())
                .computeIfAbsent(id, ignored -> new MissileThreats());
    }

    static void track(ServerLevel level, MissileTarget target, boolean locked) {
        MissileThreats report = report(level, target);
        if (report == null) return;
        report.tracking = true;
        report.locked |= locked;
    }

    static void incoming(ServerLevel level, MissileTarget target, Entity shell) {
        MissileThreats report = report(level, target);
        if (report != null) report.shells.add(shell.getId());
    }

    private void include(MissileThreats report) {
        if (report == null) return;
        tracking |= report.tracking;
        locked |= report.locked;
        shells.addAll(report.shells);
    }

    private void collect(ServerPlayer player, Map<UUID, MissileThreats> reports) {
        ServerLevel level = player.serverLevel();
        if (!(player.getVehicle() instanceof ControlChairSeatEntity seat) || seat.chairPos() == null
                || !(level.getBlockEntity(seat.chairPos()) instanceof ControlChairBlockEntity chair)) return;
        var core = chair.resolveWalker(level);
        if (!(core instanceof CombatWalkerAccess access) || core.isRemoved() || !access.isCombatWalker()
                || access.getCombatWalkerState() == null || access.getCombatWalkerState().isDestroyed()) return;
        MissileThreats direct = reports.get(player.getUUID());
        include(direct);
        if (direct != null && reports.size() == 1) return;
        var container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        var index = SubLevelGroups.recent(level, container);
        Set<UUID> parts = new HashSet<>();
        for (UUID part : WalkerBodyFilter.subLevelIds(core)) {
            if (!parts.add(part)) continue;
            var group = index.byMember().get(part);
            if (group != null) parts.addAll(group.members());
        }
        for (UUID part : parts) {
            MissileThreats report = reports.get(part);
            if (report == null) continue;
            var body = container.getSubLevel(part);
            if (body != null && !body.isRemoved()) include(report);
        }
    }

    private MissileThreatPayload snapshot(ServerPlayer player, int generation) {
        var eye = player.getEyePosition();
        // A shell can hit or expire during the same sweep that reported guidance.
        List<Bearing> bearings = shells.isEmpty() ? List.of() : shells.stream().map(id -> player.serverLevel().getEntity(id))
                .filter(shell -> shell != null && shell.isAlive())
                .sorted(Comparator.<Entity>comparingDouble(shell -> shell.distanceToSqr(eye))
                        .thenComparingInt(Entity::getId))
                .limit(MissileThreatPayload.MAX_BEARINGS)
                .map(shell -> Bearing.from(shell.getId(), shell.position().subtract(eye))).toList();
        Alert alert = !bearings.isEmpty() ? Alert.MISSILE : locked ? Alert.LOCKED : tracking ? Alert.TRACKING : Alert.CLEAR;
        return new MissileThreatPayload(generation, alert, bearings);
    }

    public static void tick(ServerTickEvent.Post event) {
        if (REPORTS.isEmpty() && SENT.isEmpty()) return;
        try {
            for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
                UUID id = player.getUUID();
                Sent old = SENT.get(id);
                Map<UUID, MissileThreats> reports = REPORTS.get(player.serverLevel());
                if (old == null && reports == null) continue;
                long epoch = PilotHudSession.activeEpoch(player);
                if (epoch == 0) {
                    SENT.remove(id);
                    continue;
                }
                MissileThreats threats = new MissileThreats();
                if (reports != null) threats.collect(player, reports);
                var payload = threats.snapshot(player, PilotHudSession.generation(id));
                if (payload.alert() == Alert.CLEAR) {
                    if (SENT.remove(id) != null) PacketDistributor.sendToPlayer(player, payload);
                    continue;
                }
                long now = player.serverLevel().getGameTime();
                if (old != null && old.epoch == epoch && old.payload.alert() == payload.alert()
                        && (old.payload.equals(payload) || now - old.tick < 2)) continue;
                PacketDistributor.sendToPlayer(player, payload);
                SENT.put(id, new Sent(epoch, now, payload));
            }
        } finally {
            REPORTS.clear();
        }
    }

    public static void clearPlayer(UUID id) {
        SENT.remove(id);
    }

    public static void clearAll() {
        REPORTS.clear();
        SENT.clear();
    }
}
