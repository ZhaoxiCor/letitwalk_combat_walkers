package com.combatwalkers.content;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.ryanhcode.sable.Sable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * Removes saved weapon-proxy filter configuration once the block it belongs
 * to is destroyed or removed:
 * <ul>
 *   <li>a walker hand block removal drops that hand's ammo filter mark;</li>
 *   <li>a CBC mount block removal or cannon disassembly drops that mount's
 *       saved binding, aim source and both filters;</li>
 *   <li>a miner equipment block removal drops that miner's ghost filters
 *       (handled in {@link WalkerEquipmentRules}).</li>
 * </ul>
 * Block hooks perform the immediate clean-up; {@link #pruneMissing} is the
 * per-tick fallback for edits that bypass the hooks (for example structure
 * tools). It only runs on real Sable walkers so synthetic unit cores keep
 * their hand-written state untouched.
 */
public final class WalkerWeaponConfigCleanup {
    private WalkerWeaponConfigCleanup() {
    }

    /** Drops one hand's ammo filter after its physical block was removed. */
    public static boolean clearHandAmmoFilterAt(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server)) {
            return false;
        }
        WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(server, pos);
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            return false;
        }
        WalkerWeaponState state = access.getWeaponState();
        if (state == null || !state.clearHandAmmoFilter(pos)) {
            return false;
        }
        core.setChanged();
        return true;
    }

    /**
     * Drops the saved configuration of one cannon mount whose block was
     * removed or whose cannon was disassembled.
     */
    public static boolean clearCannonAt(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server)) {
            return false;
        }
        return clearCannon(CombatWalkerControllerBlock.findWalkerCore(server, pos), pos);
    }

    /** Core-addressed cannon clean-up used by hooks and tests. */
    public static boolean clearCannon(@Nullable WalkerCoreBlockEntity core, BlockPos pos) {
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            return false;
        }
        WalkerWeaponState state = access.getWeaponState();
        if (state == null || !state.clearCannonConfig(pos)) {
            return false;
        }
        core.setChanged();
        return true;
    }

    /**
     * Per-tick fallback on real Sable walkers. Only loaded positions are
     * inspected, so a temporarily unloaded part never loses its filters.
     *
     * @param cannonPresent whether a live cannon mount block entity still
     *                      exists at this plot-local position
     */
    public static boolean pruneMissing(WalkerCoreBlockEntity core, ServerLevel level, WalkerWeaponState state,
                                       Predicate<BlockPos> cannonPresent) {
        if (Sable.HELPER.getContaining(level, core.getBlockPos()) == null) {
            return false;
        }
        boolean changed = false;
        for (BlockPos pos : state.handPositions()) {
            if (level.isLoaded(pos) && !(level.getBlockState(pos).getBlock() instanceof WalkerHandBlock)) {
                changed |= state.clearHandAmmoFilter(pos);
            }
        }
        for (BlockPos pos : state.cannonPositions()) {
            if (level.isLoaded(pos) && !cannonPresent.test(pos)) {
                changed |= state.clearCannonConfig(pos);
            }
        }
        if (changed) {
            core.setChanged();
        }
        return changed;
    }
}
