package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.firecontrol.ballistics.BallisticSolver;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import rbasamoyai.createbigcannons.munitions.autocannon.AbstractAutocannonProjectile;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonAmmoItem;
import rbasamoyai.createbigcannons.munitions.autocannon.ammo_container.AutocannonAmmoContainerItem;
import rbasamoyai.createbigcannons.munitions.autocannon.ap_round.APAutocannonProjectile;
import rbasamoyai.createbigcannons.munitions.autocannon.bullet.MachineGunProjectile;
import rbasamoyai.createbigcannons.munitions.autocannon.flak.FlakAutocannonProjectile;
import rbasamoyai.createbigcannons.munitions.config.DimensionMunitionProperties;
import rbasamoyai.createbigcannons.munitions.config.DimensionMunitionPropertiesHandler;
import rbasamoyai.createbigcannons.munitions.config.components.BallisticPropertiesComponent;

import java.util.Set;

/**
 * Live, read-only calibration gate for CBC autocannon rounds (§14.7).
 *
 * <p>CBC 5.11.7 stores per-projectile gravity and drag in data-pack JSON
 * ({@code munition_properties/projectiles/*.json}) or addon-provided
 * properties and resolves them through {@code getBallisticProperties()};
 * dimensions may multiply gravity and drag. The protected projectile
 * accessors are read through the read-only mixin probe on a freshly
 * constructed projectile that is never added to the world. The resulting
 * profile is a FULL model built from the live values of that projectile:
 * negative gravity becomes positive downward acceleration and linear drag is
 * applied per tick ({@code v *= 1 - drag}).</p>
 *
 * <p>Only projectile classes whose flight is known to be CBC's unmodified
 * linear-drag projectile motion are accepted ({@link #VERIFIED_PROJECTILE_TYPES}).
 * That list covers CBC's built-in machine-gun, AP and flak projectiles and
 * the linear-drag autocannon rounds of the two CBC addons installed in the
 * target pack. Each of those either inherits {@code AbstractAutocannonProjectile.tick()}
 * unchanged or only wraps it with impact/fuze handling after the move. Rounds
 * with quadratic drag, non-positive speed, invalid gravity/drag, a missing
 * projectile or any other class stay UNRESOLVED (track only) rather than
 * guessing a flight model.</p>
 */
public final class CbcRoundBallistics {
    /** Calibrated built-in values (CBC 5.11.7 data pack, in-dev live probe). */
    public static final double CALIBRATED_GRAVITY = -0.025D;
    public static final double CALIBRATED_DRAG = 0.01D;
    public static final double CALIBRATED_MULTIPLIER = 1.0D;
    public static final String CBC_VERSION = "5.11.7";
    private static final double EPSILON = 1.0E-9D;
    /**
     * Verified flight models, by binary class name. Addon entries are resolved
     * by name so those mods stay optional at compile time; their projectile
     * classes were inspected against the installed jars (CBC Military
     * Supplement 2.1.4 and CBC: Firepower Components 0.4.0).
     */
    private static final Set<String> VERIFIED_PROJECTILE_TYPES = Set.of(
            MachineGunProjectile.class.getName(),
            APAutocannonProjectile.class.getName(),
            FlakAutocannonProjectile.class.getName(),
            "com.cainiao1053.cbcmoreshells.munitions.autocannon.bullet.AntiairMachineGunProjectile",
            "com.cbcfirepowercomponents.content.large_autocannon_ammo.LargeAutocannonAPProjectile",
            "com.cbcfirepowercomponents.content.large_autocannon_ammo.LargeAutocannonHEProjectile"
    );

    private CbcRoundBallistics() {
    }

    /**
     * Resolves the next round CBC would actually chamber from a raw breech
     * stack. Plain rounds/cartridges are returned as a one-count copy. An
     * autocannon ammo container (magazine) is polled on a defensive copy so
     * the real magazine's ammo count, tracer index and components are never
     * modified by probing; CBC's own {@code extractNextInput()} stays the
     * only code that consumes the real magazine.
     */
    public static ItemStack currentRound(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        if (stack.getItem() instanceof AutocannonAmmoContainerItem) {
            try {
                if (AutocannonAmmoContainerItem.getTotalAmmoCount(stack) <= 0) {
                    return ItemStack.EMPTY;
                }
                ItemStack polled = AutocannonAmmoContainerItem.pollItemFromContainer(stack.copyWithCount(1));
                return polled == null || polled.isEmpty() ? ItemStack.EMPTY : polled.copyWithCount(1);
            } catch (RuntimeException ex) {
                return ItemStack.EMPTY;
            }
        }
        return stack.copyWithCount(1);
    }

    /**
     * Probes the given round stack in {@code level} and returns a verified FULL
     * profile, or {@code null} when the round is unknown, special, modified or
     * fired by something other than CBC's calibrated built-in projectiles.
     */
    @Nullable
    public static BallisticSolver.Profile probe(@Nullable ServerLevel level, @Nullable ItemStack stack) {
        if (level == null || stack == null || stack.isEmpty()) {
            return null;
        }
        ItemStack round = currentRound(stack);
        return probeRound(level, round);
    }

    /**
     * Probes an already-resolved single round (not a raw ammo container).
     * Package-private so repeated callers must go through {@link CbcBallisticsCache}.
     */
    @Nullable
    static BallisticSolver.Profile probeRound(@Nullable ServerLevel level, @Nullable ItemStack round) {
        if (level == null || round == null || round.isEmpty()) {
            return null;
        }
        if (!(round.getItem() instanceof AutocannonAmmoItem ammo)) {
            return null;
        }
        AbstractAutocannonProjectile projectile;
        try {
            projectile = ammo.getAutocannonProjectile(round, level);
        } catch (RuntimeException ex) {
            return null;
        }
        if (projectile == null) {
            return null;
        }
        Class<?> type = projectile.getClass();
        if (!isVerifiedFlightType(type) || !(projectile instanceof CbcProjectileBallistics probe)) {
            return null;
        }
        BallisticPropertiesComponent properties = probe.cbw$ballisticProperties();
        if (properties == null || properties.isQuadraticDrag()) {
            return null;
        }
        DimensionMunitionProperties dimension = DimensionMunitionPropertiesHandler.getProperties(level);
        double gravityMultiplier = dimension.gravityMultiplier();
        double dragMultiplier = dimension.dragMultiplier();
        double gravityForce = probe.cbw$defaultGravity();
        double dragPerTick = properties.drag() * dragMultiplier;
        // getDefaultGravity() already includes CBC's dimension gravity
        // multiplier; drag needs the dimension multiplier applied here.
        if (!Double.isFinite(gravityMultiplier) || gravityMultiplier < 0.0D
                || !Double.isFinite(dragMultiplier) || dragMultiplier < 0.0D
                || !Double.isFinite(gravityForce) || gravityForce > EPSILON
                || !Double.isFinite(dragPerTick) || dragPerTick < 0.0D || dragPerTick >= 1.0D) {
            return null;
        }
        ResourceLocation roundId = BuiltInRegistries.ITEM.getKey(round.getItem());
        String fingerprint = "cbc-" + CBC_VERSION + "|" + type.getSimpleName()
                + "|g=" + gravityForce + "|dragProp=" + properties.drag() + "|drag=" + dragPerTick
                + "|gMul=" + gravityMultiplier + "|dragMul=" + dragMultiplier
                + "|quadratic=" + properties.isQuadraticDrag();
        // Profile gravity is positive downward; CBC's force is negative downward.
        return new BallisticSolver.Profile(roundId, Math.max(0.0D, -gravityForce), dragPerTick, 0.0D, true, fingerprint);
    }

    /** Whether the exact projectile class uses CBC's standard linear-drag flight. */
    public static boolean isVerifiedFlightType(@Nullable Class<?> type) {
        return type != null && VERIFIED_PROJECTILE_TYPES.contains(type.getName());
    }

    /** Diagnostic string for why a stack is or is not accepted by {@link #probe}. */
    public static String diagnose(@Nullable ServerLevel level, @Nullable ItemStack stack) {
        if (level == null || stack == null || stack.isEmpty()) {
            return "empty-or-null";
        }
        ItemStack round = currentRound(stack);
        if (round.isEmpty()) {
            return "no-round:item=" + stack.getItem() + ",components=" + stack.getComponents();
        }
        if (!(round.getItem() instanceof AutocannonAmmoItem ammo)) {
            return "not-AutocannonAmmoItem:" + stack.getItem() + ",round=" + round.getItem();
        }
        AbstractAutocannonProjectile projectile;
        try {
            projectile = ammo.getAutocannonProjectile(round, level);
        } catch (RuntimeException ex) {
            return "projectile-factory-threw:" + ex;
        }
        if (projectile == null) {
            return "projectile-null:item=" + stack.getItem() + ",round=" + round.getItem()
                    + ",components=" + round.getComponents();
        }
        String base = "type=" + projectile.getClass().getName() + ",probe=" + (projectile instanceof CbcProjectileBallistics);
        if (!(projectile instanceof CbcProjectileBallistics probe)) {
            return base;
        }
        if (!isVerifiedFlightType(projectile.getClass())) {
            return base + ",flight-type-not-verified";
        }
        BallisticPropertiesComponent properties = probe.cbw$ballisticProperties();
        DimensionMunitionProperties dimension = DimensionMunitionPropertiesHandler.getProperties(level);
        return base + ",props=" + properties + ",defaultGravity=" + probe.cbw$defaultGravity()
                + ",dim=" + dimension;
    }

    /** The item id of the given round stack, or null when empty/unregistered. */
    @Nullable
    public static ResourceLocation roundId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        return BuiltInRegistries.ITEM.getKey(stack.getItem());
    }

}
