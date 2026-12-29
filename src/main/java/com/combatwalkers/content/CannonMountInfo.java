package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.Objects;

/**
 * Vendor-neutral projection of one assembled cannon mount, used by the weapon
 * proxy cannon page and the armament network sync (PLAN 4.2). This type is
 * deliberately free of Create Big Cannons imports; the CBC adapter classifies
 * the live mount and fills this projection in.
 *
 * @param mountPos           position of the mount in the walker's Sable plot-local space
 * @param family             cannon family, decides which bindings and supply rules apply
 * @param materialId         registry id of the cannon material (or a fallback id chosen by the classifier)
 * @param barrelCount        number of installed barrel blocks
 * @param chamberCount       number of installed chamber blocks
 * @param muzzleCount        number of installed muzzle attachments
 * @param breechCount        number of installed cannon breech blocks
 * @param recoilSpringCount  number of installed recoil springs
 * @param breechKind         breech mechanism classification
 * @param autoLoadable       whether the breech is on CBC's automatic loading path
 * @param effectiveAssignment legal binding in effect for this mount; never an illegal combination
 * @param ammoFilter         single-item filter stack, or {@link ItemStack#EMPTY}; the input is
 *                           normalized to a one-count copy so this record never shares a mutable
 *                           stack with the caller
 * @param propellantFilter   single-item big-cannon propellant filter, or {@link ItemStack#EMPTY};
 *                           normalized like {@code ammoFilter}; an empty filter blocks automatic
 *                           propellant loading
 * @param aimSource          legal aim source in effect for this mount (first axis of §14.2);
 *                           never an illegal combination
 * @param fixedMount         whether the CBC mount is fixed and cannot be aimed by the pilot
 */
public record CannonMountInfo(BlockPos mountPos, Family family, ResourceLocation materialId,
                              int barrelCount, int chamberCount, int muzzleCount, int breechCount,
                              int recoilSpringCount, BreechKind breechKind, boolean autoLoadable,
                              FireAssignment effectiveAssignment, ItemStack ammoFilter,
                              ItemStack propellantFilter, AimSource aimSource, boolean fixedMount) {

    /** Compatibility constructor for callers that predate fixed-mount projection. */
    public CannonMountInfo(BlockPos mountPos, Family family, ResourceLocation materialId,
                           int barrelCount, int chamberCount, int muzzleCount, int breechCount,
                           int recoilSpringCount, BreechKind breechKind, boolean autoLoadable,
                           FireAssignment effectiveAssignment, ItemStack ammoFilter,
                           ItemStack propellantFilter, AimSource aimSource) {
        this(mountPos, family, materialId, barrelCount, chamberCount, muzzleCount, breechCount,
                recoilSpringCount, breechKind, autoLoadable, effectiveAssignment, ammoFilter,
                propellantFilter, aimSource, false);
    }

    /**
     * Compatibility constructor for callers that predate the two-axis config:
     * the aim source defaults to follow-mouse.
     */
    public CannonMountInfo(BlockPos mountPos, Family family, ResourceLocation materialId,
                           int barrelCount, int chamberCount, int muzzleCount, int breechCount,
                           int recoilSpringCount, BreechKind breechKind, boolean autoLoadable,
                           FireAssignment effectiveAssignment, ItemStack ammoFilter) {
        this(mountPos, family, materialId, barrelCount, chamberCount, muzzleCount, breechCount,
                recoilSpringCount, breechKind, autoLoadable, effectiveAssignment, ammoFilter,
                ItemStack.EMPTY, AimSource.FOLLOW_MOUSE, false);
    }

    /** Source-compatible constructor for callers that predate the propellant filter. */
    public CannonMountInfo(BlockPos mountPos, Family family, ResourceLocation materialId,
                           int barrelCount, int chamberCount, int muzzleCount, int breechCount,
                           int recoilSpringCount, BreechKind breechKind, boolean autoLoadable,
                           FireAssignment effectiveAssignment, ItemStack ammoFilter, AimSource aimSource) {
        this(mountPos, family, materialId, barrelCount, chamberCount, muzzleCount, breechCount,
                recoilSpringCount, breechKind, autoLoadable, effectiveAssignment, ammoFilter,
                ItemStack.EMPTY, aimSource, false);
    }

    /** Cannon families recognised by the armament system. */
    public enum Family {
        AUTOCANNON,
        BIG_CANNON
    }

    /** Breech mechanisms relevant to aiming, firing and automatic supply. */
    public enum BreechKind {
        AUTOCANNON,
        QUICKFIRING,
        SLIDING,
        SCREW,
        UNKNOWN
    }

    public CannonMountInfo {
        mountPos = Objects.requireNonNull(mountPos, "mountPos").immutable();
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(materialId, "materialId");
        requireNonNegative(barrelCount, "barrelCount");
        requireNonNegative(chamberCount, "chamberCount");
        requireNonNegative(muzzleCount, "muzzleCount");
        requireNonNegative(breechCount, "breechCount");
        requireNonNegative(recoilSpringCount, "recoilSpringCount");
        Objects.requireNonNull(breechKind, "breechKind");
        Objects.requireNonNull(effectiveAssignment, "effectiveAssignment");
        if (!effectiveAssignment.isAllowedFor(family)) {
            throw new IllegalArgumentException("Fire assignment " + effectiveAssignment.serializedName()
                    + " is not allowed for cannon family " + family);
        }
        Objects.requireNonNull(ammoFilter, "ammoFilter");
        ammoFilter = ammoFilter.isEmpty() ? ItemStack.EMPTY : ammoFilter.copyWithCount(1);
        Objects.requireNonNull(propellantFilter, "propellantFilter");
        propellantFilter = propellantFilter.isEmpty() ? ItemStack.EMPTY : propellantFilter.copyWithCount(1);
        Objects.requireNonNull(aimSource, "aimSource");
        if (!aimSource.isAllowedFor(family)) {
            throw new IllegalArgumentException("Aim source " + aimSource.serializedName()
                    + " is not allowed for cannon family " + family);
        }
    }

    private static void requireNonNegative(int count, String name) {
        if (count < 0) {
            throw new IllegalArgumentException(name + " must not be negative: " + count);
        }
    }

    /**
     * Segment count used by the localized HUD and weapon-proxy display name.
     * Autocannons count barrels, breeches and recoil springs. Big cannons
     * count every installed cannon component: cannon ends (tails), breeches,
     * chambers and barrels. This is a display value only:
     * {@link #barrelCount()} stays the number of functional barrel blocks
     * used for ballistics and resource calculations.
     */
    public int displayLength() {
        return family == Family.AUTOCANNON
                ? barrelCount + breechCount + recoilSpringCount
                : barrelCount + chamberCount + muzzleCount + breechCount;
    }

    /**
     * Returns a copy of this projection with another effective binding. The
     * binding must be legal for this mount's family.
     */
    public CannonMountInfo withAssignment(FireAssignment assignment) {
        Objects.requireNonNull(assignment, "assignment");
        return new CannonMountInfo(mountPos, family, materialId, barrelCount, chamberCount, muzzleCount,
                breechCount, recoilSpringCount, breechKind, autoLoadable, assignment, ammoFilter,
                propellantFilter, aimSource, fixedMount);
    }

    /**
     * Returns a copy of this projection with another effective aim source. The
     * source must be legal for this mount's family.
     */
    public CannonMountInfo withAimSource(AimSource source) {
        Objects.requireNonNull(source, "source");
        return new CannonMountInfo(mountPos, family, materialId, barrelCount, chamberCount, muzzleCount,
                breechCount, recoilSpringCount, breechKind, autoLoadable, effectiveAssignment, ammoFilter,
                propellantFilter, source, fixedMount);
    }

    /**
     * Returns a copy of this projection with another ammo filter. A non-empty
     * stack is stored as a fresh single-count copy; an empty stack clears the
     * filter. The supplied stack is never retained or modified.
     */
    public CannonMountInfo withFilter(ItemStack filter) {
        Objects.requireNonNull(filter, "filter");
        return new CannonMountInfo(mountPos, family, materialId, barrelCount, chamberCount, muzzleCount,
                breechCount, recoilSpringCount, breechKind, autoLoadable, effectiveAssignment, filter,
                propellantFilter, aimSource, fixedMount);
    }

    /**
     * Returns a copy with another big-cannon propellant filter. A non-empty
     * stack is stored as a fresh single-count copy; an empty stack clears it.
     */
    public CannonMountInfo withPropellantFilter(ItemStack filter) {
        Objects.requireNonNull(filter, "filter");
        return new CannonMountInfo(mountPos, family, materialId, barrelCount, chamberCount, muzzleCount,
                breechCount, recoilSpringCount, breechKind, autoLoadable, effectiveAssignment, ammoFilter,
                filter, aimSource, fixedMount);
    }

    /**
     * Value equality. The generated record implementation would compare the
     * {@code ammoFilter} with {@link Object#equals(Object)}, but
     * {@link ItemStack} has identity equality only, so two independently built
     * copies of the same row (for example the server's periodic catalog
     * refresh versus the list cached in an open menu) would never be equal
     * whenever a filter is set. Comparing the filter with
     * {@link ItemStack#matches(ItemStack, ItemStack)} keeps list equality and
     * change detection value-based, as PLAN 7.3 requires.
     */
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CannonMountInfo that)) {
            return false;
        }
        return barrelCount == that.barrelCount
                && chamberCount == that.chamberCount
                && muzzleCount == that.muzzleCount
                && breechCount == that.breechCount
                && recoilSpringCount == that.recoilSpringCount
                && autoLoadable == that.autoLoadable
                && mountPos.equals(that.mountPos)
                && family == that.family
                && materialId.equals(that.materialId)
                && breechKind == that.breechKind
                && effectiveAssignment == that.effectiveAssignment
                && aimSource == that.aimSource
                && fixedMount == that.fixedMount
                && ItemStack.matches(ammoFilter, that.ammoFilter)
                && ItemStack.matches(propellantFilter, that.propellantFilter);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(mountPos, family, materialId, barrelCount, chamberCount, muzzleCount,
                breechCount, recoilSpringCount, breechKind, autoLoadable, effectiveAssignment, aimSource, fixedMount);
        result = 31 * result + ammoFilter.getCount();
        result = 31 * result + (ammoFilter.isEmpty() ? 0 : ItemStack.hashItemAndComponents(ammoFilter));
        result = 31 * result + propellantFilter.getCount();
        result = 31 * result + (propellantFilter.isEmpty() ? 0 : ItemStack.hashItemAndComponents(propellantFilter));
        return result;
    }
}
