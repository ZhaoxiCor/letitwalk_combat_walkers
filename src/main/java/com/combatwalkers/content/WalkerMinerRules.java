package com.combatwalkers.content;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Pure rules shared by the redstone-driven miners and the weapon-proxy filter
 * UI. A miner uses the vanilla hardness formula with its configured tool speed
 * (8 for the mining laser, 6 for the surface miner) and diamond harvest tier.
 * Energy is charged only when a block is actually removed.
 */
public final class WalkerMinerRules {
    /** Idle rescans are throttled while a powered miner has no candidates. */
    public static final int SCAN_INTERVAL_TICKS = 20;
    /** Extra nearest candidates cached beyond the active target slots. */
    public static final int SCAN_BUFFER_EXTRA = 16;
    /** Vanilla divisor when the held tool is correct for the block. */
    public static final double HARVEST_DIVISOR = 30.0D;

    private WalkerMinerRules() {
    }

    public static ItemStack harvestTool() {
        // Both machines harvest at diamond tier (ancient debris, obsidian, ...).
        // The slot's own speed is used for progress instead of this stack's speed.
        return new ItemStack(Items.DIAMOND_PICKAXE);
    }

    public static boolean canHarvest(BlockState state, ItemStack tool) {
        if (state == null || tool == null || tool.isEmpty()) {
            return false;
        }
        // Blocks that do not require a correct tool (dirt, wood, plants, ...)
        // are always harvestable; tier-gated blocks need the diamond tool.
        return !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state);
    }

    /**
     * Vanilla hardness-based progress per server tick for one miner.
     * Hardness {@code < 0} is unbreakable; hardness {@code 0} breaks at once.
     */
    public static double progressPerTick(WalkerEquipmentSlot slot, float hardness) {
        if (slot == null || !slot.isMiner() || hardness < 0.0F) {
            return 0.0D;
        }
        if (hardness == 0.0F) {
            return 1.0D;
        }
        return (double) slot.toolSpeed() / (double) hardness / HARVEST_DIVISOR;
    }

    /** Distance is measured from the miner centre to the target block centre. */
    public static boolean withinRange(Vec3 origin, BlockPos target, double range) {
        if (origin == null || target == null || range < 0.0D) {
            return false;
        }
        double limitSq = range * range + 1.0E-9D;
        return origin.distanceToSqr(Vec3.atCenterOf(target)) <= limitSq;
    }

    public static boolean hasAnyFilter(List<ItemStack> filters) {
        if (filters == null) {
            return false;
        }
        for (ItemStack filter : filters) {
            if (filter != null && !filter.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    public static int configuredFilterCount(List<ItemStack> filters) {
        int count = 0;
        if (filters != null) {
            for (ItemStack filter : filters) {
                if (filter != null && !filter.isEmpty()) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Empty filter slots never match. At least one non-empty slot is required
     * before a miner scans or excavates anything.
     */
    public static boolean matchesFilter(List<ItemStack> filters, ItemStack candidate) {
        if (candidate == null || candidate.isEmpty() || filters == null) {
            return false;
        }
        for (ItemStack filter : filters) {
            if (filter != null && !filter.isEmpty() && ItemStack.isSameItem(filter, candidate)) {
                return true;
            }
        }
        return false;
    }
}
