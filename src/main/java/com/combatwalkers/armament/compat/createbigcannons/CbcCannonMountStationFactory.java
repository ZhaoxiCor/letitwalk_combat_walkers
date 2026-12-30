package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.station.MountedStationDiscoveryContext;
import com.combatwalkers.armament.station.MountedStationFactory;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.contraption.AbstractMountedCannonContraption;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Publishes native CBC cannon mounts from the event-fed lifecycle registry
 * when they belong to this walker's hull or limbs. No Sable block volumes are
 * scanned here; only active positions already reported by CBC are classified.
 *
 * <p>Binding policy (PLAN 4.1) is resolved here and shared with
 * {@link CbcCannonMountCatalog}: stations are ordered by
 * {@link BlockPos#asLong()}, a legal saved binding is used verbatim, and an
 * absent (null) or family-illegal saved binding falls back to the default
 * left/right alternation for that sorted index (even = follow left, odd =
 * follow right). An illegal saved value is never handed to a station and is
 * never rewritten in the weapon state.</p>
 */
public final class CbcCannonMountStationFactory implements MountedStationFactory {
    @Override
    public List<WeaponStation> create(MountedStationDiscoveryContext context) {
        Set<UUID> ownedSubLevels = new HashSet<>();
        for (SubLevel sub : WalkerWeaponSystem.walkerSubLevels(context.core(), context.level())) {
            ownedSubLevels.add(sub.getUniqueId());
        }
        List<BlockPos> positions = new ArrayList<>();
        // Production discovery is proxy-driven: only mounts bound to a live
        // proxy on this walker's hull/limbs become walker-controlled stations.
        // An unbound CBC mount is never discovered and stays fully native.
        for (CbcMountProxyRegistry.Entry entry : CbcMountProxyRegistry.snapshot(context.level()).entries()) {
            if (ownedSubLevels.contains(entry.subLevelId())) {
                positions.add(entry.proxyPos());
            }
        }
        // The coordinator already requires a non-null weapon state to tick.
        return createBoundStations(context.level(), positions, context.access().getWeaponState());
    }

    /**
     * Production path: one station per bound proxy whose target is a live
     * assembled CBC mount. Stations keep the historical mount-keyed id and
     * are ordered by the mount's position (the order used by the saved
     * per-mount configuration); the station remembers its controlling proxy.
     */
    public List<WeaponStation> createBoundStations(ServerLevel level, Iterable<BlockPos> proxyCandidates,
                                                   @Nullable WalkerWeaponState state) {
        List<BoundMount> mounts = boundMounts(level, proxyCandidates);
        List<WeaponStation> result = new ArrayList<>(mounts.size());
        for (int order = 0; order < mounts.size(); order++) {
            BoundMount mount = mounts.get(order);
            BlockPos pos = mount.block().getBlockPos();
            CannonMountInfo.Family family = infoFamily(mount.head().family());
            FireAssignment assignment = effectiveAssignment(state, pos, family, order);
            AimSource aimSource = mount.fixed() ? AimSource.FOLLOW_MOUSE : effectiveAimSource(state, pos, family);
            // Keep the historical mount-keyed station id: HUD/proxy readouts
            // and saved diagnostics address a CBC station by its mount position.
            StationId id = new StationId("cbc_mount:" + pos.asLong());
            result.add(new CbcCannonMountStation(id, assignment, mount.proxyPos(), mount.block(), mount.head(),
                    aimSource));
        }
        return List.copyOf(result);
    }

    /** Resolves proxy positions to live, assembled, bound CBC mounts, sorted by mount position. */
    static List<BoundMount> boundMounts(ServerLevel level, Iterable<BlockPos> proxyCandidates) {
        List<BoundMount> result = new ArrayList<>();
        Set<BlockPos> seenMounts = new HashSet<>();
        for (BlockPos proxyPos : proxyCandidates) {
            if (!(level.getBlockEntity(proxyPos) instanceof CbcMountProxyBlockEntity proxy)
                    || proxy.isRemoved() || !proxy.isAcceptingControl()) {
                continue;
            }
            BlockPos mountPos = proxy.boundMountPos();
            if (mountPos == null || !seenMounts.add(mountPos)) {
                continue;
            }
            BlockEntity block = level.getBlockEntity(mountPos);
            if (!(block instanceof CbcFireControlMount control) || block.isRemoved()) {
                continue;
            }
            CbcCannonHeadClassifier.Head head = mountedHead(control);
            if (head == null) {
                continue;
            }
            result.add(new BoundMount(proxyPos.immutable(), block, head, control.cbw$isFixed()));
        }
        result.sort(Comparator.comparingLong((BoundMount mount) -> mount.block().getBlockPos().asLong())
                .thenComparingLong(mount -> mount.proxyPos().asLong()));
        return result;
    }

    /**
     * Builds logical stations from hull-owned positions with default bindings.
     * Kept separate from Sable traversal so the classification-to-station
     * wiring can be exercised with a real assembled CBC mount in focused tests.
     */
    public List<WeaponStation> createStations(ServerLevel level, Iterable<BlockPos> candidates) {
        return createStations(level, candidates, null);
    }

    /**
     * Builds logical stations from hull-owned positions, resolving each
     * binding from {@code state} (may be null for a walker with no saved
     * configuration, which yields the default alternation).
     */
    public List<WeaponStation> createStations(ServerLevel level, Iterable<BlockPos> candidates,
                                              @Nullable WalkerWeaponState state) {
        List<LiveMount> mounts = liveMounts(level, candidates);
        List<WeaponStation> result = new ArrayList<>(mounts.size());
        for (int order = 0; order < mounts.size(); order++) {
            LiveMount mount = mounts.get(order);
            BlockPos pos = mount.block().getBlockPos();
            CannonMountInfo.Family family = infoFamily(mount.head().family());
            FireAssignment assignment = effectiveAssignment(state, pos, family, order);
            AimSource aimSource = mount.fixed() ? AimSource.FOLLOW_MOUSE : effectiveAimSource(state, pos, family);
            StationId id = new StationId("cbc_mount:" + pos.asLong());
            result.add(new CbcCannonMountStation(id, assignment, mount.block(), mount.head(), aimSource));
        }
        return List.copyOf(result);
    }

    /** Maps the classifier's legacy family enum onto the vendor-neutral projection enum. */
    public static CannonMountInfo.Family infoFamily(CbcCannonHeadClassifier.Family family) {
        return family == CbcCannonHeadClassifier.Family.AUTOCANNON
                ? CannonMountInfo.Family.AUTOCANNON : CannonMountInfo.Family.BIG_CANNON;
    }

    /**
     * Default binding for a mount's index in the {@code BlockPos.asLong()}
     * sorted list of discovered mounts: even indexes (1st, 3rd, 5th...) follow
     * the held left trigger, odd indexes follow the held right trigger.
     */
    public static FireAssignment defaultAssignment(int sortedIndex) {
        return (Math.max(0, sortedIndex) & 1) == 0
                ? FireAssignment.FOLLOW_LEFT : FireAssignment.FOLLOW_RIGHT;
    }

    /**
     * Effective, always legal binding for one mount. The saved binding wins
     * only when it is legal for the mount's family; otherwise the default
     * alternation for {@code sortedIndex} is used. The saved raw value is
     * left untouched for diagnostics.
     */
    public static FireAssignment effectiveAssignment(@Nullable WalkerWeaponState state, BlockPos pos,
                                                     CannonMountInfo.Family family, int sortedIndex) {
        FireAssignment saved = state == null ? null : state.cannonAssignment(pos);
        if (saved != null && saved.isAllowedFor(family)) {
            return saved;
        }
        return defaultAssignment(sortedIndex);
    }

    /**
     * Effective, always legal aim source for one mount. A missing tag (old
     * save) or a value illegal for the family (for example a big cannon that
     * was once an autocannon) resolves to follow-mouse, never to autonomous.
     * The saved raw value is left untouched.
     */
    public static AimSource effectiveAimSource(@Nullable WalkerWeaponState state, BlockPos pos,
                                               CannonMountInfo.Family family) {
        AimSource saved = state == null ? null : state.cannonAimSource(pos);
        if (saved != null && saved.isAllowedFor(family)) {
            return saved;
        }
        return AimSource.FOLLOW_MOUSE;
    }

    /** Runtime and proxy must classify the same mounts in the same trigger-binding order. */
    record LiveMount(BlockEntity block, CbcCannonHeadClassifier.Head head, boolean fixed) {}

    /** A live assembled mount plus the proxy position that controls it. */
    record BoundMount(BlockPos proxyPos, BlockEntity block, CbcCannonHeadClassifier.Head head, boolean fixed) {}

    static List<LiveMount> liveMounts(ServerLevel level, Iterable<BlockPos> candidates) {
        List<LiveMount> result = new ArrayList<>();
        for (BlockPos pos : candidates) {
            BlockEntity block = level.getBlockEntity(pos);
            if (!(block instanceof CbcFireControlMount control) || block.isRemoved()) continue;
            CbcCannonHeadClassifier.Head head = mountedHead(control);
            if (head != null) result.add(new LiveMount(block, head, control.cbw$isFixed()));
        }
        result.sort(Comparator.comparingLong(mount -> mount.block().getBlockPos().asLong()));
        return result;
    }

    @Nullable
    static CbcCannonHeadClassifier.Head mountedHead(CbcFireControlMount mount) {
        AbstractMountedCannonContraption cannon = mount.cbw$liveCannon();
        return cannon == null ? null : CbcCannonHeadClassifier.classify(cannon);
    }
}
