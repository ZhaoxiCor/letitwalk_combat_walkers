package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Pure rules for the powered bore mining hand. The geometric and progress
 * formulas mirror Create Offroad 1.3.2's borehead bearing (bundled inside the
 * Create Aeronautics bundle), but the bearing is driven by walker electricity
 * instead of Create kinetic stress and stays a static block on the arm.
 *
 * <p>Nothing here links against Offroad classes, so the combat walker mod
 * still loads when Offroad is absent; the block ids simply never match.</p>
 */
public final class WalkerMiningRules {
    public static final String BOREHEAD_ID = "offroad:borehead_bearing";
    public static final String ROCK_CUTTER_ID = "offroad:rockcutting_wheel";

    private static final TagKey<Block> BOREHEAD_EFFECTIVE =
            TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("offroad", "borehead_effective"));
    private static final TagKey<Block> BOREHEAD_SUPER_EFFECTIVE =
            TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("offroad", "borehead_super_effective"));

    /** Virtual bearing rotation speed cap, equal to Offroad's default 256 input / 4 divisor. */
    public static final float MAX_RPM = 64.0F;
    /** A single-wheel hand reaches full speed in about one second. */
    public static final float BASE_RPM_PER_TICK = MAX_RPM / 20.0F;
    public static final float SPIN_DOWN_MULTIPLIER = 2.0F;
    /** Below this speed the wheels do not cut. */
    public static final float MIN_MINING_RPM = 4.0F;
    /** Same default as Offroad's borehead_bearing_search_radius. */
    public static final double SEARCH_RADIUS = 1.5D;
    /** Hard cap on cutter wheels counted on one hand. */
    public static final int MAX_WHEELS = 32;
    /** A hand may only excavate near the pilot's fresh crosshair target. */
    public static final double MAX_REACH = 16.0D;
    public static final double MIN_ALIGN_COS = Math.cos(Math.toRadians(30.0D));
    /** How close a cutter wheel's front sampling centre must be to the crosshair point. */
    public static final double TARGET_LINK_RADIUS = 3.5D;
    /** Offroad scales load against the server's maximum kinetic speed (256). */
    private static final double MAX_KINETIC_SPEED = 256.0D;

    /** Capacitor charge per tick at full speed with no work load. */
    public static final double BASE_ROTATION_DRAW_PER_TICK = 0.02D;
    /** Additional charge per tick at full speed and full work load. */
    public static final double WORK_DRAW_PER_TICK = 0.05D;
    /** Heat per tick at full speed with no work load. */
    public static final double BASE_HEAT_PER_TICK = 0.015D;
    /** Additional heat per tick at full speed and full work load. */
    public static final double WORK_HEAT_PER_TICK = 0.025D;
    /** Target count that counts as a full load (one wheel's default sampling region). */
    public static final double FULL_LOAD_BLOCKS = 27.0D;
    /** How long a full/stalled output pauses before retrying. */
    public static final int STALL_RETRY_TICKS = 20;

    private WalkerMiningRules() {
    }

    public static boolean isBorehead(BlockState state) {
        return state != null && BOREHEAD_ID.equals(String.valueOf(BuiltInRegistries.BLOCK.getKey(state.getBlock())));
    }

    public static boolean isRockCutter(BlockState state) {
        return state != null && ROCK_CUTTER_ID.equals(String.valueOf(BuiltInRegistries.BLOCK.getKey(state.getBlock())));
    }

    /** Offroad's cutter efficiency multipliers: 100 super effective, 10 effective, otherwise 5. */
    public static int blockMultiplier(BlockState state) {
        if (state.is(BOREHEAD_SUPER_EFFECTIVE)) {
            return 100;
        }
        if (state.is(BOREHEAD_EFFECTIVE)) {
            return 10;
        }
        return 5;
    }

    /**
     * Mirrors Offroad's borehead breaking speed: base speed from bearing rotation
     * and block efficiency, divided by the concurrent-block load penalty.
     */
    public static float breakingSpeed(float rpm, BlockState state, int visitedBlocks) {
        double base = Math.max(0.01D, Math.min(16.0D, Math.abs(rpm * blockMultiplier(state)) / 100.0D));
        float blockAmount = Math.max(0, visitedBlocks) / 50.0F;
        if (blockAmount != 0.0F) {
            double inversePercentage = Math.min(1.0D, Math.abs(rpm) / MAX_RPM);
            base /= Math.max(blockAmount * inversePercentage, 1.0F);
        }
        return (float) base;
    }

    /** Heavier heads (more wheels) accelerate and spin down more slowly. */
    public static float massFactor(int wheels) {
        return 1.0F + 0.5F * Math.max(0, wheels - 1);
    }

    public static float spinUp(float rpm, int wheels) {
        return Math.min(MAX_RPM, Math.max(0.0F, rpm) + BASE_RPM_PER_TICK / massFactor(wheels));
    }

    public static float spinDown(float rpm, int wheels) {
        return Math.max(0.0F, Math.max(0.0F, rpm) - SPIN_DOWN_MULTIPLIER * BASE_RPM_PER_TICK / massFactor(wheels));
    }

    public static double loadFactor(int activeBlocks) {
        return Math.max(0.0D, Math.min(1.0D, activeBlocks / FULL_LOAD_BLOCKS));
    }

    public static double energyPerTick(float rpm, int activeBlocks) {
        double speed = Math.max(0.0D, Math.min(1.0D, rpm / MAX_RPM));
        return speed * (BASE_ROTATION_DRAW_PER_TICK + WORK_DRAW_PER_TICK * loadFactor(activeBlocks));
    }

    public static double heatPerTick(float rpm, int activeBlocks) {
        double speed = Math.max(0.0D, Math.min(1.0D, rpm / MAX_RPM));
        return speed * (BASE_HEAT_PER_TICK + WORK_HEAT_PER_TICK * loadFactor(activeBlocks));
    }

    /**
     * Offroad's sampling region: a rounded box of half-extent {@code radius}
     * around the centre point in front of a cutter wheel. Default 1.5 selects
     * roughly the 3x3x3 whole-block neighbourhood of that point.
     */
    public static boolean inSamplingRegion(Vec3 center, BlockPos pos, double radius) {
        double dx = Math.abs(pos.getX() + 0.5D - center.x) - radius + 1.0D;
        double dy = Math.abs(pos.getY() + 0.5D - center.y) - radius + 1.0D;
        double dz = Math.abs(pos.getZ() + 0.5D - center.z) - radius + 1.0D;
        double ox = Math.max(dx, 0.0D);
        double oy = Math.max(dy, 0.0D);
        double oz = Math.max(dz, 0.0D);
        double outside = Math.sqrt(ox * ox + oy * oy + oz * oz);
        double inside = Math.min(Math.max(dx, Math.max(dy, dz)), 0.0D);
        return outside + inside <= 1.0D;
    }

    /**
     * Crosshair gating: the borehead must actually face the target, the pilot's
     * aim point must be within reach, and at least one cutter wheel's sampling
     * centre must lie near that point.
     */
    public static boolean canExcavate(Vec3 toolTip, Vec3 toolDirection, Vec3 aimTarget,
                                      Iterable<Vec3> wheelCenters) {
        if (toolTip == null || toolDirection == null || aimTarget == null) {
            return false;
        }
        if (toolDirection.lengthSqr() < 1.0E-8D) {
            return false;
        }
        Vec3 direction = toolDirection.normalize();
        Vec3 toTarget = aimTarget.subtract(toolTip);
        double distance = toTarget.length();
        if (distance > MAX_REACH || distance < 1.0E-4D) {
            return false;
        }
        if (toTarget.scale(1.0D / distance).dot(direction) < MIN_ALIGN_COS) {
            return false;
        }
        double linkSq = TARGET_LINK_RADIUS * TARGET_LINK_RADIUS;
        for (Vec3 center : wheelCenters) {
            if (center != null && center.distanceToSqr(aimTarget) <= linkSq) {
                return true;
            }
        }
        return false;
    }
}
