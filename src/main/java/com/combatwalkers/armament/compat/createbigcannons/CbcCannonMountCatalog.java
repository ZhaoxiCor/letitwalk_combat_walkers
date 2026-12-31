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
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonAmmoItem;
import rbasamoyai.createbigcannons.munitions.big_cannon.ProjectileBlock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only view of the walker's currently assembled CBC cannon mounts as
 * vendor-neutral {@link CannonMountInfo} projections (PLAN 4.2 / S2).
 *
 * <p>Sources are the same live facts the mounted stations use:
 * {@link CbcMountProxyRegistry} entries on sub-levels owned by this walker,
 * with each bound mount re-checked as a live assembled cannon and classified
 * through {@link CbcCannonHeadClassifier}. Unbound CBC mounts stay native and
 * are not listed. Binding resolution is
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
        if (level == null || pos == null) return false;
        var block = level.getBlockEntity(pos);
        return block instanceof CbcFireControlMount && !block.isRemoved();
    }

    /**
     * Lists every live assembled cannon mount bound to a proxy on the walker,
     * sorted by mount position. Unbound mounts stay native and are not part of
     * the walker's armament. {@code state} may be null for a walker without
     * saved configuration, which yields default bindings and empty filters.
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
        for (CbcMountProxyRegistry.Entry entry : CbcMountProxyRegistry.snapshot(level).entries()) {
            if (ownedSubLevels.contains(entry.subLevelId()) && !positions.contains(entry.proxyPos())) {
                positions.add(entry.proxyPos());
            }
        }
        return List.copyOf(listBound(level, positions, state).values());
    }

    /**
     * Live assembled mounts in the same order as the walker menu, keyed by
     * their actual proxy positions. The autonomous controller supplies its own
     * filters and trigger settings independently of the pilot's weapon state.
     */
    public static Map<BlockPos, CannonMountInfo> listBound(ServerLevel level, Iterable<BlockPos> proxyPositions) {
        return listBound(level, proxyPositions, null);
    }

    private static Map<BlockPos, CannonMountInfo> listBound(ServerLevel level, Iterable<BlockPos> proxyPositions,
                                                            @Nullable WalkerWeaponState state) {
        var mounts = CbcCannonMountStationFactory.boundMounts(level, proxyPositions);
        Map<BlockPos, CannonMountInfo> result = new LinkedHashMap<>();
        for (int order = 0; order < mounts.size(); order++) {
            var mount = mounts.get(order);
            BlockPos pos = mount.block().getBlockPos();
            CbcCannonHeadClassifier.Head head = mount.head();
            CannonMountInfo.Family family = CbcCannonMountStationFactory.infoFamily(head.family());
            FireAssignment assignment = CbcCannonMountStationFactory.effectiveAssignment(state, pos, family, order);
            AimSource aimSource = mount.fixed() ? AimSource.FOLLOW_MOUSE
                    : CbcCannonMountStationFactory.effectiveAimSource(state, pos, family);
            ItemStack filter = state == null ? ItemStack.EMPTY : state.cannonAmmoFilter(pos);
            ItemStack propellantFilter = state == null ? ItemStack.EMPTY : state.cannonPropellantFilter(pos);
            result.put(mount.proxyPos(), new CannonMountInfo(pos, family, head.materialId(), head.barrelLength(),
                    head.chamberCount(), head.muzzleCount(), head.breechCount(), head.recoilSpringCount(),
                    head.breechKind(), head.autoLoadable(), assignment, filter, propellantFilter, aimSource, mount.fixed()));
        }
        return Collections.unmodifiableMap(result);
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
        if (info.fixedMount()) return AimSource.FOLLOW_MOUSE;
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
