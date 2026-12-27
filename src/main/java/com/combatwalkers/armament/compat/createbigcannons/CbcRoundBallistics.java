package com.combatwalkers.armament.compat.createbigcannons;

import com.combatwalkers.armament.contract.BallisticDiagnostic;
import com.combatwalkers.armament.contract.BallisticResolution;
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

    /** Result of reading the next pending round without touching the real breech/magazine. */
    record RoundRead(ItemStack round, @Nullable BallisticResolution failure) {
        static RoundRead ready(ItemStack round) {
            return new RoundRead(round, null);
        }

        static RoundRead failed(BallisticResolution failure) {
            return new RoundRead(ItemStack.EMPTY, failure);
        }
    }

    /** Result of a live read-only probe, including the structured reason on failure. */
    record ProbeResult(@Nullable BallisticSolver.Profile profile, BallisticDiagnostic diagnostic) {
        static ProbeResult unresolved(BallisticResolution resolution, String roundId) {
            return new ProbeResult(null, new BallisticDiagnostic(resolution, roundId));
        }
    }

    /**
     * Resolves the next round while preserving why an empty/unreadable value
     * could not yield a stack. Only throwaway copies are polled.
     */
    static RoundRead readNextRound(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return RoundRead.failed(BallisticResolution.NO_ROUND);
        }
        if (stack.getItem() instanceof AutocannonAmmoContainerItem) {
            try {
                if (AutocannonAmmoContainerItem.getTotalAmmoCount(stack) <= 0) {
                    return RoundRead.failed(BallisticResolution.NO_ROUND);
                }
                ItemStack polled = AutocannonAmmoContainerItem.pollItemFromContainer(stack.copyWithCount(1));
                if (polled == null || polled.isEmpty()) {
                    return RoundRead.failed(BallisticResolution.ROUND_RESOLUTION_FAILED);
                }
                return RoundRead.ready(polled.copyWithCount(1));
            } catch (RuntimeException ex) {
                return RoundRead.failed(BallisticResolution.ROUND_RESOLUTION_FAILED);
            }
        }
        return RoundRead.ready(stack.copyWithCount(1));
    }

    /** Registry id of a stack's item, or an empty string when there is no item. */
    static String registeredId(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id == null ? "" : id.toString();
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
        RoundRead read = readNextRound(stack);
        return read.failure() == null ? read.round() : ItemStack.EMPTY;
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
        return probeRoundDetailed(level, round).profile();
    }

    /**
     * Live read-only probe that classifies every rejection path instead of
     * collapsing them into a null profile. Never adds the sample to the world.
     */
    static ProbeResult probeRoundDetailed(@Nullable ServerLevel level, @Nullable ItemStack round) {
        String roundId = registeredId(round);
        if (level == null || round == null || round.isEmpty()) {
            return ProbeResult.unresolved(BallisticResolution.NO_ROUND, roundId);
        }
        if (!(round.getItem() instanceof AutocannonAmmoItem ammo)) {
            return ProbeResult.unresolved(BallisticResolution.NOT_AUTOCANNON_AMMO, roundId);
        }
        AbstractAutocannonProjectile projectile;
        try {
            projectile = ammo.getAutocannonProjectile(round, level);
        } catch (RuntimeException ex) {
            return ProbeResult.unresolved(BallisticResolution.PROJECTILE_FACTORY_FAILED, roundId);
        }
        if (projectile == null) {
            return ProbeResult.unresolved(BallisticResolution.NO_PROJECTILE, roundId);
        }
        Class<?> type = projectile.getClass();
        if (!isVerifiedFlightType(type) || !(projectile instanceof CbcProjectileBallistics probe)) {
            return ProbeResult.unresolved(BallisticResolution.UNVERIFIED_FLIGHT_MODEL, roundId);
        }
        BallisticPropertiesComponent properties = probe.cbw$ballisticProperties();
        if (properties == null) {
            return ProbeResult.unresolved(BallisticResolution.INVALID_PARAMETERS, roundId);
        }
        if (properties.isQuadraticDrag()) {
            return ProbeResult.unresolved(BallisticResolution.QUADRATIC_DRAG, roundId);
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
            return ProbeResult.unresolved(BallisticResolution.INVALID_PARAMETERS, roundId);
        }
        String fingerprint = "cbc-" + CBC_VERSION + "|" + type.getSimpleName()
                + "|g=" + gravityForce + "|dragProp=" + properties.drag() + "|drag=" + dragPerTick
                + "|gMul=" + gravityMultiplier + "|dragMul=" + dragMultiplier
                + "|quadratic=" + properties.isQuadraticDrag();
        // Profile gravity is positive downward; CBC's force is negative downward.
        ResourceLocation profileId = BuiltInRegistries.ITEM.getKey(round.getItem());
        if (profileId == null) {
            return ProbeResult.unresolved(BallisticResolution.INVALID_PARAMETERS, roundId);
        }
        BallisticSolver.Profile profile = new BallisticSolver.Profile(
                profileId, Math.max(0.0D, -gravityForce), dragPerTick, 0.0D, true, fingerprint);
        return new ProbeResult(profile, new BallisticDiagnostic(BallisticResolution.FULL, roundId));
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
