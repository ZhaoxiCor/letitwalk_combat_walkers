package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * Shared rules for item-form firearms, muzzle placement and ammo marking.
 */
public final class WalkerWeaponRules {
    public static final TagKey<Item> FIREARMS = TagKey.create(Registries.ITEM, ModRegistry.id("firearms"));
    public static final TagKey<Block> MOUNTED_WEAPONS =
            TagKey.create(Registries.BLOCK, ModRegistry.id("mounted_weapons"));
    public static final double DEFAULT_MUZZLE_OFFSET = 0.75D;
    /**
     * Offset of the held training weapon centreline from the hand centre along
     * the hand's dorsal (OUTWARD) axis. Matches WalkerHandRenderer: the weapon
     * item is translated +0.16 blocks along canonical +Y and the training
     * models' barrel centreline sits at 8.5/16 blocks (+0.03125 from centre).
     */
    public static final double HELD_WEAPON_DORSAL_OFFSET = 0.16D + 0.03125D;

    private WalkerWeaponRules() {
    }

    /**
     * A hand weapon is a non-empty stack that either implements {@link WalkerFirearm},
     * belongs to the {@code #letitwalk_combat_walkers:firearms} item tag, or is a
     * single-instance item (the conventional stack size for firearms). Future item
     * firearms can opt in through either mechanism.
     */
    public static boolean isFirearm(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (stack.getItem() instanceof WalkerFirearm) {
            return true;
        }
        if (stack.is(FIREARMS)) {
            return true;
        }
        return stack.getMaxStackSize() == 1;
    }

    public static double muzzleOffset(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0.0D;
        }
        if (stack.getItem() instanceof WalkerFirearm firearm) {
            double offset = firearm.muzzleOffset(stack);
            return Double.isFinite(offset) && offset > 0.0D ? offset : DEFAULT_MUZZLE_OFFSET;
        }
        return DEFAULT_MUZZLE_OFFSET;
    }

    /**
     * Hand-local dorsal axis used by the held-weapon renderer. The hand's
     * OUTWARD direction is projected perpendicular to the aim axis; if it is
     * parallel to the aim axis the same stable fallback as the renderer is
     * used. The returned vector is normalized.
     */
    public static Vec3 dorsalAxis(Vec3 aim, Vec3 outward) {
        Vec3 d = aim.normalize();
        Vec3 back = outward.add(d.scale(-outward.dot(d)));
        if (back.lengthSqr() < 1.0E-4D) {
            Vec3 upHint = Math.abs(d.y) > 0.5D ? new Vec3(0.0D, 0.0D, 1.0D) : new Vec3(0.0D, 1.0D, 0.0D);
            back = upHint.add(d.scale(-upHint.dot(d)));
            if (back.lengthSqr() < 1.0E-4D) {
                back = new Vec3(0.0D, 1.0D, 0.0D);
            }
        }
        return back.normalize();
    }

    /**
     * Exact rendered muzzle position of a gripped weapon in the hand's local
     * frame: hand centre + aim axis * weapon muzzle offset + dorsal offset of
     * the rendered weapon centreline.
     */
    public static Vec3 heldWeaponMuzzle(Vec3 handCenter, Vec3 aim, Vec3 rotatedOutward, double alongOffset) {
        Vec3 d = aim.normalize();
        Vec3 dorsal = dorsalAxis(d, rotatedOutward);
        return handCenter.add(d.scale(alongOffset)).add(dorsal.scale(HELD_WEAPON_DORSAL_OFFSET));
    }

    public static boolean matchesFilter(ItemStack candidate, @Nullable ItemStack filter) {
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        return filter == null || filter.isEmpty() || ItemStack.isSameItem(candidate, filter);
    }

    /**
     * Whether {@code candidate} is suitable ammo for the equipped hand weapon.
     * Future firearms can restrict their ammo through {@link WalkerFirearm#ammoMatcher}.
     */
    public static boolean isCompatibleAmmo(ItemStack weapon, ItemStack candidate) {
        if (weapon == null || weapon.isEmpty() || candidate == null || candidate.isEmpty()) {
            return false;
        }
        if (weapon.getItem() instanceof WalkerFirearm firearm) {
            Predicate<ItemStack> matcher = firearm.ammoMatcher(weapon);
            if (matcher != null) {
                return matcher.test(candidate);
            }
        }
        return true;
    }

    /**
     * Hand weapon ammo supply rule: the hand must hold a weapon, the ammo mark
     * must be set (it is a marker item, never consumed), and the candidate must
     * match both the mark and the weapon's compatibility rule.
     */
    public static boolean acceptsAmmo(ItemStack weapon, ItemStack ammoMark, ItemStack candidate) {
        if (weapon == null || weapon.isEmpty()
                || ammoMark == null || ammoMark.isEmpty()
                || candidate == null || candidate.isEmpty()) {
            return false;
        }
        return matchesFilter(candidate, ammoMark) && isCompatibleAmmo(weapon, candidate);
    }

    /**
     * Mounted weapon ammo supply rule: the mark must be set and match the candidate.
     */
    public static boolean acceptsMountedAmmo(ItemStack ammoMark, ItemStack candidate) {
        if (ammoMark == null || ammoMark.isEmpty() || candidate == null || candidate.isEmpty()) {
            return false;
        }
        return matchesFilter(candidate, ammoMark);
    }
}
