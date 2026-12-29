package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.WalkerWeaponState;
import com.combatwalkers.content.WalkerWeaponSystem;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlockEntity;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonAmmoItem;
import rbasamoyai.createbigcannons.munitions.big_cannon.ProjectileBlock;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only view of the walker's currently assembled CBC cannon mounts as
 * vendor-neutral {@link CannonMountInfo} projections (PLAN 4.2 / S2).
 *
 * <p>Sources are the same live facts the mounted stations use: CBC's
 * event-fed {@link CbcCannonMountRegistry}, filtered to the sub-levels owned
 * by this walker, with each mount re-checked as a live assembled cannon and
 * classified through {@link CbcCannonHeadClassifier}. Binding resolution is
 * delegated to {@link CbcCannonMountStationFactory#effectiveAssignment} so the
 * proxy page's cycle buttons always start from exactly the binding the runtime
 * is using. Entries are sorted by {@link BlockPos#asLong()} of the mount;
 * callers decide how many to display (the proxy page shows at most eight).</p>
 *
 * <p>The catalog is also the narrow CBC adapter behind the vendor-neutral
 * bridges in {@code ArmamentStations} for cycling legal bindings and checking
 * filter items, so menu code never imports CBC types.</p>
 */
public final class CbcCannonMountCatalog {
    private CbcCannonMountCatalog() {
    }

    /**
     * Whether a live cannon mount block entity still occupies this plot-local
     * position. Used by the saved-config clean-up fallback when a mount block
     * disappears without firing the normal removal hook.
     */
    public static boolean isLiveMountAt(@Nullable ServerLevel level, @Nullable BlockPos pos) {
        return level != null && pos != null
                && level.getBlockEntity(pos) instanceof CannonMountBlockEntity mount
                && !mount.isRemoved();
    }

    /**
     * Lists every live assembled cannon mount owned by the walker, sorted by
     * mount position. {@code state} may be null for a walker without saved
     * configuration, which yields default bindings and empty filters.
     */
    public static List<CannonMountInfo> list(@Nullable ServerLevel level, @Nullable WalkerCoreBlockEntity core,
                                             @Nullable WalkerWeaponState state) {
        if (level == null || core == null) {
            return List.of();
        }
        Set<UUID> ownedSubLevels = new HashSet<>();
        for (SubLevel sub : WalkerWeaponSystem.walkerSubLevels(core, level)) {
            ownedSubLevels.add(sub.getUniqueId());
        }
        if (ownedSubLevels.isEmpty()) {
            return List.of();
        }
        List<BlockPos> positions = new ArrayList<>();
        for (CbcCannonMountRegistry.Entry entry : CbcCannonMountRegistry.snapshot(level).entries()) {
            if (ownedSubLevels.contains(entry.subLevelId()) && !positions.contains(entry.mountPos())) {
                positions.add(entry.mountPos());
            }
        }
        positions.sort(Comparator.comparingLong(BlockPos::asLong));
        // Resolve live, classifiable mounts first so the sorted index driving
        // the default left/right alternation matches the station factory,
        // which also orders only the mounts it actually publishes.
        List<BlockPos> livePositions = new ArrayList<>();
        Map<BlockPos, CbcCannonHeadClassifier.Head> heads = new HashMap<>();
        for (BlockPos pos : positions) {
            if (!(level.getBlockEntity(pos) instanceof CannonMountBlockEntity mount)) {
                continue;
            }
            CbcCannonHeadClassifier.Head head = CbcCannonMountStationFactory.mountedHead(mount);
            if (head == null) {
                continue;
            }
            livePositions.add(pos);
            heads.put(pos, head);
        }
        List<CannonMountInfo> result = new ArrayList<>(livePositions.size());
        for (int order = 0; order < livePositions.size(); order++) {
            BlockPos pos = livePositions.get(order);
            CbcCannonHeadClassifier.Head head = heads.get(pos);
            CannonMountInfo.Family family = CbcCannonMountStationFactory.infoFamily(head.family());
            FireAssignment assignment = CbcCannonMountStationFactory.effectiveAssignment(state, pos, family, order);
            AimSource aimSource = CbcCannonMountStationFactory.effectiveAimSource(state, pos, family);
            ItemStack filter = state == null ? ItemStack.EMPTY : state.cannonAmmoFilter(pos);
            ItemStack propellantFilter = state == null ? ItemStack.EMPTY : state.cannonPropellantFilter(pos);
            result.add(new CannonMountInfo(pos, family, head.materialId(), head.barrelLength(),
                    head.chamberCount(), head.muzzleCount(), head.breechCount(), head.recoilSpringCount(),
                    head.breechKind(), head.autoLoadable(), assignment, filter, propellantFilter, aimSource));
        }
        return List.copyOf(result);
    }

    /**
     * Returns the next legal binding for the mount in the direction requested,
     * cycling through {@link FireAssignment#allowedFor(CannonMountInfo.Family)}
     * order. {@code info.effectiveAssignment()} is always legal, so it is the
     * starting point for both a never-configured mount and one whose saved
     * value was illegal (the runtime already fell back to a default).
     */
    public static FireAssignment cycleCannonAssignment(CannonMountInfo info, boolean forward) {
        Objects.requireNonNull(info, "info");
        List<FireAssignment> allowed = FireAssignment.allowedFor(info.family());
        int index = allowed.indexOf(info.effectiveAssignment());
        if (index < 0) {
            index = 0;
        }
        int step = forward ? 1 : -1;
        return allowed.get(Math.floorMod(index + step, allowed.size()));
    }

    /**
     * Returns the next legal aim source for the mount in the direction
     * requested, cycling through {@link AimSource#allowedFor} order. Big
     * cannons only have follow-mouse, so the cycle is a no-op for them.
     */
    public static AimSource cycleCannonAimSource(CannonMountInfo info, boolean forward) {
        Objects.requireNonNull(info, "info");
        List<AimSource> allowed = AimSource.allowedFor(info.family());
        int index = allowed.indexOf(info.aimSource());
        if (index < 0) {
            index = 0;
        }
        int step = forward ? 1 : -1;
        return allowed.get(Math.floorMod(index + step, allowed.size()));
    }

    /**
     * Whether {@code stack} is a valid ammo filter item for this mount family:
     * autocannons accept {@link AutocannonAmmoItem} items, big cannons accept
     * items whose block is a {@link ProjectileBlock} (big cartridges and
     * powder charges are propellant, not filter choices). Empty stacks and
     * non-block items are never valid; component differences are ignored
     * here because this only decides whether the filter may be set, not
     * whether a particular round matches it.
     */
    public static boolean isValidCannonAmmo(@Nullable CannonMountInfo info, @Nullable ItemStack stack) {
        if (info == null || stack == null || stack.isEmpty()) {
            return false;
        }
        return switch (info.family()) {
            case AUTOCANNON -> stack.getItem() instanceof AutocannonAmmoItem;
            case BIG_CANNON -> Block.byItem(stack.getItem()) instanceof ProjectileBlock;
        };
    }

    /**
     * Whether {@code stack} is a usable big-cannon propellant filter item:
     * only filled/positive big cartridges and loaded powder charges (or other
     * CBC propellant blocks reporting positive charge power) are accepted, and
     * only for the big-cannon family. Component differences such as a big
     * cartridge's charge level remain part of the filter and are matched later
     * against actual supply candidates.
     */
    public static boolean isValidCannonPropellant(@Nullable CannonMountInfo info, @Nullable ItemStack stack) {
        return info != null && info.family() == CannonMountInfo.Family.BIG_CANNON
                && CbcOrdnanceSupply.isPositiveBigCannonPropellant(stack);
    }
}
