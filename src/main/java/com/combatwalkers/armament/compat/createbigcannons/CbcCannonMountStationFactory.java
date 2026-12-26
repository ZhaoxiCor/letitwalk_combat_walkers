package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.armament.contract.LoadRequirement;
import com.combatwalkers.armament.contract.StationId;
import com.combatwalkers.armament.contract.TriggerGroup;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.station.MountedStationDiscoveryContext;
import com.combatwalkers.armament.station.MountedStationFactory;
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
        return createStations(context.level(), positions);
    }

    /**
     * Builds logical stations from hull-owned positions. Kept separate from
     * Sable traversal so the classification-to-station wiring can be exercised
     * with a real assembled CBC mount in focused tests.
     */
    public List<WeaponStation> createStations(ServerLevel level, Iterable<BlockPos> candidates) {
        List<BlockPos> positions = new ArrayList<>();
        for (BlockPos candidate : candidates) {
            if (level.getBlockEntity(candidate) instanceof CannonMountBlockEntity mount
                    && mountedHead(mount) != null) {
                positions.add(candidate.immutable());
            }
        }
        positions.sort(Comparator.comparingLong(BlockPos::asLong));
        List<WeaponStation> result = new ArrayList<>(positions.size());
        int order = 0;
        for (BlockPos pos : positions) {
            if (!(level.getBlockEntity(pos) instanceof CannonMountBlockEntity mount)) {
                continue;
            }
            CbcCannonHeadClassifier.Head head = mountedHead(mount);
            if (head == null) {
                continue;
            }
            // First turret uses the primary fire group; a second may use the
            // secondary group. Later configuration can override the binding.
            TriggerGroup group = (order++ & 1) == 0 ? TriggerGroup.PRIMARY : TriggerGroup.SECONDARY;
            StationId id = new StationId("cbc_mount:" + pos.asLong());
            result.add(new CbcCannonMountStation(id, group, mount, head));
        }
        return List.copyOf(result);
    }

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
