package com.combatwalkers.armament.station;

import com.combatwalkers.armament.compat.offroad.OffroadBoreheadStationFactory;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountCatalog;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountRegistry;
import com.combatwalkers.armament.compat.createbigcannons.CbcCannonMountStationFactory;
import com.combatwalkers.armament.contract.WeaponStation;
import com.combatwalkers.armament.own.TrainingFirearmStationFactory;
import com.combatwalkers.content.CannonMountInfo;
import com.combatwalkers.content.AimSource;
import com.combatwalkers.content.FireAssignment;
import com.combatwalkers.content.WalkerWeaponState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Explicit composition root for native station adapters. Core orchestration
 * only calls this resolver; vendor and concrete weapon knowledge stays in the
 * factories registered here.
 */
public final class ArmamentStations {
    private static final List<HandStationFactory> HAND_FACTORIES = List.of(
            new OffroadBoreheadStationFactory(),
            new TrainingFirearmStationFactory()
    );
    private static final List<MountedStationFactory> MOUNTED_FACTORIES = List.of(
            new CbcCannonMountStationFactory()
    );

    private ArmamentStations() {
    }

    public static List<WeaponStation> resolveHand(HandStationDiscoveryContext context) {
        List<WeaponStation> stations = new ArrayList<>(1);
        for (HandStationFactory factory : HAND_FACTORIES) {
            WeaponStation station = factory.create(context);
            if (station != null) {
                stations.add(station);
            }
        }
        return List.copyOf(stations);
    }

    public static List<WeaponStation> resolveMounted(MountedStationDiscoveryContext context) {
        List<WeaponStation> stations = new ArrayList<>();
        for (MountedStationFactory factory : MOUNTED_FACTORIES) {
            stations.addAll(factory.create(context));
        }
        return List.copyOf(stations);
    }

    /**
     * Monotonic revision of CBC's lifecycle-fed mounted-mount registry for this
     * level. The coordinator only re-resolves mounted stations when it changes.
     */
    public static long mountedRevision(ServerLevel level) {
        // Monotonic: both registries only ever increase their own revision, so
        // the sum strictly increases on every mount or proxy-binding change.
        return CbcCannonMountRegistry.revision(level)
                + com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyRegistry.revision(level);
    }

    /** Whether a live CBC cannon mount block entity still exists at this plot-local position. */
    public static boolean isLiveCannonMountAt(ServerLevel level, net.minecraft.core.BlockPos pos) {
        return CbcCannonMountCatalog.isLiveMountAt(level, pos);
    }

    /** Drops cached mount lifecycle state when the server stops. */
    public static void clearMountedRegistry() {
        CbcCannonMountRegistry.clearAll();
        com.combatwalkers.armament.compat.createbigcannons.CbcMountProxyRegistry.clearAll();
    }

    /**
     * Vendor-neutral bridge used by the weapon proxy cannon page (PLAN 8 /
     * S2/S3): lists the walker's live assembled cannon mounts projected as
     * {@link CannonMountInfo}, sorted by mount position and already carrying
     * the effective legal binding and single-item ammo filter. The full list
     * is returned; callers truncate to their display limit.
     */
    public static List<CannonMountInfo> listCannonMounts(ServerLevel level, WalkerCoreBlockEntity core,
                                                         WalkerWeaponState state) {
        return CbcCannonMountCatalog.list(level, core, state);
    }

    /**
     * Vendor-neutral bridge for the proxy page's cycle buttons: the next legal
     * binding for this mount walking forwards or backwards through
     * {@link FireAssignment#allowedFor(CannonMountInfo.Family)} order, starting
     * from the mount's current effective (always legal) assignment.
     */
    public static FireAssignment cycleCannonAssignment(CannonMountInfo info, boolean forward) {
        return CbcCannonMountCatalog.cycleCannonAssignment(info, forward);
    }

    /**
     * Vendor-neutral bridge for the proxy page's aim-source buttons: the next
     * legal aim source for this mount walking forwards or backwards through
     * {@link AimSource#allowedFor(CannonMountInfo.Family)} order.
     */
    public static AimSource cycleCannonAimSource(CannonMountInfo info, boolean forward) {
        return CbcCannonMountCatalog.cycleCannonAimSource(info, forward);
    }

    /**
     * Vendor-neutral bridge deciding whether a carried stack may be set as the
     * single-item ammo filter of this mount: autocannons accept
     * {@code AutocannonAmmoItem} items, big cannons accept items whose block
     * is a {@code ProjectileBlock}; empty stacks are never valid.
     */
    public static boolean isValidCannonAmmo(CannonMountInfo info, ItemStack stack) {
        return CbcCannonMountCatalog.isValidCannonAmmo(info, stack);
    }

    /**
     * Vendor-neutral bridge deciding whether a carried stack may be set as a
     * big cannon's single-item propellant filter. Only positive CBC propellant
     * items (filled big cartridges or loaded powder charges) are accepted;
     * autocannons and empty stacks are always rejected.
     */
    public static boolean isValidCannonPropellant(CannonMountInfo info, ItemStack stack) {
        return CbcCannonMountCatalog.isValidCannonPropellant(info, stack);
    }
}
