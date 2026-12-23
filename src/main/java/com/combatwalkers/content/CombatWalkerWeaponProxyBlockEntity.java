package com.combatwalkers.content;

import com.combatwalkers.ModRegistry;
import dev.letitwalk.content.WalkerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Block entity for the weapon proxy. Holds no own inventory: hand weapon
 * configuration lives on the walker core. Ammo is retrieved lazily from
 * containers adjacent to this block only when a reload requests it.
 */
public class CombatWalkerWeaponProxyBlockEntity extends BlockEntity {
    public CombatWalkerWeaponProxyBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.COMBAT_WALKER_WEAPON_PROXY_BE.get(), pos, state);
    }

    /**
     * Reload/hook entry for future weapon logic: pulls only the missing amount
     * for one hand from containers adjacent to this proxy on demand.
     */
    public int reloadHand(BlockPos handPos, int requested) {
        if (!(level instanceof ServerLevel server) || handPos == null) {
            return 0;
        }
        WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(server, worldPosition);
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            return 0;
        }
        if (access.getWeaponState() != null) {
            access.getWeaponState().setProxyPos(worldPosition);
        }
        return WalkerWeaponSystem.reloadFromAdjacent(server, worldPosition, core, handPos, requested);
    }

    /**
     * Reload/hook entry for future mounted weapon logic.
     */
    public int reloadMounted(BlockPos mountedPos, int requested) {
        if (!(level instanceof ServerLevel server) || mountedPos == null) {
            return 0;
        }
        WalkerCoreBlockEntity core = CombatWalkerControllerBlock.findWalkerCore(server, worldPosition);
        if (!(core instanceof CombatWalkerAccess access) || !access.isCombatWalker()) {
            return 0;
        }
        if (access.getWeaponState() != null) {
            access.getWeaponState().setProxyPos(worldPosition);
        }
        return WalkerWeaponSystem.reloadMountedFromAdjacent(server, worldPosition, core, mountedPos, requested);
    }
}
