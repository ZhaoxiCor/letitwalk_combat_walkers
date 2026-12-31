package com.combatwalkers.autonomy;

import com.combatwalkers.armament.compat.createbigcannons.AutonomousMount;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStation;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyBlockEntity;
import com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyRegistry;
import com.combatwalkers.content.RedstoneChannelPair;
import com.combatwalkers.firecontrol.sensor.RadarCapability;
import com.combatwalkers.iff.IffRelation;
import com.combatwalkers.iff.IffService;
import com.combatwalkers.missile.AutonomousTargets;
import com.combatwalkers.missile.AutonomousTargets.Contact;
import com.combatwalkers.missile.AutonomousTargets.Key;
import com.combatwalkers.missile.MissileLock;
import com.combatwalkers.missile.MissileSettings;
import com.combatwalkers.missile.MissileTarget;
import dev.ryanhcode.sable.Sable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.WeakHashMap;

/** A controller only sees its own physical unit. Resolve after both walker and block-entity ticks. */
public final class AutonomousFireControl {
    private static final Map<ServerLevel, WorldState> WORLDS = new WeakHashMap<>();
    private static final class WorldState {
        final Map<BlockPos, AutonomousFireControl> owners = new HashMap<>();
        final Map<BlockPos, UUID> admitted = new HashMap<>();
        final Map<BlockPos, AutonomousFireControl> queued = new TreeMap<>();
    }
    private final BlockPos computer;
    private final Map<BlockPos, Station> stations = new TreeMap<>();
    private long nextSweep;

    AutonomousFireControl(BlockPos computer) {
        this.computer = computer;
    }

    private static WorldState state(ServerLevel level) {
        return WORLDS.computeIfAbsent(level, unused -> new WorldState());
    }

    public static boolean claims(ServerLevel level, BlockPos proxy) {
        WorldState state = WORLDS.get(level);
        return state != null && state.owners.containsKey(proxy);
    }

    public static void admit(ServerLevel level, BlockPos proxy, UUID walker) {
        state(level).admitted.put(proxy, walker);
    }

    void tick(ServerLevel level) {
        state(level).queued.put(computer, this);
    }

    void release(ServerLevel level) {
        WorldState state = WORLDS.get(level);
        if (state == null) return;
        state.queued.remove(computer, this);
        for (BlockPos proxy : List.copyOf(stations.keySet())) detach(level, state, proxy);
    }

    private void detach(ServerLevel level, WorldState state, BlockPos proxy) {
        Station station = stations.remove(proxy);
        if (station != null) {
            state.owners.remove(proxy, this);
            station.mount.release(level);
        }
    }

    void changed(ServerLevel level, BlockPos proxy, WeaponBinding binding) {
        WorldState state = state(level);
        AutonomousFireControl owner = state.owners.get(proxy);
        if (owner != null) owner.detach(level, state, proxy);
        nextSweep = 0;
        // Reserve before the next player tick, even if the next radar sweep was still several ticks away.
        if (IffService.operational(level, computer)) claim(level, state, proxy, binding);
    }

    private void claim(ServerLevel level, WorldState state, BlockPos pos, WeaponBinding binding) {
        if (!binding.enabled()) return;
        AutonomousMount mount = AutonomousMount.create(level, pos, computer);
        if (mount == null) return;
        mount.filters(binding.ammo(), binding.propellant());
        stations.put(pos, new Station(binding, mount, level.getGameTime()));
        state.owners.put(pos, this);
    }

    public static void clear() { WORLDS.clear(); }

    public static void unload(ServerLevel level) {
        WorldState state = WORLDS.get(level);
        if (state != null) {
            for (var owner : Set.copyOf(state.owners.values())) owner.release(level);
            WORLDS.remove(level);
        }
    }

    public static void finishTick(ServerLevel level) {
        WorldState state = WORLDS.get(level);
        if (state == null) return;
        // A non-ticking chunk must relinquish its weapons, even if it has not yet been unloaded.
        for (var owner : Set.copyOf(state.owners.values())) {
            if (state.queued.get(owner.computer) != owner) owner.release(level);
        }
        if (!state.queued.isEmpty()) {
            var snapshot = CbcMountProxyRegistry.snapshot(level);
            for (var control : state.queued.values()) control.run(level, state, snapshot);
        }
        state.queued.clear();
        state.admitted.clear();
    }

    static List<CbcMountProxyRegistry.Entry> proxies(CbcMountProxyRegistry.Snapshot snapshot, Set<UUID> members) {
        return snapshot.entries().stream().filter(entry -> members.contains(entry.subLevelId()))
                .sorted(Comparator.comparing(CbcMountProxyRegistry.Entry::proxyPos)).toList();
    }

    private void run(ServerLevel level, WorldState state, CbcMountProxyRegistry.Snapshot snapshot) {
        var hull = Sable.HELPER.getContaining(level, computer);
        Set<UUID> own = hull == null || hull.isRemoved() || !IffService.operational(level, computer)
                ? Set.of() : IffService.members(level, computer);
        var entries = proxies(snapshot, own);
        Set<BlockPos> keep = new HashSet<>();
        for (var entry : entries) keep.add(entry.proxyPos());
        for (BlockPos proxy : List.copyOf(stations.keySet())) {
            if (!keep.contains(proxy) || !stations.get(proxy).mount.valid(level)) detach(level, state, proxy);
        }
        if (entries.isEmpty()) return;
        boolean walker = IffService.isCombatWalker(level, computer);
        long now = level.getGameTime();
        boolean sweep = now >= nextSweep || nextSweep - now > RadarCapability.DEFAULT_SCAN_INTERVAL_TICKS;
        if (sweep) {
            nextSweep = now + RadarCapability.DEFAULT_SCAN_INTERVAL_TICKS;
            for (var entry : entries) {
                BlockPos pos = entry.proxyPos();
                if (state.owners.containsKey(pos) || !level.hasChunkAt(pos)
                        || !(level.getBlockEntity(pos) instanceof CbcMountProxyBlockEntity proxy)) continue;
                claim(level, state, pos, WeaponBinding.read(proxy, level.registryAccess()));
            }
        }
        if (stations.isEmpty()) return;
        double missileRange = MissileSettings.range(level);
        Vec3 origin = hull.logicalPose().transformPosition(Vec3.atCenterOf(computer));
        List<Contact> contacts = sweep ? AutonomousTargets.scan(level, computer, own, origin,
                Math.max(missileRange, CbcCannonMountStation.MAX_AUTONOMOUS_ENGAGEMENT_RANGE)) : List.of();
        Map<RedstoneChannelPair, Boolean> signals = new HashMap<>();
        Set<Key> assigned = new HashSet<>();
        for (var entry : stations.entrySet()) {
            Station station = entry.getValue();
            UUID walkerId = state.admitted.get(entry.getKey());
            station.mount.walker(walkerId);
            if (walker && walkerId == null) {
                station.suspend(level, own);
                continue;
            }
            boolean signal = signals.computeIfAbsent(station.binding.frequency(),
                    pair -> LocalWireless.powered(level, own, pair));
            station.update(level, computer, own, contacts, assigned, sweep, missileRange, signal, now);
        }
    }

    private static final class Station {
        final WeaponBinding binding;
        final AutonomousMount mount;
        @Nullable Key current;
        long since;
        boolean pulseArmed;
        long pulseUntil = Long.MIN_VALUE;

        private final long acquired;

        Station(WeaponBinding binding, AutonomousMount mount, long acquired) {
            this.binding = binding;
            this.mount = mount;
            this.acquired = acquired;
        }

        void suspend(ServerLevel level, Set<UUID> own) {
            current = null;
            pulseArmed = false;
            pulseUntil = Long.MIN_VALUE;
            mount.tick(level, own, null, Vec3.ZERO, false);
        }

        void update(ServerLevel level, BlockPos computer, Set<UUID> own, List<Contact> contacts, Set<Key> assigned,
                    boolean sweep, double missileRange, boolean signal, long now) {
            Vec3 from = mount.origin(level);
            if (from == null) {
                suspend(level, own);
                return;
            }
            double range = mount.missile() ? missileRange : CbcCannonMountStation.MAX_AUTONOMOUS_ENGAGEMENT_RANGE;
            boolean onlyEnemies = binding.rule() == WeaponBinding.Rule.HOSTILE_ONLY;
            MissileTarget target = null;
            Key selected = current;
            if (sweep) {
                // Spread fire when possible, keep a viable lock until its priority changes.
                List<Contact> ranked = new ArrayList<>(contacts);
                ranked.removeIf(c -> !binding.rule().accepts(c.relation()));
                ranked.sort(Comparator.comparingInt((Contact c) ->
                                binding.rule() == WeaponBinding.Rule.PREFER_HOSTILE && c.relation() != IffRelation.HOSTILE ? 1 : 0)
                        .thenComparingInt(c -> assigned.contains(c.key().unit(level)) ? 1 : 0)
                        .thenComparingInt(c -> c.key().equals(current) ? 0 : 1)
                        .thenComparingDouble(c -> c.center().distanceToSqr(from)));
                for (Contact candidate : ranked) {
                    target = AutonomousTargets.resolve(level, computer, own, candidate.key(), from, range, onlyEnemies);
                    if (target != null && mount.canAimAt(level, target.center())) {
                        selected = candidate.key();
                        break;
                    }
                    target = null;
                }
            } else if (current != null) {
                target = AutonomousTargets.resolve(level, computer, own, current, from, range, onlyEnemies);
                if (target != null && !mount.canAimAt(level, target.center())) target = null;
            }
            if (target == null || !Objects.equals(selected, current)) {
                current = target == null ? null : selected;
                since = now;
                pulseUntil = Long.MIN_VALUE;
            }
            boolean ready = target != null && (!mount.missile() || now - since >= MissileLock.LOCK_TICKS);
            if (current != null) {
                assigned.add(current.unit(level));
                if (mount.missile()) AutonomousTargets.report(level, target, ready);
            }
            // A pulse belongs to the current target only. Allow time for CBC alignment and cooldown.
            if (binding.pulse() && signal && pulseArmed && current != null && now > acquired) {
                pulseUntil = now + (mount.missile() ? MissileLock.LOCK_TICKS : 0) + 20;
            }
            // Require a sampled low after takeover or suspension before accepting a rising edge.
            pulseArmed = !signal;
            boolean fire = now > acquired && ready && (binding.pulse() ? now < pulseUntil : signal);
            mount.tick(level, own, target, target == null ? Vec3.ZERO : target.velocity(), fire);
            if (mount.fired()) pulseUntil = Long.MIN_VALUE;
        }
    }
}
