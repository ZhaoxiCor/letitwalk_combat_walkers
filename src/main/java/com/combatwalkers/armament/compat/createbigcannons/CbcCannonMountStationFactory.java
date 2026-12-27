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
import com.simibubi.create.content.contraptions.Contraption;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlockEntity;
import rbasamoyai.createbigcannons.cannon_control.contraption.AbstractMountedCannonContraption;
import rbasamoyai.createbigcannons.cannon_control.contraption.PitchOrientedContraptionEntity;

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
        for (CbcCannonMountRegistry.Entry entry : CbcCannonMountRegistry.snapshot(context.level()).entries()) {
            if (ownedSubLevels.contains(entry.subLevelId())) {
                positions.add(entry.mountPos());
            }
        }
        // The coordinator already requires a non-null weapon state to tick.
        return createStations(context.level(), positions, context.access().getWeaponState());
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
        List<BlockPos> positions = new ArrayList<>();
        for (BlockPos candidate : candidates) {
            if (level.getBlockEntity(candidate) instanceof CannonMountBlockEntity mount
                    && mountedHead(mount) != null) {
                positions.add(candidate.immutable());
            }
        }
        positions.sort(Comparator.comparingLong(BlockPos::asLong));
        List<WeaponStation> result = new ArrayList<>(positions.size());
        for (int order = 0; order < positions.size(); order++) {
            BlockPos pos = positions.get(order);
            if (!(level.getBlockEntity(pos) instanceof CannonMountBlockEntity mount)) {
                continue;
            }
            CbcCannonHeadClassifier.Head head = mountedHead(mount);
            if (head == null) {
                continue;
            }
            CannonMountInfo.Family family = infoFamily(head.family());
            FireAssignment assignment = effectiveAssignment(state, pos, family, order);
            AimSource aimSource = effectiveAimSource(state, pos, family);
            StationId id = new StationId("cbc_mount:" + pos.asLong());
            result.add(new CbcCannonMountStation(id, assignment, mount, head, aimSource));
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

    /**
     * Classifies a live, assembled mount, or returns null when it is not
     * running, has no live contraption entity or is not a supported cannon.
     */
    @Nullable
    static CbcCannonHeadClassifier.Head mountedHead(CannonMountBlockEntity mount) {
        if (!mount.isRunning()) {
            return null;
        }
        PitchOrientedContraptionEntity entity = mount.getContraption();
        if (entity == null || !entity.isAlive()) {
            return null;
        }
        Contraption contraption = entity.getContraption();
        if (!(contraption instanceof AbstractMountedCannonContraption cannon)) {
            return null;
        }
        return CbcCannonHeadClassifier.classify(cannon);
    }
}
