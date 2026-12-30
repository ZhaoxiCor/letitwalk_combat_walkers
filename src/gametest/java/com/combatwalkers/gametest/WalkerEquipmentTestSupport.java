package com.combatwalkers.gametest;

import com.combatwalkers.ModRegistry;
import com.combatwalkers.content.CombatWalkerAccess;
import com.combatwalkers.content.WalkerEquipmentRules;
import com.combatwalkers.content.WalkerEquipmentSlot;
import com.combatwalkers.content.WalkerEquipmentState;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * GameTest helpers for placing/removing controller blocks. Production code
 * binds placements through the block's onPlace/onRemove hooks; {@link #install}
 * also works with synthetic cores that are not inside a Sable sub-level.
 */
public final class WalkerEquipmentTestSupport {
    private WalkerEquipmentTestSupport() {
    }

    public static Block blockFor(WalkerEquipmentSlot slot) {
        return switch (slot) {
            case RADAR_CONTROLLER -> ModRegistry.COMBAT_WALKER_RADAR_CONTROLLER.get();
            case MISSILE_RADAR_CONTROLLER -> ModRegistry.COMBAT_WALKER_MISSILE_RADAR_CONTROLLER.get();
            case AUXILIARY_LOCK_CONTROLLER -> ModRegistry.COMBAT_WALKER_AUXILIARY_LOCK_CONTROLLER.get();
            case SMALL_SHIELD_RECHARGER -> ModRegistry.COMBAT_WALKER_SMALL_SHIELD_RECHARGER.get();
            case MEDIUM_SHIELD_RECHARGER -> ModRegistry.COMBAT_WALKER_MEDIUM_SHIELD_RECHARGER.get();
            case LARGE_SHIELD_RECHARGER -> ModRegistry.COMBAT_WALKER_LARGE_SHIELD_RECHARGER.get();
            case SMALL_ARMOR_REPAIRER -> ModRegistry.COMBAT_WALKER_SMALL_ARMOR_REPAIRER.get();
            case MEDIUM_ARMOR_REPAIRER -> ModRegistry.COMBAT_WALKER_MEDIUM_ARMOR_REPAIRER.get();
            case LARGE_ARMOR_REPAIRER -> ModRegistry.COMBAT_WALKER_LARGE_ARMOR_REPAIRER.get();
            case ADAPTIVE_SHIELD_AMPLIFIER -> ModRegistry.COMBAT_WALKER_ADAPTIVE_SHIELD_AMPLIFIER.get();
            case REACTIVE_ARMOR_AMPLIFIER -> ModRegistry.COMBAT_WALKER_REACTIVE_ARMOR_AMPLIFIER.get();
            case SELF_TUNING_SHIELD_MASK -> ModRegistry.COMBAT_WALKER_SELF_TUNING_SHIELD_MASK.get();
            case VOLTAGE_NANOFILM -> ModRegistry.COMBAT_WALKER_VOLTAGE_NANOFILM.get();
            case MINING_LASER -> ModRegistry.COMBAT_WALKER_MINING_LASER.get();
            case SURFACE_MINER -> ModRegistry.COMBAT_WALKER_SURFACE_MINER.get();
        };
    }

    public static BlockState stateFor(WalkerEquipmentSlot slot) {
        return blockFor(slot).defaultBlockState();
    }

    /** Installs at a deterministic free cell near the synthetic core. */
    public static boolean install(ServerLevel level, WalkerCoreBlockEntity core,
                                  CombatWalkerAccess access, WalkerEquipmentSlot slot) {
        BlockPos pos = switch (slot) {
            case RADAR_CONTROLLER -> core.getBlockPos().offset(2, 0, 0);
            case MISSILE_RADAR_CONTROLLER -> core.getBlockPos().offset(0, 1, 0);
            case AUXILIARY_LOCK_CONTROLLER -> core.getBlockPos().offset(0, 0, 2);
            case SMALL_SHIELD_RECHARGER -> core.getBlockPos().offset(2, 0, 2);
            case MEDIUM_SHIELD_RECHARGER -> core.getBlockPos().offset(-2, 0, 0);
            case LARGE_SHIELD_RECHARGER -> core.getBlockPos().offset(-2, 0, 2);
            case SMALL_ARMOR_REPAIRER -> core.getBlockPos().offset(0, 0, -2);
            case MEDIUM_ARMOR_REPAIRER -> core.getBlockPos().offset(2, 0, -2);
            case LARGE_ARMOR_REPAIRER -> core.getBlockPos().offset(-2, 0, -2);
            case ADAPTIVE_SHIELD_AMPLIFIER -> core.getBlockPos().offset(1, 0, 1);
            case REACTIVE_ARMOR_AMPLIFIER -> core.getBlockPos().offset(-1, 0, 1);
            case SELF_TUNING_SHIELD_MASK -> core.getBlockPos().offset(1, 0, -1);
            case VOLTAGE_NANOFILM -> core.getBlockPos().offset(-1, 0, -1);
            case MINING_LASER -> core.getBlockPos().offset(1, 0, 0);
            case SURFACE_MINER -> core.getBlockPos().offset(-1, 0, 0);
        };
        return installAt(level, core, access, slot, pos);
    }

    public static boolean installAt(ServerLevel level, WalkerCoreBlockEntity core,
                                    CombatWalkerAccess access, WalkerEquipmentSlot slot, BlockPos pos) {
        Block block = blockFor(slot);
        BlockPos immutable = pos.immutable();
        boolean placed = level.setBlockAndUpdate(immutable, block.defaultBlockState());
        WalkerEquipmentState equipment = access.getOrCreateEquipmentState();
        if (equipment == null) {
            return false;
        }
        if (placed && level.getBlockState(immutable).is(block)) {
            equipment.setPosition(slot, immutable);
            core.setChanged();
            return true;
        }
        return false;
    }

    public static void remove(ServerLevel level, WalkerCoreBlockEntity core,
                              CombatWalkerAccess access, WalkerEquipmentSlot slot) {
        WalkerEquipmentState equipment = access.getEquipmentState();
        BlockPos pos = equipment == null ? null : equipment.position(slot);
        if (pos != null) {
            if (level.isLoaded(pos)) {
                level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            }
            // Production block hooks resolve the owning core through Sable;
            // synthetic test cores have no hull, so invoke the same removal
            // logic directly to keep position and miner-filter clean-up equal.
            WalkerEquipmentRules.unbindRemoved(core, pos, slot);
        }
    }

    /**
     * Places a controller block into a free cell of a real assembled hull and
     * relies on the production onPlace binding hook.
     */
    public static boolean installOnHull(ServerLevel level, SubLevel hull, WalkerCoreBlockEntity core,
                                        CombatWalkerAccess access, WalkerEquipmentSlot slot) {
        BlockPos pos = findFreeHullCell(level, hull);
        if (pos == null) {
            return false;
        }
        Block block = blockFor(slot);
        level.setBlock(pos, block.defaultBlockState(), 3);
        return level.getBlockState(pos).is(block) && WalkerEquipmentRules.has(core, slot);
    }

    @Nullable
    public static BlockPos findFreeHullCell(ServerLevel level, SubLevel hull) {
        BoundingBox3ic box = hull.getPlot().getBoundingBox();
        if (box == null) {
            return null;
        }
        return findFreeSubLevelCell(level, hull, box);
    }

    /**
     * Free cell of a limb sub-level plot with a second free cell directly
     * above it (used to place a redstone block next to equipment mounted on
     * an arm segment).
     */
    @Nullable
    public static BlockPos findFreeSegmentCell(ServerLevel level, SubLevel segment) {
        BoundingBox3ic box = segment.getPlot().getBoundingBox();
        if (box == null) {
            return null;
        }
        for (int x = box.minX() - 4; x <= box.maxX() + 4; x++) {
            for (int y = box.minY() - 4; y <= box.maxY() + 4; y++) {
                for (int z = box.minZ() - 4; z <= box.maxZ() + 4; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (level.getBlockState(pos).isAir() && level.getBlockEntity(pos) == null
                            && segment.equals(Sable.HELPER.getContaining(level, pos))
                            && freeNeighbor(level, segment, pos) != null) {
                        return pos.immutable();
                    }
                }
            }
        }
        return null;
    }

    @Nullable
    private static BlockPos findFreeSubLevelCell(ServerLevel level, SubLevel sub, BoundingBox3ic box) {
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int y = box.minY(); y <= box.maxY(); y++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (level.getBlockState(pos).isAir() && level.getBlockEntity(pos) == null
                            && sub.equals(Sable.HELPER.getContaining(level, pos))) {
                        return pos.immutable();
                    }
                }
            }
        }
        return null;
    }

    /** An adjacent free cell in the same sub-level plot, or null. */
    @Nullable
    public static BlockPos freeNeighbor(ServerLevel level, SubLevel sub, BlockPos pos) {
        for (net.minecraft.core.Direction direction : net.minecraft.core.Direction.values()) {
            BlockPos neighbor = pos.relative(direction);
            if (level.getBlockState(neighbor).isAir() && level.getBlockEntity(neighbor) == null
                    && sub.equals(Sable.HELPER.getContaining(level, neighbor))) {
                return neighbor.immutable();
            }
        }
        return null;
    }
}
