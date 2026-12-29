package com.combatwalkers.content;

import com.combatwalkers.armament.contract.LoadRequirement;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Resolves the equipment blocks physically installed on a combat walker and
 * exposes their capability gates and CPU / power-grid reservation. Placement
 * and removal hooks cache/clear the positions on the walker core; every read
 * re-validates that each cached position still holds the matching equipment
 * block belonging to this walker, so breaking or replacing a block disables
 * its capability immediately without a hull scan.
 */
public final class WalkerEquipmentRules {
    private WalkerEquipmentRules() {
    }

    /** Immutable snapshot of the equipment slots currently installed on one walker. */
    public record Snapshot(Map<WalkerEquipmentSlot, BlockPos> positions) {
        public static final Snapshot EMPTY = new Snapshot(Map.of());

        public Snapshot {
            EnumMap<WalkerEquipmentSlot, BlockPos> copy = new EnumMap<>(WalkerEquipmentSlot.class);
            if (positions != null) {
                copy.putAll(positions);
            }
            positions = Collections.unmodifiableMap(copy);
        }

        public boolean has(WalkerEquipmentSlot slot) {
            return positions.containsKey(slot);
        }

        public boolean hasRadar() {
            return has(WalkerEquipmentSlot.RADAR_CONTROLLER);
        }

        public boolean hasAuxiliaryLock() {
            return has(WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER);
        }

        public boolean isEmpty() {
            return positions.isEmpty();
        }

        @Nullable
        public BlockPos position(WalkerEquipmentSlot slot) {
            return positions.get(slot);
        }

        public LoadRequirement load() {
            double cpu = 0.0D;
            double powerGrid = 0.0D;
            for (WalkerEquipmentSlot slot : positions.keySet()) {
                LoadRequirement need = slot.loadRequirement();
                cpu += need.cpu();
                powerGrid += need.powerGrid();
            }
            return new LoadRequirement(cpu, powerGrid);
        }
    }

    /** Resolves every equipment slot for one walker against the live world. */
    public static Snapshot resolve(@Nullable WalkerCoreBlockEntity core) {
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()
                || !(core.getLevel() instanceof ServerLevel level)) {
            return Snapshot.EMPTY;
        }
        WalkerEquipmentState equipment = access.getEquipmentState();
        EnumMap<WalkerEquipmentSlot, BlockPos> positions = new EnumMap<>(WalkerEquipmentSlot.class);
        for (WalkerEquipmentSlot slot : WalkerEquipmentSlot.values()) {
            BlockPos pos = resolveSlot(level, core, equipment, slot);
            if (pos != null) {
                positions.put(slot, pos);
            }
        }
        return positions.isEmpty() ? Snapshot.EMPTY : new Snapshot(positions);
    }

    public static boolean has(@Nullable WalkerCoreBlockEntity core, WalkerEquipmentSlot slot) {
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()
                || !(core.getLevel() instanceof ServerLevel level)) {
            return false;
        }
        return resolveSlot(level, core, access.getEquipmentState(), slot) != null;
    }

    public static boolean hasRadar(@Nullable WalkerCoreBlockEntity core) {
        return has(core, WalkerEquipmentSlot.RADAR_CONTROLLER);
    }

    /** An unloaded part on a known walker still occupies its slot, but supplies no capability. */
    static boolean slotOccupied(WalkerCoreBlockEntity core, WalkerEquipmentSlot slot) {
        if (!(core instanceof CombatWalkerAccess access) || !(core.getLevel() instanceof ServerLevel level)) {
            return false;
        }
        WalkerEquipmentState equipment = access.getEquipmentState();
        BlockPos cached = equipment == null ? null : equipment.position(slot);
        if (cached != null && !level.isLoaded(cached)) {
            return WalkerWeaponSystem.isOwnWalkerBlock(core, level, cached);
        }
        return resolveSlot(level, core, equipment, slot) != null;
    }

    public static boolean hasAuxiliaryLock(@Nullable WalkerCoreBlockEntity core) {
        return has(core, WalkerEquipmentSlot.AUXILIARY_LOCK_CONTROLLER);
    }

    public static LoadRequirement load(@Nullable WalkerCoreBlockEntity core) {
        return resolve(core).load();
    }

    /**
     * Binds a newly placed controller block to its walker. Called from the
     * block's server-side placement hook; an already-valid controller in the
     * same slot is kept, so command-placed duplicates never stack loads.
     */
    public static void bindPlaced(Level level, BlockPos pos, WalkerEquipmentSlot slot) {
        if (!(level instanceof ServerLevel server)
                || !(CombatWalkerControllerBlock.findWalkerCore(server, pos) instanceof CombatWalkerAccess access)
                || !access.isCombatWalker()) {
            return;
        }
        bindPlaced((WalkerCoreBlockEntity) access, pos, slot);
    }

    /** Core-addressed binding used after placement has resolved its walker. */
    public static void bindPlaced(WalkerCoreBlockEntity core, BlockPos pos, WalkerEquipmentSlot slot) {
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()
                || !(core.getLevel() instanceof ServerLevel)) {
            return;
        }
        WalkerEquipmentState equipment = access.getOrCreateEquipmentState();
        if (equipment == null) {
            return;
        }
        if (slotOccupied(core, slot)) {
            return;
        }
        if (equipment.setPosition(slot, pos)) {
            core.setChanged();
        }
    }

    /**
     * Clears the cached installation when its controller block is removed.
     * The live validation below is the fallback for removals that bypass the
     * block hook (for example structure edits or chunk loads).
     */
    public static void unbindRemoved(Level level, BlockPos pos, WalkerEquipmentSlot slot) {
        if (!(level instanceof ServerLevel server)
                || !(CombatWalkerControllerBlock.findWalkerCore(server, pos) instanceof CombatWalkerAccess access)
                || !access.isCombatWalker()) {
            return;
        }
        WalkerEquipmentState equipment = access.getEquipmentState();
        if (equipment == null || !pos.equals(equipment.position(slot))) {
            return;
        }
        WalkerCoreBlockEntity core = (WalkerCoreBlockEntity) access;
        if (equipment.setPosition(slot, null)) {
            core.setChanged();
        }
    }

    @Nullable
    private static BlockPos resolveSlot(ServerLevel level, WalkerCoreBlockEntity core,
                                        @Nullable WalkerEquipmentState equipment,
                                        WalkerEquipmentSlot slot) {
        if (equipment == null) {
            return null;
        }
        BlockPos cached = equipment.position(slot);
        // A missing chunk is not evidence that the controller was removed.
        if (cached == null || !level.isLoaded(cached)) {
            return null;
        }
        if (isValidInstalledBlock(level, core, cached, slot)) {
            return cached;
        }
        if (equipment.setPosition(slot, null)) {
            core.setChanged();
        }
        return null;
    }

    private static boolean isValidInstalledBlock(ServerLevel level, WalkerCoreBlockEntity core,
                                                 BlockPos pos, WalkerEquipmentSlot slot) {
        if (!(level.getBlockState(pos).getBlock() instanceof CombatWalkerEquipmentBlock block)
                || block.slot() != slot) {
            return false;
        }
        // Production walkers are Sable sub-levels: the controller block must
        // resolve back to this exact walker (hull or an adjacent hull face).
        // Synthetic unit-test cores with no Sable hull skip this ownership check.
        if (Sable.HELPER.getContaining(level, core.getBlockPos()) == null) {
            return true;
        }
        return CombatWalkerControllerBlock.findWalkerCore(level, pos) == core;
    }
}
